// [C 담당] 게시판 API 호출 함수(/api/notices, /api/handovers와 댓글)를 모아 둔다.
import { del, get, patch, post } from './client.js'

const NOTICES = '/api/notices'
const HANDOVERS = '/api/handovers'

// 공지사항
export const fetchNotices = (query) => get(NOTICES, query)
export const fetchPinnedNotices = () => get(`${NOTICES}/pinned`)
export const fetchNotice = (id) => get(`${NOTICES}/${id}`)
export const createNotice = (body) => post(NOTICES, body)
export const updateNotice = (id, body) => patch(`${NOTICES}/${id}`, body)
export const deleteNotice = (id) => del(`${NOTICES}/${id}`)

// 인수인계
export const fetchHandovers = (query) => get(HANDOVERS, query)
export const fetchHandover = (id) => get(`${HANDOVERS}/${id}`)
export const createHandover = (body) => post(HANDOVERS, body)
export const updateHandover = (id, body) => patch(`${HANDOVERS}/${id}`, body)
export const changeHandoverStatus = (id, status) => patch(`${HANDOVERS}/${id}/status`, { status })
export const deleteHandover = (id) => del(`${HANDOVERS}/${id}`)

// 인수인계 댓글
export const createComment = (id, content) => post(`${HANDOVERS}/${id}/comments`, { content })
export const deleteComment = (id, commentId) => del(`${HANDOVERS}/${id}/comments/${commentId}`)
