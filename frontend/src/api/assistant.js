// [기능] AI 도우미 API 호출 함수

import { post } from './client.js'

// 응답의 data(conversationId, type, changes, answer, sources, warning)를 돌려준다
export function sendAssistantMessage({ message, conversationId, screenId, fields }) {
  return post('/api/assistant/messages', { message, conversationId, screenId, fields })
}
