import { useEffect, useState } from 'react'
import { fetchHandovers, fetchNotices, fetchPinnedNotices } from '../../api/board.js'
import {
  fetchDisposalCount,
  fetchHoldCount,
  fetchInboundCounts,
  fetchReceivedOn,
  fetchReturnCounts,
  fetchStock,
  fetchSubscription,
} from '../../api/hub.js'
import { fetchInboundOrders } from '../../api/inbound.js'
import { fetchLocations, warehouses as fetchAllWarehouses } from '../../api/warehouse.js'
import { fetchOrders, fetchPartialAllocations, fetchShippedOn, fetchShortStocks, fetchStalledTasks, fetchSummary } from '../../api/outbound.js'
import { OUTBOUND_WORKERS, hasRole } from '../../auth/roles.js'
import { useAuth } from '../../auth/useAuth.js'
import { toDateInput } from '../outbound/status.js'
import { allPages } from '../inventory/model.js'

// 3D 화면의 전체 사용률과 같은 기준. 등록한 위치가 없으면 null
async function fetchFillRate() {
  const warehouses = await allPages(fetchAllWarehouses, { size: 100 })
  const pages = await Promise.all(warehouses.map((item) => fetchLocations(item.id)))
  const locations = pages.flatMap((page) => page.content)
  const capacity = locations.reduce((total, item) => total + item.capacity, 0)
  const used = locations.reduce((total, item) => total + item.usedCapacity, 0)
  return capacity > 0 ? Math.min(100, Math.round((used / capacity) * 100)) : null
}

// 값 이름, 실패했을 때 보여 줄 이름, 조회 함수
const SOURCES = [
  ['summary', '출고 현황', fetchSummary],
  ['shipped', '오늘 출고', () => fetchShippedOn(toDateInput(new Date()))],
  ['inbound', '입고 현황', fetchInboundCounts],
  ['received', '오늘 입고', () => fetchReceivedOn(toDateInput(new Date()))],
  ['stock', '재고', fetchStock],
  ['fillRate', '창고 사용률', fetchFillRate],
  ['returns', '반품', fetchReturnCounts],
  ['holds', '입고 격리', fetchHoldCount],
  ['disposals', '폐기 신청', fetchDisposalCount],
  ['subscription', '구독', fetchSubscription],
  ['recentInbound', '최근 입고', () => fetchInboundOrders({ page: 0, size: 5, sort: 'id,desc' })],
  ['recentOutbound', '최근 출고', () => fetchOrders({ page: 0, size: 5, sort: 'id,desc' })],
  ['notices', '공지', () => fetchNotices({ size: 4 })],
  ['pinned', '공지', fetchPinnedNotices],
  ['open', '인수인계', () => fetchHandovers({ status: 'OPEN', size: 5 })],
]

// 출고 담당자와 관리자만 조회할 수 있는 값
const WORKER_SOURCES = [
  ['stalled', '방치된 피킹', () => fetchStalledTasks()],
  ['partials', '오래된 부분 할당', () => fetchPartialAllocations()],
  ['shortStocks', '실사할 재고', fetchShortStocks],
]

// 한 영역이 실패해도 나머지는 보여 준다. 읽기 전인 값은 undefined다
export function useDashboardData() {
  const { user } = useAuth()
  const isOutboundWorker = hasRole(user, OUTBOUND_WORKERS)
  const [data, setData] = useState({})
  const [failed, setFailed] = useState([])

  useEffect(() => {
    let ignore = false
    const sources = isOutboundWorker ? [...SOURCES, ...WORKER_SOURCES] : SOURCES
    // 느린 조회를 기다리지 않고 도착한 값부터 보여 준다
    sources.forEach(([key, label, load]) =>
      load()
        .then((value) => !ignore && setData((current) => ({ ...current, [key]: value })))
        .catch(() => !ignore && setFailed((current) => [...current, label])),
    )
    return () => {
      ignore = true
    }
  }, [isOutboundWorker])

  return { ...data, isOutboundWorker, failed }
}
