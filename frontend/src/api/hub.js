// 메인 화면과 대시보드가 읽기만 하는 입고·재고·반품·구독 값. 담당 화면용 함수가 생기면 그쪽으로 옮긴다.
import { get } from './client.js'
import { fetchInboundOrders as listOrders } from './inbound.js'

export const fetchInboundOrders = () => listOrders({ size: 100, sort: 'createdAt,desc' })

const countAll = async (path, query) => (await get(path, { ...query, size: 1 })).totalElements

// 상태별 건수. 요약 API가 없어 상태마다 전체 건수만 읽는다
async function countByStatus(path, statuses) {
  const counts = await Promise.all(statuses.map((status) => countAll(path, { status })))
  return Object.fromEntries(statuses.map((status, index) => [status, counts[index]]))
}

export const fetchInboundCounts = () =>
  countByStatus('/api/inbound-orders', ['REQUESTED', 'INSPECTING', 'PASSED', 'PARTIAL_PASSED', 'PUTAWAY_PENDING', 'COMPLETED'])

export const fetchReturnCounts = () =>
  countByStatus('/api/returns', ['REQUESTED', 'INSPECTING', 'RESTOCKED', 'QUARANTINED', 'DISPOSED'])

// 입고 검수에서 격리해 아직 처리하지 않은 건수
export const fetchHoldCount = () => countAll('/api/inbound-orders/quality-holds')

// 승인을 기다리는 폐기 신청 건수
export const fetchDisposalCount = () => countAll('/api/inventory/disposal-requests', { status: 'PENDING_APPROVAL' })

export const fetchPutawayTasks = (status) => get('/api/putaway-tasks', { status, size: 20, sort: 'id' })
export const fetchPutawayTask = (id) => get(`/api/putaway-tasks/${id}`)

// 조직의 재고 수량. today보다 먼저 만료된 LOT는 가용·할당·격리에 넣지 않고 따로 센다
export async function fetchStock(today) {
  const stock = { total: 0, available: 0, allocated: 0, quarantined: 0, expired: 0, expiredRows: 0 }
  const add = (page) =>
    page.content.forEach((item) => {
      stock.total += item.totalQuantity
      if (item.expirationDate < today) {
        stock.expired += item.totalQuantity
        stock.expiredRows += item.totalQuantity > 0 ? 1 : 0
        return
      }
      stock.available += item.availableQuantity
      stock.allocated += item.allocatedQuantity
      stock.quarantined += item.quarantinedQuantity
    })
  const first = await get('/api/inventory', { page: 0 })
  add(first)
  // 한꺼번에 요청이 몰리지 않게 네 쪽씩 읽는다
  for (let start = 1; start < first.totalPages; start += 4) {
    const pages = Array.from({ length: Math.min(4, first.totalPages - start) }, (_, index) => start + index)
    const results = await Promise.all(pages.map((page) => get('/api/inventory', { page })))
    results.forEach(add)
  }
  return stock
}

// 시작일부터 날짜별로 적치를 마쳐 재고로 들어온 수량. 거래 이력은 최신순이라 시작일보다 앞선 기록에서 멈춘다
export async function fetchReceivedByDate(from) {
  const totals = {}
  for (let page = 0; ; page += 1) {
    const { content, totalPages } = await get('/api/inventory/transactions', { page })
    content
      .filter((item) => item.type === 'PUTAWAY' && item.createdAt.slice(0, 10) >= from)
      .forEach((item) => {
        const date = item.createdAt.slice(0, 10)
        totals[date] = (totals[date] ?? 0) + item.availableDelta + item.quarantinedDelta
      })
    if (page + 1 >= totalPages || content.at(-1).createdAt.slice(0, 10) < from) {
      return totals
    }
  }
}

export const fetchReceivedOn = async (date) => (await fetchReceivedByDate(date))[date] ?? 0

// 지금 구독과 요금. 구독한 적이 없으면 null
export async function fetchSubscription() {
  try {
    const [subscription, plans] = await Promise.all([get('/api/subscriptions/current'), get('/api/subscription-plans')])
    return { ...subscription, monthlyPrice: plans.find((plan) => plan.id === subscription.planId)?.monthlyPrice ?? null }
  } catch (error) {
    if (error.status === 404) {
      return null
    }
    throw error
  }
}
