// 실제 피킹·적치 작업을 따라가는 지게차. 다음 자리에서 기다리고, 실적이 들어오면 옮긴다
import { BELT, LANES, LOAD_REACH, SCANNER } from './hubLayout.js'
import { drive, liftTo, shift, turnTo, waitFor } from './hubDrive.js'
import { spotFor, zoneFor } from './hubSpots.js'

const FACE_FRONT = 0
const FACE_BACK = Math.PI
const FACE_EAST = Math.PI / 2
const FORK_LOW = 0.12
const PICK_HOME = [7, LANES.front]
// 랙에 남겨 두는 적치 화물 수
const STORED_MAX = 12

export function createFollowers({ setPlan, finishPlan, makeLoad, loads, outBays, inBay, roomAt }) {
  const places = { cells: [], cold: {} }
  const roles = {
    pick: { waiting: null, queue: [], skipped: [], vehicle: null },
    putaway: { waiting: null, queue: [], skipped: [], vehicle: null },
  }

  function show(state) {
    const { vehicle } = state
    if (vehicle) {
      vehicle.task = state.queue[0] ?? state.waiting
      vehicle.note = state.queue.length ? '옮기는 중' : state.waiting ? '실적 대기' : ''
      vehicle.skipped = state.skipped
    }
  }

  // null인 쪽은 조회에 실패한 것이라 그대로 둔다
  function setJobs(result) {
    Object.entries(roles).forEach(([role, state]) => {
      const next = result?.[role]
      if (!next) {
        return
      }
      state.waiting = next.waiting
      state.queue.push(...next.moves)
      state.skipped = [...state.skipped, ...(next.skipped ?? [])].slice(-3)
      show(state)
    })
  }

  const setPlaces = (cells, cold) => Object.assign(places, { cells, cold })

  // 앞 통로에서 자리까지 간다
  function* go(vehicle, spot, tone, label) {
    setPlan(vehicle, tone, [[vehicle.x, vehicle.z], ...spot.path], [[spot.x, spot.z, label]])
    yield* drive(vehicle, spot.path)
    if (spot.kind !== 'aisle') {
      yield* turnTo(vehicle, spot.kind === 'cold' ? FACE_EAST : FACE_BACK)
    }
  }

  // 온 길을 거꾸로 밟아 앞 통로로 돌아온다
  function* back(vehicle, spot) {
    yield* drive(vehicle, [...spot.path].reverse().slice(1))
  }

  function* pickScript(vehicle) {
    const state = roles.pick
    state.vehicle = vehicle
    // 지금 서 있는 자리와 그 앞에 놓인 화물
    let at = null
    let box = null

    const clearBox = () => {
      if (box) {
        loads.delete(box)
        box = null
      }
    }
    const boxAt = (spot) => (spot.kind === 'cold' ? makeLoad(spot.x + LOAD_REACH, spot.y, spot.z) : makeLoad(spot.x, spot.y, spot.z))

    function* moveTo(spot, label) {
      clearBox()
      if (at) {
        yield* back(vehicle, at)
      }
      at = spot
      yield* go(vehicle, spot, 'out', label)
      if (spot.kind !== 'aisle') {
        box = boxAt(spot)
      }
    }

    function* carry(move) {
      const spot = spotFor(move.locationCode, places)
      if (at?.id !== spot.id) {
        yield* moveTo(spot, `${move.locationCode}에서 꺼내기`)
      }
      const load = box ?? makeLoad(vehicle.x, spot.y, vehicle.z)
      box = null
      yield* liftTo(vehicle, spot.y)
      if (spot.kind === 'rack') {
        yield* shift(vehicle, spot.z + LOAD_REACH)
      }
      vehicle.cargo = load
      yield* liftTo(vehicle, spot.y + 0.14)
      if (spot.kind === 'rack') {
        yield* shift(vehicle, spot.lane)
      }
      yield* liftTo(vehicle, SCANNER.y + 0.14)

      const bay = outBays.reduce((best, item) => (item.line.before.length < best.line.before.length ? item : best))
      const route = [[bay.x, LANES.front], [bay.x, SCANNER.input - LOAD_REACH]]
      setPlan(vehicle, 'out', [[spot.x, spot.z], ...[...spot.path].reverse(), ...route], [[bay.x, SCANNER.input, '출고 검수대에 올리기']])
      yield* back(vehicle, spot)
      at = null
      yield* drive(vehicle, route)
      yield* turnTo(vehicle, FACE_FRONT)
      yield* waitFor(() => roomAt(bay.line.before, SCANNER.input))
      yield* liftTo(vehicle, SCANNER.y)
      bay.line.before.push(vehicle.cargo)
      vehicle.cargo = null
      finishPlan(vehicle)
      yield* shift(vehicle, LANES.front)
      yield* liftTo(vehicle, FORK_LOW)
    }

    for (;;) {
      show(state)
      if (state.queue.length) {
        yield* carry(state.queue[0])
        state.queue.shift()
      } else if (state.waiting) {
        const spot = spotFor(state.waiting.locationCode, places)
        if (at?.id !== spot.id) {
          yield* moveTo(spot, `${state.waiting.locationCode}에서 대기`)
        }
      } else if (at) {
        clearBox()
        yield* back(vehicle, at)
        at = null
        vehicle.plan = null
        vehicle.stops = null
        yield* drive(vehicle, [PICK_HOME])
      }
      yield
    }
  }

  function* putawayScript(vehicle) {
    const state = roles.putaway
    state.vehicle = vehicle
    const home = [inBay.x, LANES.front]
    const stored = []
    // 화면에 그려 둔 예정 경로의 작업
    let preview = null

    const clearPreview = () => {
      if (preview !== null) {
        preview = null
        vehicle.plan = null
        vehicle.stops = null
        vehicle.tone = null
      }
    }

    // 화물을 받아 든 채 기다리는 동안 보관 유형 구역까지의 길을 보여 준다. 실제로 움직이지는 않는다
    function showPreview({ taskId, storageType }) {
      const zone = zoneFor(storageType)
      if (!zone) {
        clearPreview()
        return
      }
      if (preview !== taskId) {
        preview = taskId
        setPlan(vehicle, 'in', [[vehicle.x, vehicle.z], ...zone.path], [[zone.x, zone.z, zone.label]])
      }
    }

    // 레일 끝의 화물을 받아 든다
    function* take() {
      yield* liftTo(vehicle, BELT.y)
      yield* shift(vehicle, BELT.end - LOAD_REACH)
      vehicle.cargo = inBay.line.after.shift() ?? makeLoad(inBay.x, BELT.y, BELT.end)
      yield* liftTo(vehicle, BELT.y + 0.14)
      yield* shift(vehicle, LANES.front)
    }

    function* carry(move) {
      if (!vehicle.cargo) {
        yield* take()
      }
      const spot = spotFor(move.locationCode, places)
      yield* liftTo(vehicle, spot.kind === 'rack' ? spot.y + 0.14 : BELT.y)
      yield* go(vehicle, spot, 'in', `${move.locationCode}에 적치`)
      if (spot.kind === 'rack') {
        yield* shift(vehicle, spot.z + LOAD_REACH)
        yield* liftTo(vehicle, spot.y)
        stored.push(vehicle.cargo)
        if (stored.length > STORED_MAX) {
          loads.delete(stored.shift())
        }
      } else {
        loads.delete(vehicle.cargo)
      }
      vehicle.cargo = null
      if (spot.kind === 'rack') {
        yield* shift(vehicle, spot.lane)
      }
      finishPlan(vehicle)
      yield* liftTo(vehicle, FORK_LOW)
      yield* back(vehicle, spot)
      yield* drive(vehicle, [home])
      yield* turnTo(vehicle, FACE_FRONT)
    }

    for (;;) {
      show(state)
      if (state.queue.length) {
        clearPreview()
        yield* carry(state.queue[0])
        state.queue.shift()
      } else if (state.waiting && !vehicle.cargo) {
        yield* take()
      } else if (state.waiting) {
        showPreview(state.waiting)
      } else if (vehicle.cargo) {
        clearPreview()
        loads.delete(vehicle.cargo)
        vehicle.cargo = null
        yield* liftTo(vehicle, FORK_LOW)
      }
      yield
    }
  }

  return { pickScript, putawayScript, setJobs, setPlaces, places }
}
