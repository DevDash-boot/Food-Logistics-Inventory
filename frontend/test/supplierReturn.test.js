import test from 'node:test'
import assert from 'node:assert/strict'
import { returnRequest } from '../src/pages/inbound/supplierReturn.js'

const hold = { orderId: 2, qualityHoldId: 3, quantity: 30, remainingQuantity: 20, reason: '온도불량' }

test('부분·전량 반송은 처리 전 격리 잔량과 별도 반송 사유를 전송한다', () => {
  for (const returnQuantity of [1, 10, 20]) {
    assert.deepEqual(returnRequest(hold, String(returnQuantity), ' 회수 '), {
      qualityHoldId: 3, remainingQuantity: 20, returnQuantity, reason: '회수',
    })
  }
})

test('최초 격리 수량 이내라도 현재 잔량을 초과하면 거부한다', () => {
  for (const input of ['', '0', '-1', '1.5', '21', '30', 'x']) {
    assert.throws(() => returnRequest(hold, input, '회수'), /반송 수량/)
  }
})

test('공백 또는 1,000자를 넘는 사유를 거부한다', () => {
  const reason = '가'.repeat(1000)
  assert.equal(returnRequest(hold, 1, reason).reason, reason)
  assert.throws(() => returnRequest(hold, 1, '  '), /반송 사유/)
  assert.throws(() => returnRequest(hold, 1, reason + '나'), /반송 사유/)
})
