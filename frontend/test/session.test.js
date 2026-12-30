import assert from 'node:assert/strict'
import { registerHooks } from 'node:module'
import { beforeEach, test } from 'node:test'
import { getRefreshToken, getToken, isSessionExpired, setRefreshToken, setToken } from '../src/api/session.js'

// import.meta.env는 Vite만 채워 주므로 테스트에서는 빈 값으로 바꿔 불러온다
registerHooks({
  load(url, context, nextLoad) {
    const result = nextLoad(url, context)
    if (!url.endsWith('/src/api/client.js')) {
      return result
    }
    return { ...result, source: String(result.source).replaceAll('import.meta.env', '({})') }
  },
})

const { ApiError, renewSession, request, setUnauthorizedHandler } = await import('../src/api/client.js')

const values = new Map()
globalThis.localStorage = {
  getItem: (key) => values.get(key) ?? null,
  setItem: (key, value) => values.set(key, String(value)),
  removeItem: (key) => values.delete(key),
}

const MINUTE = 60_000
const jwt = (name) => `Bearer ${name}.${btoa(JSON.stringify({ iat: 1000, exp: 1000 + 30 * 60 }))}.sign`
const reply = (status, headers = {}) =>
  new Response(JSON.stringify(status === 200 ? { data: null } : { code: 'REFRESH_TOKEN_INVALID' }), { status, headers })

let calls
let loggedOut
let now = 1_000_000

beforeEach((t) => {
  values.clear()
  calls = []
  loggedOut = 0
  t.mock.method(Date, 'now', () => now)
  t.mock.method(globalThis, 'fetch', async (url) => {
    calls.push(url)
    return reply(200, { Authorization: jwt('next'), 'Refresh-Token': 'refresh-2' })
  })
  setUnauthorizedHandler(() => (loggedOut += 1))
  setToken(jwt('first'))
  setRefreshToken('refresh-1')
})

test('발급 1분 안의 조작은 재발급하지 않는다', async () => {
  now += MINUTE - 1
  await renewSession()
  assert.equal(calls.length, 0)
})

test('30분이 덜 된 조작은 토큰을 갱신하고 30분을 다시 센다', async () => {
  now += 29 * MINUTE
  await renewSession()
  assert.equal(getToken(), jwt('next'))
  assert.equal(getRefreshToken(), 'refresh-2')
  now += 29 * MINUTE
  assert.equal(isSessionExpired(), false)
})

test('30분 동안 조작이 없으면 재발급 없이 로그아웃한다', async () => {
  now += 30 * MINUTE
  assert.equal(isSessionExpired(), true)
  await renewSession()
  assert.equal(calls.length, 0)
  assert.equal(loggedOut, 1)
})

test('다른 창이 먼저 재발급했으면 로그아웃하지 않는다', async (t) => {
  t.mock.method(globalThis, 'fetch', async () => {
    setToken(jwt('other'))
    setRefreshToken('refresh-other')
    return reply(401)
  })
  now += 2 * MINUTE
  await renewSession()
  assert.equal(loggedOut, 0)
  assert.equal(getToken(), jwt('other'))
})

test('재발급이 거절되면 로그아웃한다', async (t) => {
  t.mock.method(globalThis, 'fetch', async () => reply(401))
  now += 2 * MINUTE
  await renewSession()
  assert.equal(loggedOut, 1)
})

test('서버에 닿지 않으면 로그인 정보를 남긴다', async (t) => {
  t.mock.method(globalThis, 'fetch', async () => {
    throw new TypeError('offline')
  })
  now += 2 * MINUTE
  await renewSession()
  assert.equal(loggedOut, 0)
  assert.equal(getRefreshToken(), 'refresh-1')
  await assert.rejects(request('/api/users/me'), ApiError)
})
