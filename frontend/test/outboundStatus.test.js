import test from 'node:test'
import assert from 'node:assert/strict'
import { autoReleasedAt, stockPlace } from '../src/pages/outbound/status.js'

const log = (action, createdAt) => ({ action, createdAt })
const released = log('OUTBOUND_ALLOCATION_AUTO_RELEASED', '2026-12-29T10:00:00')

test('마지막 할당 이력이 자동 해제일 때만 해제 시각을 알려 준다', () => {
  assert.equal(autoReleasedAt([log('OUTBOUND_ALLOCATED', '1'), released, log('OUTBOUND_PRIORITY_CHANGED', '3')]), released.createdAt)
  assert.equal(autoReleasedAt([released, log('OUTBOUND_ALLOCATED', '2')]), null)
  assert.equal(autoReleasedAt([log('OUTBOUND_ALLOCATED', '1'), log('OUTBOUND_ALLOCATION_RELEASED', '2')]), null)
  assert.equal(autoReleasedAt([]), null)
  assert.equal(autoReleasedAt(null), null)
})

test('위치는 창고 이름과 함께 보여 준다', () => {
  assert.equal(stockPlace({ warehouseName: '제1창고', locationCode: 'A-01' }), '제1창고 A-01')
  assert.equal(stockPlace({ warehouseName: null, locationCode: null }), null)
})
