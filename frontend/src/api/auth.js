import { ApiError, get, request } from './client.js'
import { clearSession, getRefreshToken, setRefreshToken, setStoredUser, setToken } from './session.js'

// 내 정보(이름, 조직, 권한). 응답: { id, loginId, name, organizationId, organizationName, roleCodes }
export function fetchMe() {
  return get('/api/users/me')
}

// 로그인. 토큰은 응답 본문이 아니라 Authorization 헤더로 온다.
export async function login(loginId, password) {
  const { headers } = await request('/api/auth/login', {
    method: 'POST',
    body: { loginId, password },
    auth: false,
  })
  const token = headers.get('Authorization')
  if (!token) {
    throw new ApiError(0, 'TOKEN_MISSING', '로그인 정보를 받지 못했습니다. 관리자에게 문의해 주세요.')
  }

  setToken(token)
  const refreshToken = headers.get('Refresh-Token')
  if (refreshToken) {
    setRefreshToken(refreshToken)
  }
  try {
    const me = await fetchMe()
    setStoredUser(me)
    return me
  } catch (error) {
    clearSession()
    throw error
  }
}

// 로그인 정보를 지우고 서버의 refresh 토큰도 폐기한다. 서버 호출이 실패해도 로그아웃은 된다.
export function logout() {
  const refreshToken = getRefreshToken()
  clearSession()
  if (refreshToken) {
    request('/api/auth/logout', { method: 'POST', body: { refreshToken }, auth: false }).catch(() => {})
  }
}
