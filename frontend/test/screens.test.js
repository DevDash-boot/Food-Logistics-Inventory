import test from 'node:test'
import assert from 'node:assert/strict'
import { findOrderEdit, isChangeRequest } from '../src/components/assistant/screens.js'

test('번호를 말한 수량 변경 지시만 출고 요청 변경 화면으로 보낸다', () => {
  for (const text of ['3번 출고 수량 10개로 바꿔줘', '3번 출고 요청의 수량을 10으로 변경해 줘', '3번 출고 수량 10개로 수정해줄래?']) {
    assert.equal(findOrderEdit(text)?.orderId, '3', text)
    assert.equal(isChangeRequest(text), true, text)
  }
})

test('변경 이력이나 결과를 묻는 말에는 이동하지 않는다', () => {
  for (const text of ['3번 출고 수량 변경 이력 보여줘', '3번 출고 수량 누가 변경했어?', '3번 출고 수량 수정 내역', '3번 출고 수량 변경됐는지 알려줘']) {
    assert.equal(findOrderEdit(text), null, text)
    assert.equal(isChangeRequest(text), false, text)
  }
})
