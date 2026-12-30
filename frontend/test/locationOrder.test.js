import assert from 'node:assert/strict'
import { test } from 'node:test'
import { byTypeAndCode } from '../src/pages/inventory/locationOrder.js'

test('보관 위치는 상온, 냉장, 냉동으로 묶고 코드 번호순으로 놓는다', () => {
  const rows = [
    ['R-09-02', 'CHILLED'], ['F-08-01', 'FROZEN'], ['A-08-01', 'AMBIENT'], ['R-08-01', 'CHILLED'], ['A-01-01', 'AMBIENT'], ['F-02-02', 'FROZEN'],
  ].map(([code, storageType]) => ({ code, storageType }))
  assert.deepEqual([...rows].sort(byTypeAndCode).map((row) => row.code), ['A-01-01', 'A-08-01', 'R-08-01', 'R-09-02', 'F-02-02', 'F-08-01'])
})
