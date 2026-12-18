// [C 담당] 출고 API 호출 함수(출고 요청, 할당, 피킹·검수, 확정)를 모아 둔다.
import { get, post } from './client.js'

const ORDERS = '/api/outbound-orders'

// 출고 요청
export const fetchOrders = (query) => get(ORDERS, query)
export const fetchSummary = () => get(`${ORDERS}/summary`)
export const fetchOrder = (id) => get(`${ORDERS}/${id}`)
export const fetchStockCheck = (id) => get(`${ORDERS}/${id}/stock-check`)
export const createOrder = (body) => post(ORDERS, body)
export const cancelOrder = (id) => post(`${ORDERS}/${id}/cancel`)

// FEFO 할당
export const fetchAllocations = (id) => get(`${ORDERS}/${id}/allocations`)
export const allocateOrder = (id) => post(`${ORDERS}/${id}/allocate`)
export const releaseOrder = (id) => post(`${ORDERS}/${id}/release`)

// 피킹 (출고 요청 1건당 작업 1건, 할당 전에는 null)
export const fetchPickingTask = async (orderId) => {
  const page = await get('/api/picking-tasks', { outboundOrderId: orderId })
  return page.content[0] ?? null
}
export const startPicking = (taskId) => post(`/api/picking-tasks/${taskId}/start`)
export const completePicking = (taskId, lines) =>
  post(`/api/picking-tasks/${taskId}/complete`, { lines })

// 출고 검수·확정
export const inspectOrder = (id, result, reason) =>
  post(`${ORDERS}/${id}/inspection`, { result, reason })
export const confirmOrder = (id) => post(`${ORDERS}/${id}/confirm`)

// 등록 화면의 선택 목록
export const fetchCustomers = () => get('/api/customers', { active: true, size: 100, sort: 'name' })
export const createCustomer = (body) => post('/api/customers', body)

// 상품 목록 API는 페이지 크기를 받지 않아 끝 페이지까지 이어 받는다.
export const fetchProducts = async () => {
  const first = await get('/api/products', { page: 0 })
  const rest = await Promise.all(
    Array.from({ length: Math.max(0, first.totalPages - 1) }, (_, i) =>
      get('/api/products', { page: i + 1 }),
    ),
  )
  return [first, ...rest].flatMap((page) => page.content)
}
