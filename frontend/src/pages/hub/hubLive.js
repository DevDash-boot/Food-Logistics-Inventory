// 서버 응답을 메인 화면 값으로 바꾼다
import { STAGE_STATUSES, STATUS_LABELS, countOf } from '../outbound/status.js'
import { BAYS_PER_ROW, DOCK_BAYS, RACK_RECTS } from './hubLayout.js'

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

// 입고 상태별 차량 위치와 장비 작업. rank가 작을수록 먼저 도크에 세운다
const INBOUND_WORK = {
  INSPECTING: { rank: 0, text: '하차·검수 중', tone: 'green', work: { truck: 'docked', unload: true } },
  PUTAWAY_PENDING: { rank: 1, text: '적치 중', tone: 'green', work: { truck: 'docked' } },
  PASSED: { rank: 2, text: '확정 대기', tone: 'blue', work: { truck: 'docked' } },
  PARTIAL_PASSED: { rank: 2, text: '확정 대기', tone: 'blue', work: { truck: 'docked' } },
  REQUESTED: { rank: 3, text: '입고 예정', tone: 'idle', work: { truck: 'queued' } },
}

// 출고 상태별 차량 위치와 장비 작업
const OUTBOUND_WORK = {
  INSPECTING: { rank: 0, text: '검수·상차 중', tone: 'green', work: { truck: 'docked', load: true } },
  PICKING: { rank: 1, text: '피킹 중', tone: 'green', work: { truck: 'docked' } },
  ALLOCATED: { rank: 2, text: '할당 완료', tone: 'blue', work: { truck: 'queued' } },
  WAITING_STOCK: { rank: 3, text: '재고 대기', tone: 'amber', work: { truck: 'away' } },
  REQUESTED: { rank: 4, text: '출고 요청', tone: 'idle', work: { truck: 'away' } },
}

const pad = (n) => String(n).padStart(2, '0')

function shortTime(value) {
  if (!value) {
    return ''
  }
  const date = new Date(value)
  return `${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`
}

const count = (value) => (value == null ? '-' : value.toLocaleString('ko-KR'))

function percentOf(locations) {
  const capacity = locations.reduce((sum, item) => sum + item.capacity, 0)
  const used = locations.reduce((sum, item) => sum + item.usedCapacity, 0)
  return capacity > 0 ? Math.min(100, Math.round((used / capacity) * 100)) : null
}

// 급한 작업부터 도크에 세우고, 이미 서 있던 차량은 같은 자리를 지킨다
function assignDocks(kind, orders, works, previous) {
  const bays = DOCK_BAYS.filter((bay) => bay.kind === kind)
  const chosen = [...orders].sort((a, b) => works[a.status].rank - works[b.status].rank).slice(0, bays.length)
  const placed = new Map()
  chosen.forEach((order) => {
    const before = previous.find((dock) => dock.kind === kind && dock.orderId === order.orderId)
    if (before) {
      placed.set(before.bay, order)
    }
  })
  chosen
    .filter((order) => ![...placed.values()].includes(order))
    .forEach((order) => placed.set(bays.find((bay) => !placed.has(bay.id)).id, order))
  return bays
    .filter((bay) => placed.has(bay.id))
    .map((bay) => {
      const order = placed.get(bay.id)
      const { text, tone, work } = works[order.status]
      return { id: `#${order.orderId}`, orderId: order.orderId, kind, label: bay.label, bay: bay.id, name: order.partner ?? '', order, text, tone, work }
    })
}

// 위치 코드의 첫 글자가 랙 이름과 같으면 그 랙에, 아니면 빈칸에 차례로 놓는다
export function placeShelves(shelves) {
  const cells = RACK_RECTS.flatMap((rack) => Array.from({ length: BAYS_PER_ROW }, (_, bay) => ({ rack, bay, shelf: null })))
  const rest = []
  shelves.forEach((shelf) => {
    const cell = cells.find((item) => !item.shelf && item.rack.code === shelf.code[0]?.toUpperCase())
    if (cell) {
      cell.shelf = shelf
    } else {
      rest.push(shelf)
    }
  })
  let hidden = 0
  rest.forEach((shelf) => {
    const cell = cells.find((item) => !item.shelf)
    if (cell) {
      cell.shelf = shelf
    } else {
      hidden += 1
    }
  })
  return { cells, hidden }
}

