import test from 'node:test'
import assert from 'node:assert/strict'
import { completionRequest } from '../src/pages/inbound/putaway.js'
import { hasRole, PUTAWAY_WORKERS } from '../src/auth/roles.js'

const task = { status: 'IN_PROGRESS', remainingQuantity: 30, storageType: 'CHILLED' }
const location = { id: 7, status: 'ACTIVE', storageType: 'CHILLED', remainingCapacity: 20 }

test('부분 적치 후 다른 위치에 잔량을 적치할 때 매번 처리 전 잔량을 보낸다', () => {
  assert.deepEqual(completionRequest(task, location, '20'), {
    storageLocationId: 7, quantity: 20, remainingQuantity: 30,
  })
  assert.deepEqual(completionRequest({ ...task, remainingQuantity: 10 }, { ...location, id: 8 }, '10'), {
    storageLocationId: 8, quantity: 10, remainingQuantity: 10,
  })
})

test('위치 용량 또는 적치 잔량 초과, 빈 값, 음수와 소수를 거부한다', () => {
  for (const value of ['21', '', '0', '-1', '1.5']) {
    assert.throws(() => completionRequest(task, location, value), /수량/)
  }
  assert.throws(() => completionRequest({ ...task, remainingQuantity: 5 }, location, 6), /수량/)
})

test('대기·보류·완료된 작업과 보관 유형 불일치·비활성 위치를 차단한다', () => {
  for (const status of ['PENDING', 'ON_HOLD', 'COMPLETED', 'CANCELLED']) {
    assert.throws(() => completionRequest({ ...task, status }, location, 1), /진행 중/)
  }
  for (const target of [null, { ...location, storageType: 'FROZEN' }, { ...location, status: 'INACTIVE' }]) {
    assert.throws(() => completionRequest(task, target, 1), /위치/)
  }
})

test('관리자·입고·재고 담당자에게 적치 처리 권한을 부여한다', () => {
  for (const role of ['ORG_ADMIN', 'INBOUND_STAFF', 'INVENTORY_STAFF']) {
    assert.equal(hasRole({ roleCodes: [role] }, PUTAWAY_WORKERS), true)
  }
  assert.equal(hasRole({ roleCodes: ['QUALITY_STAFF', 'OUTBOUND_STAFF'] }, PUTAWAY_WORKERS), false)
})
