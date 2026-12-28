// 로그인 정보(access·refresh 토큰, 사용자)를 브라우저 sessionStorage에 보관한다.
// 새로 고침해도 유지되고 탭을 닫으면 사라진다. 저장·삭제는 이 파일을 통해서만 한다.

const TOKEN_KEY = 'wms.accessToken'
const REFRESH_KEY = 'wms.refreshToken'
const USER_KEY = 'wms.user'

export function getToken() {
  return sessionStorage.getItem(TOKEN_KEY)
}

export function setToken(token) {
  sessionStorage.setItem(TOKEN_KEY, token)
}

export function getRefreshToken() {
  return sessionStorage.getItem(REFRESH_KEY)
}

export function setRefreshToken(token) {
  sessionStorage.setItem(REFRESH_KEY, token)
}

export function getStoredUser() {
  if (!getToken()) {
    return null
  }
  try {
    return JSON.parse(sessionStorage.getItem(USER_KEY))
  } catch {
    return null
  }
}

export function setStoredUser(user) {
  sessionStorage.setItem(USER_KEY, JSON.stringify(user))
}

export function clearSession() {
  sessionStorage.removeItem(TOKEN_KEY)
  sessionStorage.removeItem(REFRESH_KEY)
  sessionStorage.removeItem(USER_KEY)
}
