// 장비가 짐을 들고, 옮기고, 내려놓는 순서를 계산한다. 화면(three.js)과 분리해 둔다
import {
  AGV_STOPS,
  BELT,
  DOCK_BAYS,
  LANES,
  LOAD_REACH,
  PICK_SLOTS,
  PUTAWAY_SLOTS,
  SCANNER,
  TRUCK_REAR,
  TRUCK_Z,
} from './hubLayout.js'
import { createCell } from './hubCell.js'
import { createFollowers } from './hubJobDrive.js'
import { createMovers } from './hubMoveDrive.js'
import { drive, liftTo, pause, roundPath, shift, slideTo, turnTo, waitFor } from './hubDrive.js'
import { isBlocked, sideStep } from './hubYield.js'

const FACE_FRONT = 0 // +z, 하역장 쪽
const FACE_BACK = Math.PI // -z, 랙 쪽
const TRAILER_Y = 1.05
const CARRY_Y = 0.32
const FORK_LOW = 0.12
const ITEM_GAP = 1.35
const TRUCK_TRAVEL = { arrive: 7, leave: 6 }

// followJobs면 적치·피킹 지게차가 실제 작업을 따라간다
export function createMotion({ onTruck, followJobs = false } = {}) {
  let nextLoad = 0
  const loads = new Set()
  const makeLoad = (x, y, z) => {
    const load = { id: (nextLoad += 1), x, y, z, heading: 0, scale: 1 }
    loads.add(load)
    return load
  }

  const slots = [
    ...PUTAWAY_SLOTS.map((slot) => ({ ...slot, load: null })),
    ...PICK_SLOTS.map((slot) => ({ ...slot, load: makeLoad(slot.x, slot.y, slot.z) })),
  ]
  const slotsOf = (kind) => slots.filter((slot) => slot.kind === kind)

  // 입고 레일과 출고 검수대 위의 화물. 앞 화물과 간격을 두고 한 방향으로 흐른다
  const makeLine = () => ({ before: [], after: [], moving: false })
  const bays = DOCK_BAYS.map((bay) => ({
    ...bay,
    line: makeLine(),
    truckZ: TRUCK_Z.far,
    truckTarget: 'away',
    travel: null,
    busy: false,
    unload: false,
    load: false,
  }))
  const [in1, in2, out1, out2] = bays
  const outBays = [out1, out2]
  let putaway = false
  let picking = false

  // ---- 장비 공통 동작. yield마다 다음 프레임까지 기다린다 ----
  const vehicles = []
  function addVehicle(name, kind, x, z, heading, script, job = null) {
    const vehicle = { name, kind, job, x, z, heading, lift: FORK_LOW, slide: 0, cargo: null, plan: null, tone: null, stops: null, step: 0, done: 0, moving: false, speed: 0, dirX: 0, dirZ: 0, side: 0, offset: { x: 0, z: 0 } }
    vehicle.run = script(vehicle)
    vehicle.run.next()
    vehicles.push(vehicle)
    return vehicle
  }

  // stops는 동선에 번호로 표시할 지점. [x, z, 할 일] 순서로 적는다
  function setPlan(vehicle, tone, corners, stops) {
    vehicle.tone = tone
    vehicle.plan = roundPath(corners)
    vehicle.stops = stops.map(([x, z, label]) => ({ x, z, label }))
    vehicle.step = 0
  }

  function finishPlan(vehicle) {
    vehicle.plan = null
    vehicle.stops = null
    vehicle.tone = null
    vehicle.done += 1
  }

  // ---- 화물이 흐르는 줄 ----
  const roomAt = (items, z) => items.every((item) => Math.abs(item.z - z) >= ITEM_GAP)

  // way가 1이면 바깥쪽(+z), -1이면 안쪽(-z)으로 흐른다
  function moveLine(line, { gate, end, way, feed, speed }, delta) {
    const flow = (items, limit) =>
      items.forEach((item, index) => {
        const stop = index === 0 ? limit : items[index - 1].z - way * ITEM_GAP
        const next = item.z + way * speed * delta
        item.z = way > 0 ? Math.max(item.z, Math.min(stop, next)) : Math.min(item.z, Math.max(stop, next))
      })
    flow(line.before, gate)
    flow(line.after, end)
    line.moving = line.before.length > 0 || line.after.some((item) => Math.abs(item.z - end) > 0.01)
    if (line.before.length && Math.abs(line.before[0].z - gate) < 0.01) {
      loads.delete(line.before.shift())
    }
    if (feed && line.after.length < 3 && roomAt(line.after, gate)) {
      line.after.push(feed())
    }
  }

  // ---- 장비별 작업 순서 ----
  // 트럭에서 내려 컨베이어에 올린다
  const unloader = (bay) =>
    function* script(vehicle) {
      const rear = TRUCK_Z.park - TRUCK_REAR
      const grab = rear + 0.4
      for (;;) {
        yield* waitFor(() => bay.unload && bay.docked)
        bay.busy = true
        setPlan(vehicle, 'in', [[bay.x, grab], [bay.x, BELT.input]], [
          [bay.x, grab, '짐칸에서 화물 꺼내기'],
          [bay.x, BELT.input, '입고 레일에 올리기'],
        ])
        yield* liftTo(vehicle, TRAILER_Y)
        yield* shift(vehicle, grab - LOAD_REACH)
        vehicle.cargo = makeLoad(vehicle.x, TRAILER_Y, grab)
        vehicle.step = 1
        yield* liftTo(vehicle, TRAILER_Y + 0.14)
        yield* shift(vehicle, LANES.dock)
        bay.busy = false
        yield* turnTo(vehicle, FACE_BACK)
        yield* waitFor(() => roomAt(bay.line.before, BELT.input))
        yield* shift(vehicle, BELT.input + LOAD_REACH)
        yield* liftTo(vehicle, BELT.y)
        bay.line.before.push(vehicle.cargo)
        vehicle.cargo = null
        yield* shift(vehicle, LANES.dock)
        finishPlan(vehicle)
        yield* turnTo(vehicle, FACE_FRONT)
        yield* liftTo(vehicle, FORK_LOW)
        yield* pause(1.2)
      }
    }

  const laneRoute = (slot) =>
    slot.lane === 'middle'
      ? [[LANES.side, LANES.front], [LANES.side, LANES.middle], [slot.x, LANES.middle]]
      : [[slot.x, LANES.front]]

  const reversed = (corners) => [...corners].reverse()

  // 검수를 마친 화물을 받아 랙 빈 칸에 넣는다
  function* putawayScript(vehicle) {
    const { x, line } = in2
    const home = [x, LANES.front]
    let turn = 0
    for (;;) {
      yield* waitFor(() => putaway && line.after[0]?.z <= BELT.end + 0.02)
      const empty = slotsOf('putaway').filter((slot) => !slot.load)
      if (empty.length === 0) {
        yield* clearOldest('putaway')
        continue
      }
      const slot = empty[(turn * 5) % empty.length]
      turn += 1
      const route = laneRoute(slot)
      setPlan(vehicle, 'in', [[x, BELT.end], home, ...route, [slot.x, slot.z]], [
        [x, BELT.end, '검수를 마친 화물 받기'],
        [...route.at(-1), '주 통로로 옮기기'],
        [slot.x, slot.z, `${slot.code} 랙 ${slot.level + 1}단에 적치`],
      ])
      yield* liftTo(vehicle, BELT.y)
      yield* shift(vehicle, BELT.end - LOAD_REACH)
      vehicle.cargo = line.after.shift()
      vehicle.step = 1
      yield* liftTo(vehicle, BELT.y + 0.14)
      yield* shift(vehicle, LANES.front)
      yield* liftTo(vehicle, CARRY_Y)
      yield* drive(vehicle, route)
      vehicle.step = 2
      yield* storeCargo(vehicle, slot)
      finishPlan(vehicle)
      yield* drive(vehicle, [...reversed(route).slice(1), home])
      yield* turnTo(vehicle, FACE_FRONT)
    }
  }

  function* storeCargo(vehicle, slot) {
    const lane = LANES[slot.lane]
    yield* turnTo(vehicle, slot.face > 0 ? FACE_BACK : FACE_FRONT)
    yield* liftTo(vehicle, slot.y + 0.14)
    yield* shift(vehicle, slot.z + slot.face * LOAD_REACH)
    yield* liftTo(vehicle, slot.y)
    slot.load = vehicle.cargo
    vehicle.cargo = null
    yield* shift(vehicle, lane)
    yield* liftTo(vehicle, FORK_LOW)
  }

  // 칸이 모두 차거나 비면 한 칸을 서서히 정리해 이어서 움직인다
  function* clearOldest(kind) {
    const slot = slotsOf(kind).filter((item) => item.load).sort((a, b) => a.load.id - b.load.id)[0]
    while (slot.load.scale > 0.02) {
      slot.load.scale -= 1.6 * (yield)
    }
    loads.delete(slot.load)
    slot.load = null
  }

  function* restock(kind) {
    const slot = slotsOf(kind).find((item) => !item.load)
    slot.load = makeLoad(slot.x, slot.y, slot.z)
    slot.load.scale = 0.02
    while (slot.load.scale < 1) {
      slot.load.scale = Math.min(1, slot.load.scale + 1.6 * (yield))
    }
  }

  // 랙에서 꺼내 출고 검수대에 올린다. 도크에 선 차량과 관계없이 피킹 중인 주문이 있으면 움직인다
  function* pickScript(vehicle) {
    let turn = 0
    for (;;) {
      yield* waitFor(() => picking && outBays.some((bay) => bay.line.before.length < 1))
      const ready = outBays.filter((bay) => bay.line.before.length < 1)
      const bay = ready[turn % ready.length]
      const filled = slotsOf('pick').filter((slot) => slot.load)
      if (filled.length < 3) {
        yield* restock('pick')
        continue
      }
      const slot = filled[(turn * 5) % filled.length]
      turn += 1
      const route = [[bay.x, LANES.front], [bay.x, SCANNER.input - LOAD_REACH]]
      setPlan(vehicle, 'out', [[slot.x, slot.z], [slot.x, LANES.front], ...route.slice(0, 1), [bay.x, SCANNER.input]], [
        [slot.x, slot.z, `${slot.code} 랙 ${slot.level + 1}단에서 꺼내기`],
        [...route[0], '주 통로로 옮기기'],
        [bay.x, SCANNER.input, '출고 검수대에 올리기'],
      ])
      yield* drive(vehicle, [[slot.x, LANES.front]])
      yield* turnTo(vehicle, FACE_BACK)
      yield* liftTo(vehicle, slot.y)
      yield* shift(vehicle, slot.z + LOAD_REACH)
      vehicle.cargo = slot.load
      slot.load = null
      vehicle.step = 1
      yield* liftTo(vehicle, slot.y + 0.14)
      yield* shift(vehicle, LANES.front)
      yield* liftTo(vehicle, SCANNER.y + 0.14)
      yield* drive(vehicle, route)
      vehicle.step = 2
      yield* turnTo(vehicle, FACE_FRONT)
      yield* waitFor(() => roomAt(bay.line.before, SCANNER.input))
      yield* liftTo(vehicle, SCANNER.y)
      bay.line.before.push(vehicle.cargo)
      vehicle.cargo = null
      finishPlan(vehicle)
      yield* shift(vehicle, LANES.front)
      yield* liftTo(vehicle, FORK_LOW)
    }
  }

  // 검수를 마친 화물을 받아 트럭 짐칸에 밀어 넣는다. 앞뒤로만 움직여 제자리에서 돌지 않는다
  const loader = (bay) =>
    function* script(vehicle) {
      vehicle.lift = 0.5
      for (;;) {
        yield* waitFor(() => bay.load && bay.docked && bay.line.after[0]?.z >= SCANNER.output - 0.02)
        setPlan(vehicle, 'out', [[bay.x, SCANNER.output], [bay.x, TRUCK_Z.park - TRUCK_REAR + 0.8]], [
          [bay.x, SCANNER.output, '검수를 마친 화물 받기'],
          [bay.x, TRUCK_Z.park - TRUCK_REAR + 0.8, '트럭 짐칸에 싣기'],
        ])
        yield* liftTo(vehicle, SCANNER.y)
        vehicle.cargo = bay.line.after.shift()
        vehicle.step = 1
        vehicle.slide = SCANNER.output - vehicle.z
        yield* slideTo(vehicle, 0)
        yield* liftTo(vehicle, 0.5)
        yield* waitFor(() => bay.docked)
        bay.busy = true
        yield* shift(vehicle, AGV_STOPS.dock, 1.6)
        yield* liftTo(vehicle, TRAILER_Y + 0.02)
        yield* slideTo(vehicle, 2.9)
        loads.delete(vehicle.cargo)
        vehicle.cargo = null
        vehicle.slide = 0
        yield* liftTo(vehicle, 0.5)
        bay.busy = false
        finishPlan(vehicle)
        yield* shift(vehicle, AGV_STOPS.pick, 1.6)
        yield* pause(0.8)
      }
    }

  const walker = (stops, wait) =>
    function* script(vehicle) {
      for (;;) {
        for (const stop of stops) {
          yield* drive(vehicle, [stop], 1.1)
          yield* pause(wait)
        }
      }
    }

  const followers = createFollowers({ setPlan, finishPlan, makeLoad, loads, outBays, inBay: in2, roomAt })

  const movers = createMovers({ setPlan, finishPlan, makeLoad, loads, places: followers.places })

  addVehicle('F-01', 'forklift', in2.x, LANES.front, FACE_FRONT, followJobs ? followers.putawayScript : putawayScript, '적치')
  addVehicle('F-02', 'forklift', in1.x, LANES.dock, FACE_FRONT, unloader(in1), '하차')
  addVehicle('F-03', 'forklift', 7, LANES.front, FACE_BACK, followJobs ? followers.pickScript : pickScript, '피킹')
  addVehicle('F-04', 'forklift', in2.x, LANES.dock, FACE_FRONT, unloader(in2), '하차')
  addVehicle('A-01', 'agv', out1.x, AGV_STOPS.pick, FACE_FRONT, loader(out1), '상차')
  addVehicle('A-02', 'agv', out2.x, AGV_STOPS.pick, FACE_FRONT, loader(out2), '상차')
  // 상온 랙과 냉동·냉장 창고 작업자. followJobs면 점검하다가 재고 이동이 있으면 옮긴다
  const keeper = (name, zone, stops, wait) =>
    addVehicle(name, 'worker', ...stops.at(-1), Math.PI / 2, followJobs ? movers.moverScript(zone, stops) : walker(stops, wait), followJobs ? '재고 이동' : null)
  keeper('W-01', 'ambient', [[2, -12.4], [2, -13.6], [-12, -13.6], [-12, -12.4]], 2.5)
  keeper('W-02', 'frozen', [[28.4, -15.7], [28.4, -18], [22, -18], [22, -15.7]], 3)
  keeper('W-03', 'chilled', [[28.4, -4.2], [28.4, -6.4], [22, -6.4], [22, -4.2]], 3)
  addVehicle('W-05', 'cart', 1, -5, Math.PI / 2, walker([[14.6, -5], [1, -5]], 4))

  // 로봇 팔과 이동 로봇이 상자를 쌓아 옮기는 구역
  const cell = createCell({ addVehicle, setPlan, finishPlan })

  // ---- 트럭 ----
  const TRUCK_SPOT = { docked: TRUCK_Z.park, queued: TRUCK_Z.queue, away: TRUCK_Z.far }

  // 짐을 다루는 중에는 떠나지 않고, 떠나는 중이면 다 나간 뒤에 새로 들어온다
  function moveTruck(bay, delta) {
    if (!bay.travel) {
      const to = TRUCK_SPOT[bay.truckTarget]
      if (bay.truckZ === to || bay.busy) {
        return
      }
      const leaving = to > bay.truckZ
      bay.travel = { from: bay.truckZ, to, t: 0, time: leaving ? TRUCK_TRAVEL.leave : TRUCK_TRAVEL.arrive }
      onTruck?.(bay, leaving ? 'leaving' : 'arriving')
    }
    const { from, to, time } = bay.travel
    bay.travel.t = Math.min(1, bay.travel.t + delta / time)
    const { t } = bay.travel
    bay.truckZ = from + (to - from) * (to > from ? t ** 3 : 1 - (1 - t) ** 3)
    if (t === 1) {
      bay.truckZ = to
      bay.travel = null
      onTruck?.(bay, bay.truckTarget)
    }
  }

  function syncCargo(vehicle) {
    const { cargo } = vehicle
    if (!cargo) {
      return
    }
    const reach = vehicle.kind === 'forklift' ? LOAD_REACH : vehicle.slide
    cargo.x = vehicle.x + Math.sin(vehicle.heading) * reach
    cargo.z = vehicle.z + Math.cos(vehicle.heading) * reach
    cargo.y = vehicle.lift
    cargo.heading = vehicle.heading
  }

  function step(delta) {
    bays.forEach((bay) => {
      moveTruck(bay, delta)
      bay.docked = bay.truckZ === TRUCK_Z.park && bay.truckTarget === 'docked'
    })
    vehicles.forEach((vehicle) => {
      // 지난 프레임에 비킨 만큼을 되돌리고 원래 동선에서 움직인다
      vehicle.x -= vehicle.offset.x
      vehicle.z -= vehicle.offset.z
      const { x, z } = vehicle
      vehicle.run.next(isBlocked(vehicle, vehicles) ? 0 : delta)
      const moved = Math.hypot(vehicle.x - x, vehicle.z - z)
      if (moved > 0) {
        vehicle.dirX = (vehicle.x - x) / moved
        vehicle.dirZ = (vehicle.z - z) / moved
      }
      vehicle.offset = sideStep(vehicle, vehicles, delta)
      vehicle.x += vehicle.offset.x
      vehicle.z += vehicle.offset.z
      syncCargo(vehicle)
    })
    cell.step(delta)
    bays.forEach((bay) => {
      if (bay.kind === 'out') {
        const feed = bay.load ? () => makeLoad(bay.x, SCANNER.y, SCANNER.gate) : null
        moveLine(bay.line, { gate: SCANNER.gate, end: SCANNER.output, way: 1, speed: 0.6, feed }, delta)
        return
      }
      // 1번 레일은 게이트에서 상자로 나뉘어 상자 적재 구역이 이어받는다
      const feed = bay === in2 && putaway ? () => makeLoad(bay.x, BELT.y, BELT.gate) : null
      moveLine(bay.line, { gate: BELT.gate, end: BELT.end, way: -1, speed: 0.9, feed }, delta)
    })
  }

  // 하역장별 작업. truck은 docked, queued, away 중 하나
  function setWork({ docks, putaway: storing, picking: collecting }) {
    putaway = storing
    picking = collecting
    bays.forEach((bay) => {
      const work = docks[bay.id] ?? {}
      bay.truckTarget = work.truck ?? 'away'
      bay.unload = Boolean(work.unload)
      bay.load = Boolean(work.load)
    })
    // 입고 작업이 있으면 상자를 쌓고, 출고 작업이 있으면 내보낸다
    cell.setWork({ fill: putaway || bays.some((bay) => bay.unload), drain: picking || bays.some((bay) => bay.load) })
  }

  // 움직임 없이 트럭만 제자리에 놓는다
  function settle() {
    bays.forEach((bay) => {
      bay.truckZ = TRUCK_SPOT[bay.truckTarget]
      bay.travel = null
      bay.docked = bay.truckTarget === 'docked'
    })
  }

  function setJobs(result) {
    followers.setJobs(result)
    movers.setMoves(result?.move)
  }

  // 움직임을 줄인 화면에서 step 대신 부른다
  function settleJobs() {
    movers.settle()
    vehicles.forEach(syncCargo)
  }

  return { step, settle, setWork, setJobs, settleJobs, setPlaces: followers.setPlaces, vehicles, loads, bays, cell }
}
