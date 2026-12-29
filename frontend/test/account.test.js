import test from 'node:test'
import assert from 'node:assert/strict'
import { accountRequest, selectedRoles } from '../src/pages/account/accountForm.js'

function formFor(length = 8) {
  const form = new FormData()
  form.set('name', ' 관리자 ')
  form.set('organizationName', ' 물류센터 ')
  form.set('loginId', ' admin ')
  form.set('password', 'A'.repeat(length))
  form.set('confirmation', 'A'.repeat(length))
  return form
}

test('조직 가입은 이름과 아이디의 앞뒤 공백을 제거하고 확인값과 역할을 제외한다', () => {
  const form = formFor()
  form.set('roleCodes', 'ORG_ADMIN')
  assert.deepEqual(accountRequest(form, true), {
    organizationName: '물류센터', name: '관리자', loginId: 'admin', password: form.get('password'),
  })
})

test('직원 생성과 역할 변경에는 하나 이상의 역할이 필요하다', () => {
  const form = formFor()
  assert.throws(() => selectedRoles(form), /역할/)
  assert.throws(() => accountRequest(form, false), /역할/)
  form.append('roleCodes', 'INBOUND_STAFF')
  form.append('roleCodes', 'QUALITY_STAFF')
  const request = accountRequest(form, false)
  assert.deepEqual(request.roleCodes, ['INBOUND_STAFF', 'QUALITY_STAFF'])
  assert.equal('organizationName' in request, false)
  assert.equal('confirmation' in request, false)
})

test('비밀번호 허용 길이와 공백·확인값 불일치를 검증한다', () => {
  for (const length of [8, 72]) assert.doesNotThrow(() => accountRequest(formFor(length), true))
  for (const length of [7, 73]) assert.throws(() => accountRequest(formFor(length), true), /8~72/)
  const form = formFor()
  form.set('confirmation', 'different')
  assert.throws(() => accountRequest(form, true), /일치/)
  form.set('password', 'abcd 1234')
  assert.throws(() => accountRequest(form, true), /공백/)
})

test('공백만 있는 필수 입력을 거부한다', () => {
  for (const field of ['organizationName', 'name', 'loginId']) {
    const form = formFor()
    form.set(field, '   ')
    assert.throws(() => accountRequest(form, true), /입력/)
  }
})
