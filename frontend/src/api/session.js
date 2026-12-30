// 로그인 정보(access·refresh 토큰, 사용자)를 브라우저 localStorage에 보관한다.
// 모든 탭과 창이 함께 쓰고, 30분 동안 조작이 없으면 만료된다. 저장·삭제는 이 파일을 통해서만 한다.

const TOKEN_KEY = 'wms.accessToken'
const REFRESH_KEY = 'wms.refreshToken'
const USER_KEY = 'wms.user'
const ISSUED_KEY = 'wms.issuedAt'

export function getToken() {
  return localStorage.getItem(TOKEN_KEY)
}

export function setToken(token) {
  localStorage.setItem(TOKEN_KEY, token)
  localStorage.setItem(ISSUED_KEY, String(Date.now()))
}

// 발급 후 지난 시간. 서버와 시계가 달라도 되도록 브라우저가 받은 시각을 기준으로 한다
export function tokenAge() {
  return Date.now() - Number(localStorage.getItem(ISSUED_KEY))
}

export function isSessionExpired() {
  try {
    const payload = getToken().split('.')[1].replace(/-/g, '+').replace(/_/g, '/')
    const { iat, exp } = JSON.parse(atob(payload))
    return tokenAge() >= (exp - iat) * 1000
  } catch {
    return false
  }
}

export function getRefreshToken() {
  return localStorage.getItem(REFRESH_KEY)
}

export function setRefreshToken(token) {
  localStorage.setItem(REFRESH_KEY, token)
}

export function getStoredUser() {
  if (!getToken()) {
    return null
  }
  try {
    return JSON.parse(localStorage.getItem(USER_KEY))
  } catch {
    return null
  }
}

export function setStoredUser(user) {
  localStorage.setItem(USER_KEY, JSON.stringify(user))
}

export function clearSession() {
  localStorage.removeItem(TOKEN_KEY)
  localStorage.removeItem(REFRESH_KEY)
  localStorage.removeItem(USER_KEY)
  localStorage.removeItem(ISSUED_KEY)
}
