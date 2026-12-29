import { ROLE_LABELS } from '../../auth/roleLabels.js'

export function selectedRoles(form) {
  const roles = form.getAll('roleCodes')
  if (!roles.length) throw new Error('역할을 한 개 이상 선택하세요.')
  return roles
}

export function accountRequest(form, signup) {
  const loginId = form.get('loginId').trim()
  const name = form.get('name').trim()
  const password = form.get('password')
  if (!name || !loginId) throw new Error('이름과 아이디를 입력하세요.')
  if (!/^[!-~]{8,72}$/.test(password)) {
    throw new Error('비밀번호는 공백 없이 영문, 숫자, 특수문자로 8~72자를 입력하세요.')
  }
  if (password !== form.get('confirmation')) throw new Error('비밀번호가 일치하지 않습니다.')
  if (!signup) return { name, loginId, password, roleCodes: selectedRoles(form) }

  const organizationName = form.get('organizationName').trim()
  if (!organizationName) throw new Error('조직명을 입력하세요.')
  return { organizationName, name, loginId, password }
}

export const roleNames = (roles) => roles.map((code) => ROLE_LABELS[code] ?? code).join(', ')
