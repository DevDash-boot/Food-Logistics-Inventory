// 상자 적재 구역의 움직임. 로봇 팔, 이동 로봇, 상자를 나르는 작업자
import { CELL } from './hubLayout.js'
import { angleDiff, drive, glide, liftTo, pause, turnTo, waitFor } from './hubDrive.js'

const POD_SIZE = 8
const GAP = 0.82
const HOVER = 1.85
const FACE_LEFT = -Math.PI / 2

const smooth = (t) => t * t * (3 - 2 * t)
const mix = (a, b, t) => a + (b - a) * t

// 선반에 쌓는 자리. 한 층에 네 개씩 두 층
function podSpot(index) {
  return {
    x: index % 2 ? 0.28 : -0.28,
    y: CELL.podDeck + Math.floor(index / 4) * (CELL.carton.h + 0.02),
    z: index % 4 < 2 ? -0.28 : 0.28,
  }
}

export function createCell({ addVehicle, setPlan, finishPlan }) {
  const cartons = new Set()
  let nextCarton = 0
  const makeCarton = (x, y, z) => {
    const carton = { id: (nextCarton += 1), x, y, z, heading: 0 }
    cartons.add(carton)
    return carton
  }

  const { rail, out } = CELL
  const work = { fill: false, drain: false }
  const railItems = []
  const outItems = []
  let railTaker = null

  const place = (spot, kind) => ({ ...spot, kind, pod: null })
  const stations = CELL.arms.map((arm) => place(arm.station, arm.job))
  const spotsOf = (kind) => stations.filter((spot) => spot.kind === kind)
  const fullSlots = CELL.full.map((spot) => place(spot, 'full'))
  const emptySlots = CELL.empty.map((spot) => place(spot, 'empty'))
  const pods = []
  function addPod(spot, count) {
    const pod = { id: pods.length + 1, x: spot.x, y: 0, z: spot.z, cartons: [], moving: false }
    for (let index = 0; index < count; index += 1) {
      pod.cartons.push(makeCarton(0, 0, 0))
    }
    pods.push(pod)
    spot.pod = pod
  }
  stations.forEach((spot, index) => addPod(spot, [2, 5, 6][index]))
  ;[0, 1, 3].forEach((index) => addPod(fullSlots[index], index === 1 ? 5 : POD_SIZE))
  ;[1, 3].forEach((index) => addPod(emptySlots[index], 0))
  for (let z = rail.end; z < rail.z0 - 1; z += GAP) {
    railItems.push(makeCarton(rail.x, rail.y, z))
  }

  // 상자를 손이나 팔 없이 짧은 거리만 옮긴다
  function* handOver(carton, to, time) {
    const from = { x: carton.x, y: carton.y, z: carton.z }
    let t = 0
    while (t < 1) {
      t = Math.min(1, t + (yield) / time)
      const at = smooth(t)
      carton.x = mix(from.x, to.x, at)
      carton.y = mix(from.y, to.y, at)
      carton.z = mix(from.z, to.z, at)
    }
  }

  // ---- 로봇 팔 ----
  const arms = CELL.arms.map((spot, index) => ({
    ...spot,
    station: stations[index],
    tip: { yaw: spot.rest, reach: 1.3, y: HOVER },
    held: null,
    done: 0,
  }))

  function* reachTo(arm, target, time) {
    const from = { ...arm.tip }
    let t = 0
    while (t < 1) {
      t = Math.min(1, t + (yield) / time)
      const at = smooth(t)
      Object.keys(from).forEach((key) => {
        arm.tip[key] = mix(from[key], target[key], at)
      })
    }
  }

  // 지점을 팔 기준의 방향과 거리로 바꾼다. 방향은 정해 둔 쪽으로 돌게 맞춘다
  function aim(arm, x, z, near) {
    const yaw = Math.atan2(x - arm.x, z - arm.z)
    return { yaw: near + angleDiff(yaw, near), reach: Math.hypot(x - arm.x, z - arm.z) }
  }

  // 레일의 상자를 선반에 쌓는다
  function* stackScript(arm) {
    const { h } = CELL.carton
    for (;;) {
      yield* waitFor(() => {
        const { pod } = arm.station
        return work.fill && pod && !pod.moving && pod.cartons.length < POD_SIZE && railTaker === null && railItems[0]?.z <= rail.end + 0.01
      })
      railTaker = arm
      const pick = aim(arm, rail.x, rail.end, arm.pick)
      yield* reachTo(arm, { ...pick, y: HOVER }, 1.1)
      yield* reachTo(arm, { ...pick, y: rail.y + h }, 0.6)
      yield* pause(0.15)
      arm.held = railItems.shift()
      yield* reachTo(arm, { ...pick, y: HOVER }, 0.6)
      yield* reachTo(arm, { yaw: arm.rest, reach: 1.5, y: HOVER }, 1.2)
      railTaker = null
      const { pod } = arm.station
      const spot = podSpot(pod.cartons.length)
      const drop = aim(arm, pod.x + spot.x, pod.z + spot.z, arm.drop)
      yield* reachTo(arm, { ...drop, y: HOVER }, 1.2)
      yield* reachTo(arm, { ...drop, y: spot.y + h }, 0.6)
      pod.cartons.push(arm.held)
      arm.held = null
      arm.done += 1
      yield* pause(0.15)
      yield* reachTo(arm, { ...drop, y: HOVER }, 0.5)
      yield* reachTo(arm, { yaw: arm.rest, reach: 1.3, y: HOVER }, 0.8)
    }
  }
  const beltClear = () => outItems.every((item) => item.x < unstackX - GAP || item.x > unstackX + GAP + 1.6)
  const unstackX = CELL.arms.find((arm) => arm.job === 'unstack').x

  // 선반의 상자를 내려 택배 벨트에 싣는다
  function* unstackScript(arm) {
    const { h } = CELL.carton
    for (;;) {
      yield* waitFor(() => {
        const { pod } = arm.station
        return work.drain && pod && !pod.moving && pod.cartons.length > 0
      })
      const { pod } = arm.station
      const spot = podSpot(pod.cartons.length - 1)
      const pick = aim(arm, pod.x + spot.x, pod.z + spot.z, arm.pick)
      yield* reachTo(arm, { ...pick, y: HOVER }, 1)
      yield* reachTo(arm, { ...pick, y: spot.y + h }, 0.6)
      yield* pause(0.15)
      arm.held = pod.cartons.pop()
      yield* reachTo(arm, { ...pick, y: HOVER }, 0.6)
      const drop = aim(arm, arm.x, out.z, arm.drop)
      yield* reachTo(arm, { ...drop, y: HOVER }, 1.2)
      yield* waitFor(beltClear)
      yield* reachTo(arm, { ...drop, y: out.y + h }, 0.6)
      outItems.push(arm.held)
      outItems.sort((a, b) => a.x - b.x)
      arm.held = null
      arm.done += 1
      yield* reachTo(arm, { ...drop, y: HOVER }, 0.5)
      yield* reachTo(arm, { yaw: arm.rest, reach: 1.4, y: HOVER }, 0.8)
    }
  }
  arms.forEach((arm) => {
    arm.run = (arm.job === 'stack' ? stackScript : unstackScript)(arm)
    arm.run.next()
  })

  // ---- 선반째 옮기는 이동 로봇 ----
  const home = { ...CELL.home, via: [] }
  let carrying = null // 작업자가 상자를 꺼내는 선반

  function nextErrand() {
    const vacant = spotsOf('stack').find((spot) => !spot.pod)
    const spare = emptySlots.find((spot) => spot.pod)
    if (vacant && spare) {
      return { from: spare, to: vacant, label: '빈 선반 가져오기' }
    }
    const loaded = spotsOf('stack').find((spot) => spot.pod?.cartons.length === POD_SIZE)
    const room = fullSlots.find((spot) => !spot.pod)
    if (loaded && room) {
      return { from: loaded, to: room, label: '쌓은 상자 보관하기' }
    }
    const drained = [...spotsOf('unstack'), ...fullSlots].find(
      (spot) => spot.pod && !spot.pod.moving && spot.pod.cartons.length === 0 && spot.pod !== carrying,
    )
    const free = emptySlots.find((spot) => !spot.pod)
    if (drained && free) {
      return { from: drained, to: free, label: '빈 선반 되돌리기' }
    }
    const waiting = spotsOf('unstack').find((spot) => !spot.pod)
    const next = fullSlots.filter((spot) => spot.pod?.cartons.length > 0 && spot.pod !== carrying).sort((a, b) => b.pod.cartons.length - a.pod.cartons.length)[0]
    if (work.drain && waiting && next) {
      return { from: next, to: waiting, label: '출고할 선반 가져오기' }
    }
    return null
  }

  const joinPath = (from, to) => [...from.via, ...[...to.via].reverse(), [to.x, to.z]]

  function* follow(vehicle, corners) {
    for (const [x, z] of corners) {
      if (Math.hypot(x - vehicle.x, z - vehicle.z) > 0.01) {
        yield* glide(vehicle, x, z)
      }
    }
  }

  function* robotScript(vehicle) {
    let at = home
    vehicle.lift = 0
    for (;;) {
      const errand = nextErrand()
      if (!errand) {
        yield
        continue
      }
      const { from, to, label } = errand
      const { pod } = from
      const start = from === at ? [] : joinPath(at, from)
      setPlan(vehicle, 'in', [[vehicle.x, vehicle.z], ...start, ...joinPath(from, to)], [
        [from.x, from.z, '선반 밑으로 들어가 들기'],
        [to.x, to.z, label],
      ])
      to.pod = pod
      pod.moving = true
      yield* follow(vehicle, start)
      yield* liftTo(vehicle, 0.08)
      vehicle.pod = pod
      vehicle.step = 1
      from.pod = null
      yield* follow(vehicle, joinPath(from, to))
      yield* liftTo(vehicle, 0)
      vehicle.pod = null
      pod.moving = false
      at = to
      finishPlan(vehicle)
      yield* pause(0.6)
    }
  }
  const robot = addVehicle('R-01', 'amr', home.x, home.z, 0, robotScript, '선반 운반')

  // ---- 상자를 들어 택배 벨트로 나르는 작업자 ----
  const roomOnBelt = () => outItems.every((item) => Math.abs(item.x - out.drop) >= GAP)

  function* carrierScript(vehicle) {
    vehicle.slide = 0.52
    vehicle.lift = 1.0
    for (;;) {
      const usable = () => fullSlots.filter((spot) => spot.pod && !spot.pod.moving && spot.pod.cartons.length > 0)
      yield* waitFor(() => work.drain && usable().length > 0)
      const spot = usable().sort((a, b) => a.pod.cartons.length - b.pod.cartons.length)[0]
      const { pod } = spot
      carrying = pod
      setPlan(vehicle, 'out', [[vehicle.x, vehicle.z], [CELL.walk, spot.z], [CELL.walk, out.z]], [
        [CELL.walk, spot.z, '선반에서 상자 들기'],
        [CELL.walk, out.z, '택배 벨트에 올리기'],
      ])
      yield* drive(vehicle, [[CELL.walk, spot.z]], 1.3)
      yield* turnTo(vehicle, FACE_LEFT)
      const carton = pod.cartons.pop()
      vehicle.grip = true
      yield* handOver(carton, { x: vehicle.x - vehicle.slide, y: vehicle.lift, z: vehicle.z }, 0.7)
      vehicle.cargo = carton
      vehicle.step = 1
      yield* drive(vehicle, [[CELL.walk, out.z]], 1.2)
      yield* turnTo(vehicle, FACE_LEFT)
      yield* waitFor(roomOnBelt)
      vehicle.cargo = null
      carton.heading = 0
      yield* handOver(carton, { x: out.drop, y: out.y, z: out.z }, 0.6)
      outItems.push(carton)
      vehicle.grip = false
      carrying = null
      finishPlan(vehicle)
      yield* pause(0.4)
    }
  }
  addVehicle('W-04', 'worker', CELL.walk, -16.5, 0, carrierScript, '상자 운반')

  function step(delta) {
    // 레일 끝에서 멈춰 로봇 팔을 기다린다
    railItems.forEach((item, index) => {
      const stop = index === 0 ? rail.end : railItems[index - 1].z + GAP
      item.z = Math.min(item.z, Math.max(stop, item.z - 0.7 * delta))
    })
    if (work.fill && (railItems.at(-1)?.z ?? -Infinity) < rail.z0 - GAP) {
      railItems.push(makeCarton(rail.x, rail.y, rail.z0))
    }
    outItems.forEach((item) => {
      item.x -= 0.8 * delta
    })
    if (outItems[0]?.x < out.end) {
      cartons.delete(outItems.shift())
    }

    arms.forEach((arm) => {
      arm.run.next(delta)
      if (arm.held) {
        arm.held.x = arm.x + Math.sin(arm.tip.yaw) * arm.tip.reach
        arm.held.z = arm.z + Math.cos(arm.tip.yaw) * arm.tip.reach
        arm.held.y = arm.tip.y - CELL.carton.h
      }
    })
    if (robot.pod) {
      Object.assign(robot.pod, { x: robot.x, z: robot.z, y: robot.lift })
    }
    settlePods()
  }

  function settlePods() {
    pods.forEach((pod) =>
      pod.cartons.forEach((carton, index) => {
        const spot = podSpot(index)
        carton.x = pod.x + spot.x
        carton.y = pod.y + spot.y
        carton.z = pod.z + spot.z
      }),
    )
  }
  settlePods()

  return { cartons, pods, arms, work, step, setWork: (next) => Object.assign(work, next), size: POD_SIZE }
}
