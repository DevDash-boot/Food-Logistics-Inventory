import test from 'node:test'
import assert from 'node:assert/strict'
import { inspectionBody, orderChanges, rejection } from '../src/pages/inbound/receiving.js'

const now = '2026-12-28T12:00'
const lot = {
  manufactureDate: '2026-12-01T09:00', expirationDate: '2026-12-28T09:00',
  temperature: '10', receivedQuantity: '7', failQuantity: '0', reason: '',
}
function inspect(...lots) {
  const lines = [{ inboundLineId: 4, productId: 1, productName: '우유', lots }]
  return inspectionBody(lines, { 1: 'CHILLED' }, now).inspectionLines[0].lots
}

test('일부 미도착은 사유와 빈 LOT만 전송하고, 선택을 해제하면 기존 LOT만 보낸다', () => {
  const milk = { inboundLineId: 4, productId: 1, productName: '우유', lots: [lot] }
  const yogurt = { inboundLineId: 5, productId: 2, productName: '요거트', lots: [lot],
    missing: true, missingReason: '  배송 누락  ' }
  const types = { 1: 'CHILLED', 2: 'CHILLED' }
  const mixed = inspectionBody([milk, yogurt], types, now).inspectionLines
  assert.deepEqual(mixed[0].lots, inspect(lot))
  assert.deepEqual(mixed[1], { inboundLineId: 5, lots: [], missingReason: '배송 누락' })
  const restored = inspectionBody([{ ...yogurt, missing: false }], types, now).inspectionLines
  assert.deepEqual(restored[0], { inboundLineId: 5, lots: inspect(lot) })
})

test('전 품목 미도착과 미도착 사유 누락·공백·길이 초과를 차단한다', () => {
  const arrived = { inboundLineId: 4, productId: 1, productName: '우유', lots: [lot] }
  const missing = { inboundLineId: 5, productId: 2, productName: '요거트', missing: true, lots: [] }
  const types = { 1: 'CHILLED' }
  assert.throws(() => inspectionBody([{ ...missing, missingReason: '누락' }], types, now), /도착한 품목이 없습니다/)
  for (const missingReason of [undefined, '', '   ', '가'.repeat(1001)]) {
    assert.throws(() => inspectionBody([arrived, { ...missing, missingReason }], types, now), /요거트.*미도착 사유/)
  }
  const limit = { ...missing, missingReason: '가'.repeat(1000) }
  assert.equal(inspectionBody([arrived, limit], types, now).inspectionLines[1].missingReason.length, 1000)
})

test('냉장과 냉동 경계 및 소비기한 당일은 합격 가능', () => {
  assert.equal(rejection(lot, 'CHILLED', now), '')
  assert.equal(rejection({ ...lot, temperature: '0' }, 'CHILLED', now), '')
  assert.equal(rejection({ ...lot, temperature: '-18' }, 'FROZEN', now), '')
  assert.equal(rejection({ ...lot, temperature: '-17.99' }, 'FROZEN', now), '온도불량')
})

test('예정 수량과 무관하게 복수 LOT 실입고 수량을 합격과 불합격으로 분리', () => {
  const lots = inspect(lot, { ...lot, manufactureDate: '2026-12-02T10:00', failQuantity: '2', reason: ' 파손 ' })
  assert.deepEqual(lots.map((item) => [item.passQuantity, item.failQuantity, item.reason]), [[7, 0, null], [5, 2, '파손']])
  assert.equal(lots[0].temperature, 10)
  assert.equal(lots[0].manufactureDate, '2026-12-01T09:00:00')
})

test('온도 이탈 및 만료는 전량 불합격만 가능하고 서버가 사유를 기록', () => {
  for (const item of [{ ...lot, temperature: '10.01' }, { ...lot, expirationDate: '2026-12-27T23:59' }]) {
    assert.throws(() => inspect(item), /전량 불합격/)
    assert.equal(inspect({ ...item, failQuantity: '7' })[0].reason, null)
  }
})

test('중복 LOT, 날짜 역전, 과다 불합격, 사유 누락 거부', () => {
  assert.throws(() => inspect(lot, { ...lot, manufactureDate: '2026-12-01T11:00' }), /합쳐/)
  assert.throws(() => inspect({ ...lot, expirationDate: '2026-11-30T00:00' }), /제조일시/)
  assert.throws(() => inspect({ ...lot, failQuantity: '8' }), /수량/)
  assert.throws(() => inspect({ ...lot, failQuantity: '1' }), /사유/)
})

test('수정 시 변경 항목만 전송하고 교체한 행은 삭제와 추가로 구분', () => {
  const order = { supplierId: 1, expectedDate: '2026-12-29', lineDetailRes: [
    { inboundLineId: 2, expectedQuantity: 5 }, { inboundLineId: 3, expectedQuantity: 1 },
  ] }
  const lines = [{ inboundLineId: 2, expectedQuantity: 4 }, { productId: 7, expectedQuantity: 8 }]
  assert.deepEqual(orderChanges(order, 1, order.expectedDate, lines), {
    updateLines: [lines[0]], deleteLineIds: [3], addLines: [lines[1]],
  })
})
