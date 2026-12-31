import assert from 'node:assert/strict'
import { test } from 'node:test'
import { createJobFeed } from '../src/pages/hub/hubJobs.js'
import { placeShelves } from '../src/pages/hub/hubLive.js'
import { createMotion } from '../src/pages/hub/hubMotion.js'
import { coldSpot, rackSpot } from '../src/pages/hub/hubSpots.js'

const cold = { 'R-01-01': 'chilled', 'R-03-04': 'chilled', 'F-01-01': 'frozen', 'F-02-01': 'frozen' }
const move = (over) => ({ role: 'move', taskId: 25, product: '저지방 우유 묶음', quantity: 6, from: 'R-03-04', to: 'R-01-01', locationCode: 'R-03-04 → R-01-01', status: 'REQUESTED', ...over })

function setup() {
  const motion = createMotion({ followJobs: true })
  motion.setPlaces([], cold)
  const worker = (name) => motion.vehicles.find((item) => item.name === name)
  const run = (seconds = 40) => {
    for (let i = 0; i < seconds * 20; i += 1) motion.step(0.05)
  }
  const send = (open, moves = []) => {
    motion.setJobs({ move: { open, moves } })
    run()
  }
  return { motion, send, chilled: worker('W-03'), frozen: worker('W-02') }
}

const isAt = (vehicle, code) => {
  const spot = coldSpot(code, cold)
  return Math.hypot(vehicle.x - spot.x, vehicle.z - spot.z) < 0.8
}

test('이동을 요청하면 그 창고 작업자만 출발 위치에 가서 기다린다', () => {
  const { send, chilled, frozen } = setup()
  send([move()])
  assert.ok(isAt(chilled, 'R-03-04'))
  assert.equal(chilled.cargo, null)
  assert.equal(chilled.task.taskId, 25)
  assert.deepEqual(chilled.stops.map((stop) => stop.label), ['R-03-04에서 꺼내기', 'R-01-01에 놓기'])
  assert.ok(!frozen.task)
  assert.equal(frozen.stops, null)
})

test('이동을 시작하면 상자를 들고 도착 위치로 가고, 완료하면 내려놓는다', () => {
  const { send, chilled } = setup()
  send([move({ status: 'IN_PROGRESS' })])
  assert.ok(isAt(chilled, 'R-01-01'))
  assert.ok(chilled.cargo)
  assert.equal(chilled.done, 0)
  send([], [move({ status: 'COMPLETED' })])
  assert.equal(chilled.cargo, null)
  assert.equal(chilled.done, 1)
})

test('냉동 창고 이동은 냉동 창고 작업자가 처음부터 끝까지 옮긴다', () => {
  const { motion, chilled, frozen } = setup()
  motion.setJobs({ move: { open: [], moves: [move({ from: 'F-01-01', to: 'F-02-01', status: 'COMPLETED' })] } })
  // 옮긴 뒤에는 점검 동선으로 돌아가므로 지나간 자리를 기록한다
  const visited = new Set()
  for (let i = 0; i < 800; i += 1) {
    motion.step(0.05)
    for (const code of ['F-01-01', 'F-02-01']) if (isAt(frozen, code)) visited.add(code)
  }
  assert.deepEqual([...visited], ['F-01-01', 'F-02-01'])
  assert.equal(frozen.done, 1)
  assert.equal(chilled.done, 0)
})

test('취소하면 상자를 내려놓고 점검 동선으로 돌아간다', () => {
  const { send, chilled } = setup()
  send([move({ status: 'IN_PROGRESS' })])
  send([])
  assert.equal(chilled.cargo, null)
  assert.equal(chilled.stops, null)
  assert.ok(!chilled.task)
  assert.equal(chilled.done, 0)
})

test('목록에서 빠진 이동은 완료된 것만 옮길 실적으로 알린다', async () => {
  const item = (id, status) => ({ id, status, productName: '우유', lotNumber: `LOT-${id}`, quantity: 6, fromLocationCode: 'R-03-04', toLocationCode: 'R-01-01', requestedAt: `2026-12-30T10:0${id}:00` })
  let list = [item(1, 'REQUESTED'), item(2, 'REQUESTED')]
  const feed = createJobFeed({
    picking: async () => [],
    pickedUp: async () => [],
    putaways: async () => [],
    movements: async (status, lotNumber) => list.filter((entry) => entry.status === status && (!lotNumber || entry.lotNumber === lotNumber)),
  })
  assert.deepEqual((await feed.poll()).move.open.map((entry) => entry.taskId), [2, 1])
  list = [item(1, 'COMPLETED'), item(2, 'CANCELLED')]
  const { move: result } = await feed.poll()
  assert.deepEqual(result.open, [])
  assert.deepEqual(result.moves.map((entry) => entry.taskId), [1])
})

