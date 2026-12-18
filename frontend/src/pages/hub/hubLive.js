// 서버 응답을 메인 화면 값으로 바꾼다
import { STATUS_LABELS } from '../outbound/status.js'
import { DOCK_BAYS } from './hubScene.js'

const INBOUND_LABELS = {
  REQUESTED: '입고요청 등록',
  INSPECTING: '검수 중',
  PASSED: '검수 통과',
  PARTIAL_PASSED: '검수 부분통과',
  FAILED: '검수 실패',
  PUTAWAY_PENDING: '적치 대기 중',
  COMPLETED: '입고 완료',
  CANCELLED: '취소',
}

// 차량이 있는 입고 상태와 화면 단계
const INBOUND_PHASE = {
  REQUESTED: 'arriving',
  INSPECTING: 'working',
  PASSED: 'working',
  PARTIAL_PASSED: 'working',
  PUTAWAY_PENDING: 'working',
}

// 차량이 있는 출고 상태와 화면 단계
const OUTBOUND_PHASE = {
  REQUESTED: 'waiting',
  WAITING_STOCK: 'waiting',
  ALLOCATED: 'arriving',
  PICKING: 'working',
  INSPECTING: 'working',
}

const OUTBOUND_IN_PROGRESS = Object.keys(OUTBOUND_PHASE)

const pad = (n) => String(n).padStart(2, '0')

function shortTime(value) {
  if (!value) {
    return ''
  }
  const date = new Date(value)
  return `${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`
}

function percentOf(locations) {
  const capacity = locations.reduce((sum, item) => sum + item.capacity, 0)
  const used = locations.reduce((sum, item) => sum + item.usedCapacity, 0)
  return capacity > 0 ? Math.min(100, Math.round((used / capacity) * 100)) : null
}

// 받은 데이터가 없는 부분은 null로 둔다
export function buildLive({ locations, summary, outbound, inbound }) {
  const inboundActive = (inbound ?? []).filter((order) => INBOUND_PHASE[order.status])
  const outboundActive = (outbound ?? []).filter((order) => OUTBOUND_PHASE[order.status])

  const byType = (type) => (locations ?? []).filter((item) => item.storageType === type)
  const cold = { frozen: percentOf(byType('FROZEN')), chilled: percentOf(byType('CHILLED')) }
  const total = locations ? percentOf(locations) : null

  const inProgress = summary
    ? OUTBOUND_IN_PROGRESS.reduce((sum, status) => sum + (summary.statusCounts[status] ?? 0), 0)
    : outboundActive.length

  const kpis = [
    { key: 'stock', label: '보관 위치', value: locations ? String(locations.length) : '-', unit: '곳', tone: 'amber' },
    { key: 'out', label: '오늘 출고 예정', value: summary ? String(summary.todayScheduled) : '-', unit: '건', tone: 'green' },
    { key: 'in', label: '입고 진행', value: inbound ? String(inboundActive.length) : '-', unit: '건', tone: 'blue' },
    { key: 'order', label: '처리 중 출고', value: String(inProgress), unit: '건', tone: 'purple' },
  ]

  const rings = [
    { key: 'fill', label: '전체 사용률', value: total ?? 0, tone: 'blue' },
    { key: 'frozen', label: cold.frozen === null ? '냉동 없음' : '냉동 사용률', value: cold.frozen ?? 0, tone: 'green' },
    { key: 'chilled', label: cold.chilled === null ? '냉장 없음' : '냉장 사용률', value: cold.chilled ?? 0, tone: 'purple' },
  ]

  // 입고장과 출고장에는 각각 두 대까지 세운다
  const docks = []
  ;[
    ['in', inboundActive, (order) => INBOUND_PHASE[order.status], (order) => order.inboundOrderId, (order) => order.supplierName],
    ['out', outboundActive, (order) => OUTBOUND_PHASE[order.status], (order) => order.id, (order) => order.customerName],
  ].forEach(([kind, orders, phaseOf, idOf, nameOf]) => {
    const bays = DOCK_BAYS.filter((bay) => bay.kind === kind)
    orders.slice(0, bays.length).forEach((order, index) => {
      docks.push({
        id: `#${idOf(order)}`,
        kind,
        label: bays[index].label,
        name: nameOf(order) ?? '',
        phase: phaseOf(order),
        bay: bays[index].id,
      })
    })
  })

  const events = [
    ...(inbound ?? []).map((order) => ({
      at: order.createdAt,
      tone: order.status === 'FAILED' || order.status === 'CANCELLED' ? 'amber' : 'blue',
      title: `입고 #${order.inboundOrderId} ${order.supplierName ?? ''}`,
      detail: `(${INBOUND_LABELS[order.status] ?? order.status})`,
    })),
    ...(outbound ?? []).map((order) => ({
      at: order.requestedDate,
      tone: order.status === 'CANCELLED' ? 'amber' : 'purple',
      title: `출고 #${order.id} ${order.customerName ?? ''}`,
      detail: `(${STATUS_LABELS[order.status] ?? order.status})`,
    })),
  ]
    .filter((event) => event.at)
    .sort((a, b) => new Date(b.at) - new Date(a.at))
    .slice(0, 4)
    .map((event, index) => ({ ...event, id: index, time: shortTime(event.at) }))

  return { kpis, rings, docks, events, cold }
}
