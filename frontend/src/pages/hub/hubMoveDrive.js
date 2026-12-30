// 냉동·냉장 창고와 상온 랙의 작업자가 실제 재고 이동을 따라간다. 요청하면 출발 위치에서 기다리고, 시작하면 상자를 들고 옮긴다
import { drive, pause, turnTo } from './hubDrive.js'
import { LANES } from './hubLayout.js'
import { coldSpot, rackSpot } from './hubSpots.js'

const HOLD_HEIGHT = 0.9
const HOLD_REACH = 0.45
const BOX_SCALE = 0.45
// 옮길 때는 빠르게, 점검할 때는 천천히 걷는다
const WALK = 2.2
const STROLL = 1.1
// 기다려도 맡을 창고가 없는 실적이 쌓이지 않게 남기는 수
const QUEUE_MAX = 20

export function createMovers({ setPlan, finishPlan, makeLoad, loads, places }) {
  const jobs = { open: [], queue: [] }
  // 도착을 알린 이동
  const arrived = new Set()
  let arrive = null

  const setArrive = (handler) => {
    arrive = handler
  }

  // null이면 조회에 실패한 것이라 그대로 둔다
  function setMoves(next) {
    if (next) {
      jobs.open = next.open
      jobs.queue = [...jobs.queue, ...next.moves].slice(-QUEUE_MAX)
    }
  }

  // zone은 frozen, chilled, ambient 중 하나. 그 구역 밖의 위치는 null
  const spotOf = (zone, code) => {
    if (zone === 'ambient') {
      return rackSpot(code, places.cells)
    }
    return places.cold[code] === zone ? coldSpot(code, places.cold) : null
  }

  // from에서 to까지의 길. 랙은 왼쪽 통로를 거쳐 다른 줄로, 창고 안은 가운데를 거친다
  const way = (zone, from, to) => {
    const end = [to.x, to.z]
    if (zone !== 'ambient') {
      return [...(from?.aisle ? [from.aisle] : []), ...(to.aisle ? [to.aisle] : []), end]
    }
    return Math.abs(from.z - to.z) < 2 ? [end] : [[LANES.side, from.z], [LANES.side, to.z], end]
  }

  // patrol은 할 일이 없을 때 도는 점검 지점
  const moverScript = (zone, patrol) =>
    function* script(vehicle) {
      const here = (move) => spotOf(zone, move.from) !== null && spotOf(zone, move.to) !== null
      let at = null
      let holding = null
      let shown = null
      let turn = 0

      const drop = () => {
        if (vehicle.cargo) {
          loads.delete(vehicle.cargo)
          vehicle.cargo = null
        }
        holding = null
      }

      const clearPlan = () => {
        shown = null
        vehicle.plan = null
        vehicle.stops = null
        vehicle.tone = null
      }

      function show(move, step) {
        const from = spotOf(zone, move.from)
        const to = spotOf(zone, move.to)
        setPlan(vehicle, 'out', [[from.x, from.z], ...way(zone, from, to)], [
          [from.x, from.z, `${move.from}에서 꺼내기`],
          [to.x, to.z, `${move.to}에 놓기`],
        ])
        vehicle.step = step
      }

      function* walk(code) {
        const spot = spotOf(zone, code)
        if (at?.code === code) {
          return
        }
        yield* drive(vehicle, way(zone, at ?? vehicle, spot), WALK)
        yield* turnTo(vehicle, spot.face)
        at = { ...spot, code }
      }

      function* pickUp(move) {
        yield* walk(move.from)
        vehicle.lift = HOLD_HEIGHT
        vehicle.slide = HOLD_REACH
        vehicle.cargo = makeLoad(vehicle.x, HOLD_HEIGHT, vehicle.z)
        vehicle.cargo.scale = BOX_SCALE
        holding = move.taskId
      }

      for (;;) {
        const done = jobs.queue.find(here)
        const move = done ?? jobs.open.find(here)
        vehicle.task = move
        vehicle.note = done || move?.status === 'IN_PROGRESS' ? '옮기는 중' : move ? '이동 요청 대기' : ''
        if (done) {
          if (holding !== done.taskId) {
            drop()
            show(done, 0)
            yield* pickUp(done)
          }
          show(done, 1)
          yield* walk(done.to)
          yield* pause(0.8)
          drop()
          finishPlan(vehicle)
          shown = null
          jobs.queue.splice(jobs.queue.indexOf(done), 1)
        } else if (move) {
          if (holding !== null && holding !== move.taskId) {
            drop()
          }
          const key = `${move.taskId}:${move.status}`
          if (key !== shown) {
            if (move.status === 'IN_PROGRESS') {
              if (holding === null) {
                show(move, 0)
                yield* pickUp(move)
              }
              show(move, 1)
              yield* walk(move.to)
              if (move.auto && !arrived.has(move.taskId)) {
                arrived.add(move.taskId)
                arrive?.(move)
              }
            } else {
              drop()
              show(move, 0)
              yield* walk(move.from)
            }
            shown = key
          }
        } else {
          drop()
          if (shown !== null) {
            clearPlan()
          }
          const [x, z] = patrol[turn % patrol.length]
          const route = at ? way(zone, at, { x, z }) : [[x, z]]
          at = null
          turn += 1
          // 걷는 중에 할 일이 생기면 점검을 멈춘다
          const leg = drive(vehicle, route, STROLL)
          let step = leg.next()
          while (!step.done && !jobs.queue.some(here) && !jobs.open.some(here)) {
            step = leg.next(yield)
          }
          vehicle.moving = false
          vehicle.speed = 0
          if (step.done) {
            yield* pause(1)
          }
        }
        yield
      }
    }

  return { moverScript, setMoves, setArrive }
}
