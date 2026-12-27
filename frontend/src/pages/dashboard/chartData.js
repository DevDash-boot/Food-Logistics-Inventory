// 서버 응답을 차트 줄로 바꾸는 함수
import { STAGE_STATUSES, countOf, toDateInput } from '../outbound/status.js'

const DAY = 86400000
const TOP = 6

export const PERIODS = [7, 14, 30]

// 오늘을 포함한 최근 며칠. 지역 시간 기준
export function periodOf(days) {
  const now = new Date()
  return { from: toDateInput(new Date(now.getTime() - (days - 1) * DAY)), to: toDateInput(now) }
}

// 0부터 시작하고 1, 2, 5 단위로 끊는 눈금
export function axisOf(max) {
  const rough = Math.max(max, 1) / 4
  const base = 10 ** Math.floor(Math.log10(rough))
  const step = Math.max(1, [1, 2, 5, 10].map((unit) => unit * base).find((unit) => unit >= rough))
  const count = Math.max(1, Math.ceil(max / step))
  return { top: step * count, ticks: Array.from({ length: count + 1 }, (_, index) => index * step) }
}

export function formatSeconds(seconds) {
  const minutes = Math.floor(seconds / 60)
  return minutes > 0 ? `${minutes}분 ${seconds % 60}초` : `${seconds}초`
}

const shortDate = (date) => `${Number(date.slice(5, 7))}/${Number(date.slice(8, 10))}`

export const shippedRows = (rows) =>
  rows.map((row) => ({ key: row.date, label: shortDate(row.date), value: row.quantity, note: `출고 ${row.orderCount}건`, orders: row.orderCount }))

// 적치가 없는 날도 0으로 채운다
export const receivedRows = (totals, days) =>
  Array.from({ length: days }, (_, index) => {
    const date = toDateInput(new Date(Date.now() - (days - 1 - index) * DAY))
    return { key: date, label: shortDate(date), value: totals[date] ?? 0 }
  })

// 상위 몇 곳만 따로 두고 나머지는 하나로 합친다
export function customerRows(rows) {
  const all = rows.map((row) => ({ key: row.customerId, label: row.customerName, value: row.quantity, note: `${row.orderCount}건`, orders: row.orderCount }))
  if (all.length <= TOP + 1) {
    return all
  }
  const rest = all.slice(TOP)
  const sum = (key) => rest.reduce((total, row) => total + row[key], 0)
  return [...all.slice(0, TOP), { key: 'rest', label: `그 외 ${rest.length}곳`, value: sum('value'), note: `${sum('orders')}건`, orders: sum('orders') }]
}

export const workerRows = (rows) =>
  [...rows]
    .sort((a, b) => b.completedCount - a.completedCount)
    .map((row) => ({ key: row.assigneeId, label: row.assigneeName, value: row.completedCount, note: `평균 ${formatSeconds(row.averageSeconds)}` }))

// 완료가 없는 날은 0초가 아니라 빈 값
export const paceRows = (rows) =>
  rows.map((row) => ({
    key: row.date,
    label: shortDate(row.date),
    value: row.completedCount > 0 ? row.averageSeconds / 60 : null,
    seconds: row.averageSeconds,
    note: row.completedCount > 0 ? `완료 ${row.completedCount}건` : null,
  }))

export const reasonRows = (rows) =>
  [...rows]
    .sort((a, b) => b.shortQuantity - a.shortQuantity)
    .map((row) => ({ key: row.reason ?? '사유 없음', label: row.reason ?? '사유 없음', value: row.shortQuantity, note: `피킹 항목 ${row.lineCount}개` }))

// 3D 메인 화면과 같은 세 단계
export const progressRows = (summary) => [
  { key: 'allocation', label: '할당 대기', value: countOf(summary, STAGE_STATUSES.allocation) },
  { key: 'picking', label: '피킹', value: countOf(summary, STAGE_STATUSES.picking) },
  { key: 'inspection', label: '출고 검수', value: countOf(summary, STAGE_STATUSES.inspection) },
]

export function storageRows(locations) {
  return [
    ['AMBIENT', '상온'],
    ['CHILLED', '냉장'],
    ['FROZEN', '냉동'],
  ]
    .map(([type, label]) => {
      const items = locations.filter((item) => item.storageType === type)
      const used = items.reduce((sum, item) => sum + item.usedCapacity, 0)
      const capacity = items.reduce((sum, item) => sum + item.capacity, 0)
      return { key: type, label, value: capacity > 0 ? Math.min(100, Math.round((used / capacity) * 100)) : 0, used, capacity, note: `${used.toLocaleString()} / ${capacity.toLocaleString()} · ${items.length}곳` }
    })
    .filter((row) => row.capacity > 0)
}
