import assert from 'node:assert/strict'
import { test } from 'node:test'
import { summaryText } from '../src/pages/account/auditLabels.js'

test('감사 로그의 상태값을 한글로 바꾼다', () => {
  assert.equal(summaryText('출고 검수 PASSED, 출고 요청 상태: INSPECTING'), '출고 검수 합격, 출고 요청 상태: 검수 중')
  assert.equal(summaryText('직원 생성, 역할 INBOUND_STAFF').includes('INBOUND_STAFF'), false)
})

test('LOT 표기와 메모는 바꾸지 않는다', () => {
  assert.equal(summaryText('만료 LOT 폐기, 메모: OTHER 확인'), '만료 LOT 폐기, 메모: OTHER 확인')
})
