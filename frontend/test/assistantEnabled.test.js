import assert from 'node:assert/strict'
import { test } from 'node:test'
import { assistantEnabled } from '../src/components/assistant/assistantEnabled.js'

test('개발 서버에서는 AI 도우미를 보여 준다', () => {
  assert.equal(assistantEnabled({ DEV: true }), true)
})

test('배포 빌드에서는 따로 켜지 않으면 AI 도우미를 숨긴다', () => {
  assert.equal(assistantEnabled({ DEV: false }), false)
  assert.equal(assistantEnabled({ DEV: false, VITE_ASSISTANT_ENABLED: 'false' }), false)
})

test('배포 빌드에서도 VITE_ASSISTANT_ENABLED를 true로 주면 보여 준다', () => {
  assert.equal(assistantEnabled({ DEV: false, VITE_ASSISTANT_ENABLED: 'true' }), true)
})
