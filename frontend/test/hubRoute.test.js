import assert from 'node:assert/strict'
import { test } from 'node:test'
import { createMotion } from '../src/pages/hub/hubMotion.js'

const waiting = (storageType) => ({ role: 'putaway', taskId: 1, orderId: 1, product: '우유', quantity: 3, storageType })

function run(motion, seconds = 30) {
  for (let i = 0; i < seconds * 20; i += 1) motion.step(0.05)
}

function follow(storageType) {
  const motion = createMotion({ followJobs: true })
  motion.setJobs({ putaway: { waiting: waiting(storageType), moves: [] } })
  run(motion)
  return { motion, forklift: motion.vehicles.find((item) => item.name === 'F-01') }
}

test('위치가 정해지기 전에도 적치 지게차는 보관 유형 구역까지 예정 경로를 보여 준다', () => {
  for (const [storageType, label] of [['CHILLED', '냉장'], ['FROZEN', '냉동'], ['AMBIENT', '상온']]) {
    const { forklift } = follow(storageType)
    assert.ok(forklift.plan?.length > 1, storageType)
    assert.match(forklift.stops.at(-1).label, new RegExp(label))
  }
})

test('예정 경로만 보여 줄 때는 지게차가 제자리에서 기다리고 마친 횟수가 늘지 않는다', () => {
  const { motion, forklift } = follow('CHILLED')
  const { x, z } = forklift
  run(motion, 5)
  assert.deepEqual([forklift.x, forklift.z, forklift.done], [x, z, 0])
})

test('대기 중인 작업이 없어지면 예정 경로를 지운다', () => {
  const { motion, forklift } = follow('CHILLED')
  motion.setJobs({ putaway: { waiting: null, moves: [] } })
  run(motion, 5)
  assert.equal(forklift.plan, null)
  assert.equal(forklift.stops, null)
})
