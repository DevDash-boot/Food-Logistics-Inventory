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

test('미도착 품목은 LOT 없이 보내고 모두 미도착이면 거부', () => {
  const lines = [
    { inboundLineId: 4, productId: 1, productName: '우유', lots: [lot] },
    { inboundLineId: 5, productId: 1, productName: '치즈', lots: [{}], missing: true },
  ]
  const body = inspectionBody(lines, { 1: 'CHILLED' }, now).inspectionLines
  assert.deepEqual(body.map((item) => item.lots.length), [1, 0])
  assert.throws(() => inspectionBody([lines[1]], { 1: 'CHILLED' }, now), /도착한 품목이 없습니다/)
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
