// 대시보드의 영역별 단계. 3D 메인 화면과 같은 이름과 기준으로 묶는다
import { STAGE_STATUSES, STATUS_LABELS, countOf } from '../outbound/status.js'

const sumOf = (counts, codes) => codes.reduce((total, code) => total + counts[code], 0)
const detail = (summary, statuses) => statuses.map((code) => `${STATUS_LABELS[code]} ${summary.statusCounts[code] ?? 0}`)

export const inboundStages = (counts, received) => [
  { label: '입고 예정', value: counts && counts.REQUESTED },
  { label: '입고 검수', value: counts && sumOf(counts, ['INSPECTING', 'PASSED', 'PARTIAL_PASSED']) },
  { label: '적치', value: counts && counts.PUTAWAY_PENDING },
  // 누적 건수라서 오늘 적치를 마친 건수를 나눠 보여 준다
  { label: '입고 완료', value: counts && counts.COMPLETED, notes: counts && received && [`오늘 ${received.orders}`, `이전 ${counts.COMPLETED - received.orders}`], done: true },
]

export function outboundStages(summary, shipped) {
  const done = summary && countOf(summary, ['SHIPPED'])
  const stage = (label, name, to) => ({
    label,
    to,
    value: summary && countOf(summary, STAGE_STATUSES[name]),
    notes: summary && STAGE_STATUSES[name].length > 1 ? detail(summary, STAGE_STATUSES[name]) : null,
  })
  return [
    stage('할당 대기', 'allocation', '/outbound/allocation'),
    stage('피킹', 'picking', '/outbound/picking'),
    stage('출고 검수', 'inspection', '/outbound/inspection'),
    // 누적 건수라서 오늘 확정한 건수를 나눠 보여 준다
    { label: '출고 완료', to: '/outbound', value: done, notes: summary && shipped && [`오늘 ${shipped.orders}`, `이전 ${done - shipped.orders}`], done: true },
  ]
}

export const returnStages = (counts) => [
  { label: '반품 접수', value: counts && counts.REQUESTED },
  { label: '검수·처리 중', value: counts && counts.INSPECTING },
  { label: '재입고', value: counts && counts.RESTOCKED, done: true },
  { label: '격리·폐기', value: counts && counts.QUARANTINED + counts.DISPOSED, notes: counts && [`격리 ${counts.QUARANTINED}`, `폐기 ${counts.DISPOSED}`], done: true },
]

export const stockStages = (stock) => [
  { label: '가용', value: stock && stock.available },
  { label: '할당', value: stock && stock.allocated },
  { label: '격리', value: stock && stock.quarantined },
  { label: '만료', value: stock && stock.expired },
]

export const SUBSCRIPTION_LABELS = {
  PENDING: '결제 대기',
  ACTIVE: '이용 중',
  PAST_DUE: '결제 실패',
  CANCEL_SCHEDULED: '해지 예정',
  CANCELLED: '해지됨',
}

export const today = () =>
  new Date().toLocaleDateString('ko-KR', { month: 'long', day: 'numeric', weekday: 'long' })
