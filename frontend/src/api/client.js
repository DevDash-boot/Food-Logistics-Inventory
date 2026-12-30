// API 호출 코드는 모두 여기를 거친다. 화면에서 fetch를 직접 쓰지 않는다.
// - 로그인한 토큰을 요청 헤더에 자동으로 붙인다.
// - 성공 응답 { data, message, timestamp }에서 data를 꺼내 준다.
// - 실패 응답 { code, message, timestamp, errors }는 ApiError로 던진다. 분기는 message가 아니라 code로 한다.
// - 401이면 refresh 토큰으로 한 번 재발급하고 같은 요청을 다시 보낸다.
// - 재발급이 안 되면 로그인 정보를 지우고 로그인 화면으로 보낸다(setUnauthorizedHandler로 등록).
// - 사용자가 화면을 조작하면 renewSession이 만료 전에 미리 재발급한다.

import {
  getRefreshToken,
  getToken,
  isSessionExpired,
  setRefreshToken,
  setToken,
  tokenAge,
} from './session.js'

// 개발 중에는 API 서버(8080)가 화면(5173)과 출처가 달라 주소가 필요하다.
// 값을 따로 주지 않으면 개발은 localhost:8080, 배포는 같은 출처를 쓴다.
const BASE_URL =
  import.meta.env.VITE_API_BASE_URL ?? (import.meta.env.DEV ? 'http://localhost:8080' : '')

export class ApiError extends Error {
  constructor(status, code, message, errors = []) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.code = code
    this.errors = errors
  }
}

// 화면에 보여 줄 실패 문구. 입력값 오류는 첫 필드의 사유를 쓴다.
export const errorMessage = (error) => error.errors?.[0]?.reason ?? error.message

let unauthorizedHandler = null

// 401을 받으면 부를 함수를 등록한다. 로그인 상태를 가진 AuthProvider가 등록한다.
export function setUnauthorizedHandler(handler) {
  unauthorizedHandler = handler
}

function buildUrl(path, query) {
  const params = new URLSearchParams()
  Object.entries(query ?? {}).forEach(([key, value]) => {
    if (value !== undefined && value !== null && value !== '') {
      params.append(key, value)
    }
  })
  const queryString = params.toString()
  return `${BASE_URL}${path}${queryString ? `?${queryString}` : ''}`
}

function parseJson(text) {
  try {
    return text ? JSON.parse(text) : null
  } catch {
    return null
  }
}

// 진행 중인 재발급. 동시에 401을 받은 요청들이 함께 기다린다.
let refreshing = null

async function reissue(refreshToken) {
  const { headers } = await request('/api/auth/refresh', {
    method: 'POST',
    body: { refreshToken },
    auth: false,
  })
  const accessToken = headers.get('Authorization')
  const nextRefreshToken = headers.get('Refresh-Token')
  if (!accessToken || !nextRefreshToken) {
    return false
  }
  // 재발급 중에 로그아웃했거나 다른 창이 토큰을 바꿨으면 버리고, 저장된 토큰이 있으면 그것을 쓴다
  if (getRefreshToken() !== refreshToken) {
    return getRefreshToken() !== null
  }
  setToken(accessToken)
  setRefreshToken(nextRefreshToken)
  return true
}

// 새 토큰을 받았으면 true, 다시 로그인해야 하면 false
function refreshSession() {
  const refreshToken = getRefreshToken()
  if (!refreshToken) {
    return Promise.resolve(false)
  }
  refreshing ??= reissue(refreshToken)
    .catch(async (error) => {
      // 서버에 닿지 않거나 서버 오류면 로그인 정보를 남긴다
      if (error.status === 0 || error.status >= 500) {
        throw error
      }
      // 다른 창이 같은 토큰으로 먼저 재발급했으면 그 결과가 저장되기를 잠깐 기다린다
      await new Promise((resolve) => setTimeout(resolve, 1000))
      const stored = getRefreshToken()
      return stored !== null && stored !== refreshToken
    })
    .finally(() => {
      refreshing = null
    })
  return refreshing
}

// 조작할 때마다 재발급하지 않도록 두는 최소 간격
const RENEW_INTERVAL = 60_000

// 사용자가 화면을 조작했을 때 부른다. 만료 전이면 30분을 다시 세고, 지났으면 로그아웃한다.
// 화면이 스스로 하는 조회는 이 함수를 부르지 않으므로 로그인 시간을 늘리지 않는다.
export async function renewSession() {
  if (!getToken()) {
    return
  }
  if (isSessionExpired()) {
    unauthorizedHandler?.()
    return
  }
  if (tokenAge() < RENEW_INTERVAL) {
    return
  }
  try {
    if (!(await refreshSession())) {
      unauthorizedHandler?.()
    }
  } catch {
    // 서버에 닿지 않으면 다음 조작 때 다시 시도한다
  }
}

// 응답의 data와 headers를 돌려준다. 로그인처럼 응답 헤더가 필요할 때 쓴다.
// auth: false이면 토큰을 붙이지 않고, 401이어도 로그인 화면으로 보내지 않는다(로그인 요청용).
export async function request(path, options = {}) {
  const { method = 'GET', query, body, auth = true, retried = false } = options
  const headers = { ...options.headers }
  if (body !== undefined) {
    headers['Content-Type'] = 'application/json'
  }
  const token = getToken()
  if (auth && token) {
    // 서버가 준 값에 'Bearer '가 이미 붙어 있으므로 그대로 넣는다.
    headers.Authorization = token
  }

  let response
  try {
    response = await fetch(buildUrl(path, query), {
      method,
      headers,
      body: body !== undefined ? JSON.stringify(body) : undefined,
    })
  } catch {
    throw new ApiError(0, 'NETWORK_ERROR', '서버에 연결할 수 없습니다. 잠시 후 다시 시도해 주세요.')
  }

  const json = parseJson(await response.text())

  if (!response.ok) {
    const error = new ApiError(
      response.status,
      json?.code ?? 'UNKNOWN_ERROR',
      json?.message ?? '요청을 처리하지 못했습니다.',
      json?.errors ?? [],
    )
    if (response.status === 401 && auth) {
      // 그사이 다른 요청이 토큰을 바꿨으면 재발급 없이 다시 보낸다
      if (!retried && getToken() && (getToken() !== token || (await refreshSession()))) {
        return request(path, { ...options, retried: true })
      }
      unauthorizedHandler?.(error)
    }
    throw error
  }

  return { data: json?.data ?? null, headers: response.headers }
}

async function dataOf(path, options) {
  const { data } = await request(path, options)
  return data
}

// 화면에서는 보통 아래 함수만 쓴다. 예: const page = await get('/api/notices', { keyword, page: 0 })
export const get = (path, query) => dataOf(path, { query })
export const post = (path, body) => dataOf(path, { method: 'POST', body })
export const patch = (path, body) => dataOf(path, { method: 'PATCH', body })
export const put = (path, body) => dataOf(path, { method: 'PUT', body })
export const del = (path) => dataOf(path, { method: 'DELETE' })