// 받은 데이터가 없는 부분은 null로 둔다
export function buildLive({ locations = null, summary = null, outbound = null, inbound = null, inboundCounts = null, stock = null, shipped = null, received = null }, previousDocks = []) {
  const inboundActive = (inbound ?? []).filter((order) => INBOUND_WORK[order.status])
  const outboundActive = (outbound ?? []).filter((order) => OUTBOUND_WORK[order.status])

  const byType = (type) => (locations ?? []).filter((item) => item.storageType === type)
  const cold = locations && { frozen: percentOf(byType('FROZEN')), chilled: percentOf(byType('CHILLED')) }
  const roomOf = (type) => {
    const items = byType(type)
    return {
      percent: percentOf(items),
      count: items.length,
      used: items.reduce((sum, item) => sum + item.usedCapacity, 0),
      capacity: items.reduce((sum, item) => sum + item.capacity, 0),
      top: items
        .map((item) => ({ id: item.id, code: item.code, percent: percentOf([item]) ?? 0 }))
        .sort((a, b) => a.code.localeCompare(b.code, 'ko', { numeric: true })),
    }
  }
  const rooms = locations ? { frozen: roomOf('FROZEN'), chilled: roomOf('CHILLED') } : null
  const total = locations ? percentOf(locations) : null

  // 입고부터 출고까지 단계별 건수
  const inboundCount = (...statuses) => (inboundCounts ? statuses.reduce((sum, status) => sum + inboundCounts[status], 0) : null)
  const outboundCount = (stage) => (summary ? countOf(summary, STAGE_STATUSES[stage]) : null)
  const flow = [
    { key: 'expected', label: '입고 예정', tone: 'blue', value: inboundCount('REQUESTED') },
    { key: 'receive', label: '입고 검수', tone: 'blue', value: inboundCount('INSPECTING', 'PASSED', 'PARTIAL_PASSED') },
    { key: 'putaway', label: '적치', tone: 'blue', value: inboundCount('PUTAWAY_PENDING') },
    { key: 'allocate', label: '할당 대기', tone: 'amber', value: outboundCount('allocation') },
    { key: 'pick', label: '피킹', tone: 'amber', value: outboundCount('picking') },
    { key: 'ship', label: '출고 검수', tone: 'amber', value: outboundCount('inspection') },
  ]
  // 입고와 출고를 합친 처리 중 건수, 한쪽이라도 못 읽으면 빈 값
  const open = flow.some((step) => step.value == null) ? null : flow.reduce((sum, step) => sum + step.value, 0)

  const kpis = [
    { key: 'stock', to: '/inventory', label: '전체 재고', value: count(stock), unit: '개', tone: 'amber' },
    { key: 'out', to: '/outbound', label: '오늘 출고', value: count(shipped?.orders), unit: shipped ? `건 · ${count(shipped.quantity)}개` : '건', tone: 'green' },
    { key: 'in', to: '/inbound/inspection?status=COMPLETED', label: '오늘 입고', value: count(received?.orders), unit: received ? `건 · ${count(received.quantity)}개` : '건', tone: 'blue' },
    { key: 'order', to: '/dashboard', label: '처리 중 입출고', value: count(open), unit: '건', tone: 'purple' },
  ]

  const rings = [
    { key: 'fill', label: '전체 사용률', value: total, tone: 'blue' },
    { key: 'frozen', label: cold && cold.frozen === null ? '냉동 없음' : '냉동 사용률', value: cold?.frozen ?? null, tone: 'green' },
    { key: 'chilled', label: cold && cold.chilled === null ? '냉장 없음' : '냉장 사용률', value: cold?.chilled ?? null, tone: 'purple' },
  ]

  const docks = [
    ...assignDocks('in', inboundActive.map((order) => ({ ...order, orderId: order.inboundOrderId, partner: order.supplierName })), INBOUND_WORK, previousDocks),
    ...assignDocks('out', outboundActive.map((order) => ({ ...order, orderId: order.id, partner: order.customerName })), OUTBOUND_WORK, previousDocks),
  ]
  const putaway = inboundActive.some((order) => order.status === 'PUTAWAY_PENDING')
  const picking = outboundActive.some((order) => order.status === 'PICKING')

  // 평면도에 칠할 상온 보관 위치
  const shelves = locations
    ? byType('AMBIENT')
        .filter((item) => item.active !== false)
        .map((item) => ({ id: item.id, code: item.code, percent: percentOf([item]) ?? 0, used: item.usedCapacity, capacity: item.capacity }))
        .sort((a, b) => a.code.localeCompare(b.code, 'ko', { numeric: true }))
    : null

  const events = [
    ...(inbound ?? []).map((order) => ({
      at: order.createdAt,
      when: '입고 등록',
      tone: order.status === 'FAILED' || order.status === 'CANCELLED' ? 'amber' : 'blue',
      title: `입고 #${order.inboundOrderId} ${order.supplierName ?? ''}`,
      to: `/inbound/${order.inboundOrderId}`,
      detail: `(${INBOUND_LABELS[order.status] ?? order.status})`,
    })),
    ...(outbound ?? []).map((order) => ({
      at: order.requestedDate,
      when: '출고 예정',
      tone: order.status === 'CANCELLED' ? 'amber' : 'purple',
      title: `출고 #${order.id} ${order.customerName ?? ''}`,
      to: `/outbound/orders/${order.id}`,
      detail: `(${STATUS_LABELS[order.status] ?? order.status})`,
    })),
  ]
    .filter((event) => event.at)
    .sort((a, b) => new Date(b.at) - new Date(a.at))
    .slice(0, 4)
    .map((event, index) => ({ ...event, id: index, time: shortTime(event.at) }))

  // 냉동·냉장 위치 코드. 지게차가 랙 대신 창고 문 앞으로 간다
  const coldCodes = Object.fromEntries(
    [...byType('FROZEN'), ...byType('CHILLED')].map((item) => [item.code, item.storageType === 'FROZEN' ? 'frozen' : 'chilled']),
  )

  return { kpis, rings, docks, events, cold, rooms, putaway, picking, flow, shelves, coldCodes }
}
