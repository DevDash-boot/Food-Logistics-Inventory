// [C 담당] 출고 API 호출 함수(출고 요청, 할당, 피킹·검수, 확정)를 모아 둔다.
import { del, get, patch, post } from './client.js'

const ORDERS = '/api/outbound-orders'

// 출고 요청
export const fetchOrders = (query) => get(ORDERS, query)
export const fetchSummary = () => get(`${ORDERS}/summary`)
export const fetchOrder = (id) => get(`${ORDERS}/${id}`)
export const fetchStockCheck = (id) => get(`${ORDERS}/${id}/stock-check`)
export const createOrder = (body) => post(ORDERS, body)
export const cancelOrder = (id, reason, memo) => post(`${ORDERS}/${id}/cancel`, { reason, memo })

// FEFO 할당
export const fetchAllocations = (id) => get(`${ORDERS}/${id}/allocations`)
export const allocateOrder = (id) => post(`${ORDERS}/${id}/allocate`)
export const releaseOrder = (id) => post(`${ORDERS}/${id}/release`)

// 피킹 작업 목록. 응답 lines[]에 위치 코드, LOT 번호, 할당 수량, 피킹 수량이 있다. sort는 id만 허용된다.
export const fetchPickingTasks = (query) => get('/api/picking-tasks', { sort: 'id', ...query })

// 피킹 통계와 이상 감지 (날짜는 YYYY-MM-DD)
export const fetchProductivity = (from, to) => get('/api/picking-tasks/productivity', { from, to })
export const fetchDailyProductivity = (from, to, assigneeId) =>
  get('/api/picking-tasks/productivity/daily', { from, to, assigneeId })
export const fetchStalledTasks = (minutes = 60) => get('/api/picking-tasks/stalled', { minutes })
export const fetchSlowTasks = (from, to, factor = 2.0) =>
  get('/api/picking-tasks/slow', { from, to, factor })
export const fetchShortReasons = (from, to) => get('/api/picking-tasks/short-reasons', { from, to })

// 피킹 담당자 변경 (조직 관리자만)
export const reassignPicking = (taskId, assigneeId) =>
  patch(`/api/picking-tasks/${taskId}/assignee`, { assigneeId })

// 담당자 후보 (조직 관리자만)
export const fetchAssignees = () => get('/api/picking-tasks/assignees')

// 피킹 (출고 요청 1건당 작업 1건, 할당 전에는 null)
export const fetchPickingTask = async (orderId) => {
  const page = await get('/api/picking-tasks', { outboundOrderId: orderId })
  return page.content[0] ?? null
}
export const startPicking = (taskId) => post(`/api/picking-tasks/${taskId}/start`)
export const completePicking = (taskId, lines) =>
  post(`/api/picking-tasks/${taskId}/complete`, { lines })
export const resumePicking = (taskId) => post(`/api/picking-tasks/${taskId}/resume`)

// 묶음 피킹
export const createPickingWave = (taskIds) => post('/api/picking-waves', { taskIds })
export const fetchPickingWave = (waveId) => get(`/api/picking-waves/${waveId}`)
export const startPickingWave = (waveId) => post(`/api/picking-waves/${waveId}/start`)
export const completePickingWave = (waveId, lines) =>
  post(`/api/picking-waves/${waveId}/complete`, { lines })
export const removeWaveTask = (waveId, taskId) => del(`/api/picking-waves/${waveId}/tasks/${taskId}`)

// 출고 검수·확정
export const inspectOrder = (id, result, reason, hold) =>
  post(`${ORDERS}/${id}/inspection`, { result, reason, hold })
export const confirmOrder = (id) => post(`${ORDERS}/${id}/confirm`)

// 등록 화면의 선택 목록. 한 번에 다 주지 않으므로 끝 페이지까지 이어 받는다.
const fetchAllPages = async (path, query) => {
  const first = await get(path, { ...query, page: 0 })
  const rest = await Promise.all(
    Array.from({ length: Math.max(0, first.totalPages - 1) }, (_, i) => get(path, { ...query, page: i + 1 })),
  )
  return [first, ...rest].flatMap((page) => page.content)
}

export const fetchCustomers = () => fetchAllPages('/api/customers', { active: true, size: 100, sort: 'name' })
export const createCustomer = (body) => post('/api/customers', body)

export const fetchProducts = () => fetchAllPages('/api/products')
