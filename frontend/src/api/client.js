// API 호출 코드는 모두 여기를 거친다. 화면에서 fetch를 직접 쓰지 않는다.
// - 로그인한 토큰을 요청 헤더에 자동으로 붙인다.
// - 성공 응답 { data, message, timestamp }에서 data를 꺼내 준다.
// - 실패 응답 { code, message, timestamp, errors }는 ApiError로 던진다. 분기는 message가 아니라 code로 한다.
// - 401이면 로그인 정보를 지우고 로그인 화면으로 보낸다(setUnauthorizedHandler로 등록).

import { getToken } from './session.js'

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

// 응답의 data와 headers를 돌려준다. 로그인처럼 응답 헤더가 필요할 때 쓴다.
// auth: false이면 토큰을 붙이지 않고, 401이어도 로그인 화면으로 보내지 않는다(로그인 요청용).
export async function request(path, { method = 'GET', query, body, auth = true } = {}) {
  const headers = {}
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
    if (response.status === 401 && auth && unauthorizedHandler) {
      unauthorizedHandler(error)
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
export const del = (path) => dataOf(path, { method: 'DELETE' })
