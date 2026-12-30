import test from 'node:test'
import assert from 'node:assert/strict'
import { isBlocked, sideStep } from '../src/pages/hub/hubYield.js'

const make = (x, z, dirX, dirZ, extra = {}) => ({ kind: 'forklift', moving: true, x, z, dirX, dirZ, ...extra })

test('같은 방향이면 뒤 장비가 기다린다', () => {
  const back = make(0, 0, 1, 0)
  const front = make(2, 0, 1, 0)
  assert.equal(isBlocked(back, [back, front]), true)
  assert.equal(isBlocked(front, [back, front]), false)
})

test('마주 오면 멈추지 않고 서로 반대쪽으로 비킨다', () => {
  const east = make(0, 0, 1, 0)
  const west = make(2, 0, -1, 0)
  assert.equal(isBlocked(east, [east, west]), false)
  assert.ok(sideStep(east, [east, west], 1).z > 0)
  assert.ok(sideStep(west, [east, west], 1).z < 0)
})

test('멀어지면 원래 동선으로 돌아온다', () => {
  const one = make(0, 0, 1, 0, { side: 1.6 })
  assert.equal(Math.abs(sideStep(one, [one], 1).z), 0)
})