test('상온 랙 사이 이동은 W-01이 다른 통로까지 옮기고 냉동·냉장 작업자는 움직이지 않는다', () => {
  const { motion, send, chilled, frozen } = setup()
  const { cells } = placeShelves([{ code: 'A-01-01' }, { code: 'C-02-01' }])
  motion.setPlaces(cells, cold)
  const worker = motion.vehicles.find((item) => item.name === 'W-01')
  const near = (code) => Math.hypot(worker.x - rackSpot(code, cells).x, worker.z - rackSpot(code, cells).z) < 0.8
  const ambient = { from: 'A-01-01', to: 'C-02-01', locationCode: 'A-01-01 → C-02-01' }

  send([move(ambient)])
  assert.ok(near('A-01-01'))
  assert.equal(worker.task.taskId, 25)
  assert.ok(!chilled.task && !frozen.task)

  send([move({ ...ambient, status: 'IN_PROGRESS' })])
  assert.ok(near('C-02-01'))
  assert.ok(worker.cargo)

  send([], [move({ ...ambient, status: 'COMPLETED' })])
  assert.equal(worker.cargo, null)
  assert.equal(worker.done, 1)
})

test('도착해도 완료를 입력하기 전에는 상자를 든 채 기다린다', () => {
  const { motion, send, chilled } = setup()
  const started = move({ status: 'IN_PROGRESS' })
  send([move()])
  motion.setJobs({ move: { open: [started], moves: [] } })
  for (let i = 0; i < 10; i += 1) motion.step(0.05)
  assert.equal(chilled.note, '옮기는 중')
  send([started])
  assert.ok(isAt(chilled, 'R-01-01'))
  assert.equal(chilled.note, '완료 입력 대기')
  assert.ok(chilled.cargo)
  assert.equal(chilled.done, 0)
})

test('점검하며 걷는 중에도 이동 요청이 오면 바로 맡는다', () => {
  const { motion, chilled } = setup()
  for (let i = 0; i < 60; i += 1) motion.step(0.05)
  assert.ok(chilled.moving)
  motion.setJobs({ move: { open: [move()], moves: [] } })
  for (let i = 0; i < 4; i += 1) motion.step(0.05)
  assert.equal(chilled.task?.taskId, 25)
  assert.ok(chilled.stops)
})

// 움직임을 줄인 화면은 step을 부르지 않는다
test('움직임을 줄인 화면은 걷지 않고 맡은 이동과 자리를 바로 보여 준다', () => {
  const { motion, chilled, frozen } = setup()
  const show = (open) => {
    motion.setJobs({ move: { open, moves: [] } })
    motion.settleJobs()
  }
  const home = [chilled.x, chilled.z]

  show([move()])
  assert.ok(isAt(chilled, 'R-03-04'))
  assert.equal(chilled.task.taskId, 25)
  assert.equal(chilled.note, '이동 요청 대기')
  assert.equal(chilled.cargo, null)
  assert.ok(!frozen.task)
  assert.equal(frozen.moving, false)

  show([move({ status: 'IN_PROGRESS' })])
  show([move({ status: 'IN_PROGRESS' })])
  assert.ok(isAt(chilled, 'R-01-01'))
  assert.equal(chilled.note, '완료 입력 대기')
  assert.equal(chilled.step, 1)
  assert.equal(motion.loads.has(chilled.cargo), true)
  assert.ok(Math.hypot(chilled.cargo.x - chilled.x, chilled.cargo.z - chilled.z) < 0.6)
  const held = motion.loads.size

  show([])
  assert.equal(chilled.cargo, null)
  assert.equal(motion.loads.size, held - 1)
  assert.equal(chilled.stops, null)
  assert.ok(!chilled.task)
  assert.equal(chilled.note, '')
  assert.deepEqual([chilled.x, chilled.z], home)
})

test('진행 중인 모습을 못 본 피킹도 완료 목록에 새로 올라오면 옮길 실적으로 알린다', async () => {
  let done = [{ id: 1, outboundOrderId: 10 }]
  const feed = createJobFeed({
    picking: async () => [],
    pickedUp: async () => done,
    pickingOf: async (orderId) => ({
      id: 2,
      outboundOrderId: orderId,
      pickingStatus: 'COMPLETED',
      lines: [{ allocationId: 5, pickSequence: 1, quantity: 3, locationCode: 'A-01-01' }],
    }),
    allocations: async () => [{ id: 5, outboundLineId: 7 }],
    order: async () => ({ lines: [{ id: 7, productName: '두부' }] }),
    putaways: async () => [],
    movements: async () => [],
  })
  assert.equal((await feed.poll()).pick.moves.length, 0)
  done = [{ id: 2, outboundOrderId: 20 }, ...done]
  const { moves } = (await feed.poll()).pick
  assert.deepEqual(moves.map((move) => [move.orderId, move.product, move.quantity]), [[20, '두부', 3]])
  assert.equal((await feed.poll()).pick.moves.length, 0)
})
