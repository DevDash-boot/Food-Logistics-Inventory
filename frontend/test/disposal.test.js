import assert from 'node:assert/strict'
import { test } from 'node:test'
import { menusFor } from '../src/layouts/menus.js'
import { DISPOSAL_STATUS, actionsFor, remainingOf } from '../src/pages/inventory/disposal.js'

const admin = { admin: true, write: true }
const staff = { admin: false, write: true }
const viewer = { admin: false, write: false }
const row = (over) => ({ status: 'PENDING_APPROVAL', requestedQuantity: 10, disposedQuantity: 0, ...over })

test('승인 대기 요청은 관리자만 승인하거나 반려한다', () => {
  assert.deepEqual(actionsFor(row(), admin), ['approve', 'reject'])
  assert.deepEqual(actionsFor(row(), staff), [])
  assert.deepEqual(actionsFor(row(), viewer), [])
})

test('승인됨과 처리 중 요청은 관리자와 재고 담당이 폐기 처리한다', () => {
  for (const status of ['APPROVED', 'IN_PROGRESS']) {
    assert.deepEqual(actionsFor(row({ status }), admin), ['process'])
    assert.deepEqual(actionsFor(row({ status }), staff), ['process'])
    assert.deepEqual(actionsFor(row({ status }), viewer), [])
  }
})

test('끝난 요청에는 할 일이 없다', () => {
  for (const status of ['REJECTED', 'COMPLETED']) assert.deepEqual(actionsFor(row({ status }), admin), [])
})

test('나누어 폐기하면 남은 수량만 처리할 수 있다', () => {
  assert.equal(remainingOf(row({ requestedQuantity: 10, disposedQuantity: 4 })), 6)
})

test('서버의 모든 상태에 한글 이름이 있다', () => {
  assert.deepEqual(Object.keys(DISPOSAL_STATUS), ['PENDING_APPROVAL', 'APPROVED', 'IN_PROGRESS', 'COMPLETED', 'REJECTED'])
})

test('재고·창고 메뉴에 만료 재고 폐기가 있다', () => {
  const items = menusFor({ roleCodes: ['ORG_ADMIN'] }).find((menu) => menu.to === '/inventory').items
  assert.ok(items.some((item) => item.to === '/inventory/disposals' && item.label === '만료 재고 폐기'))
})
