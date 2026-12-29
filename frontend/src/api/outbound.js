// [C 담당] 출고 API 호출 함수(출고 요청, 할당, 피킹·검수, 확정)를 모아 둔다.
import { del, get, patch, post, put } from './client.js'

const ORDERS = '/api/outbound-orders'

// 출고 요청
export const fetchOrders = (query) => get(ORDERS, query)
export const fetchSummary = () => get(`${ORDERS}/summary`)
export const fetchOrder = (id) => get(`${ORDERS}/${id}`)
export const fetchStockCheck = (id) => get(`${ORDERS}/${id}/stock-check`)
export const createOrder = (body) => post(ORDERS, body)
// 출고일·출고처·우선순위·상품 수량 중 보낸 값만 한 번에 바꾼다
export const updateOrder = (id, body) => patch(`${ORDERS}/${id}`, body)
export const changePriority = (id, priority) => patch(`${ORDERS}/${id}/priority`, { priority })
// 출고일을 보내지 않으면 서버가 가장 이른 출고일로 정한다
export const copyOrder = (id) => post(`${ORDERS}/${id}/copy`, {})
export const fetchHistory = (id) => get(`${ORDERS}/${id}/history`)
export const cancelOrder = (id, reason, memo) => post(`${ORDERS}/${id}/cancel`, { reason, memo })

// 출고 확정 실적. groupBy는 DATE나 CUSTOMER, 기간은 92일까지
export const fetchPerformance = (from, to, groupBy) => get(`${ORDERS}/performance`, { from, to, groupBy })

// 하루 동안 출고 확정한 주문 건수와 상품 수량
export const fetchShippedOn = async (date) => {
  const [row] = await fetchPerformance(date, date, 'DATE')
  return { orders: row?.orderCount ?? 0, quantity: row?.quantity ?? 0 }
}

// FEFO 할당
export const fetchAllocations = (id) => get(`${ORDERS}/${id}/allocations`)
export const allocateOrder = (id) => post(`${ORDERS}/${id}/allocate`)
// 재고 일부만 잡은 채 minutes분 넘게 기다리는 요청 (기본 하루)
export const fetchPartialAllocations = (minutes = 1440) => get(`${ORDERS}/partial-allocations`, { minutes })
export const releaseOrder = (id) => post(`${ORDERS}/${id}/release`)

export const previewAllocation = (id) => get(`${ORDERS}/${id}/allocation-preview`)
export const allocateBatch = (outboundOrderIds) => post(`${ORDERS}/allocate-batch`, { outboundOrderIds })

// 당일 출고 마감 시각 (변경은 조직 관리자만)
export const fetchCutoff = () => get('/api/outbound-settings')
export const changeCutoff = (cutoffTime) => put('/api/outbound-settings/cutoff', { cutoffTime })

// 검수 불합격 사유별 건수
export const fetchFailReasons = (from, to) => get('/api/shipping-inspections/fail-reasons', { from, to })

// LOT 리콜(등록·해제는 조직 관리자만)과 출고처 추적
export const fetchRecalls = () => get('/api/lot-recalls')
export const registerRecall = (lotId, reason) => post('/api/lot-recalls', { lotId, reason })
export const releaseRecall = (id) => post(`/api/lot-recalls/${id}/release`)
export const traceLot = (lotId) => get(`${ORDERS}/lot-trace`, { lotId })
// LOT 번호 일부로 찾는 추적 후보
export const searchLots = (keyword) => get(`${ORDERS}/lot-trace/lots`, { keyword })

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

// 덜 담은 뒤 아직 실사하지 않은 재고
export const fetchShortStocks = () => get('/api/picking-tasks/short-stocks')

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
export const fetchShipment = (id) => get(`${ORDERS}/${id}/shipment`)

// 등록 화면의 선택 목록. 한 번에 다 주지 않으므로 끝 페이지까지 이어 받는다.
const fetchAllPages = async (path, query) => {
  const first = await get(path, { ...query, page: 0 })
  const rest = await Promise.all(
    Array.from({ length: Math.max(0, first.totalPages - 1) }, (_, i) => get(path, { ...query, page: i + 1 })),
  )
  return [first, ...rest].flatMap((page) => page.content)
}

export const fetchCustomers = () => fetchAllPages('/api/customers', { active: true, size: 100, sort: 'name' })
export const searchCustomers = (query) => get('/api/customers', query)
export const createCustomer = (body) => post('/api/customers', body)
export const updateCustomer = (id, body) => patch(`/api/customers/${id}`, body)
export const deactivateCustomer = (id) => post(`/api/customers/${id}/deactivate`)
export const activateCustomer = (id) => post(`/api/customers/${id}/activate`)

export const fetchProducts = () => fetchAllPages('/api/products')
