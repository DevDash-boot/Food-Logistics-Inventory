// 대시보드의 영역별 단계. 3D 메인 화면과 같은 이름과 기준으로 묶는다
import { STAGE_STATUSES, STATUS_LABELS, countOf } from '../outbound/status.js'

const sumOf = (counts, codes) => codes.reduce((total, code) => total + counts[code], 0)
const detail = (summary, statuses) => statuses.map((code) => `${STATUS_LABELS[code]} ${summary.statusCounts[code] ?? 0}`)

export const inboundStages = (counts, received) => [
  { label: '입고 예정', value: counts && counts.REQUESTED, to: '/inbound/inspection?status=REQUESTED' },
  { label: '입고 검수', value: counts && sumOf(counts, ['INSPECTING', 'PASSED', 'PARTIAL_PASSED']), to: '/inbound/inspection' },
  { label: '적치', value: counts && counts.PUTAWAY_PENDING, to: '/inbound/putaway' },
  // 요약 카드와 같은 오늘 적치 완료 건수
  { label: '오늘 입고', value: received && received.orders, notes: counts && [`누적 ${counts.COMPLETED}`], to: '/inbound/inspection?status=COMPLETED', done: true },
]

export function outboundStages(summary, shipped) {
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
    // 요약 카드와 같은 오늘 출고 확정 건수
    { label: '오늘 출고', to: '/outbound', value: shipped && shipped.orders, notes: summary && [`누적 ${countOf(summary, ['SHIPPED'])}`], done: true },
  ]
}

export const returnStages = (counts) => [
  { label: '반품 접수', value: counts && counts.REQUESTED, to: '/returns' },
  { label: '검수·처리 중', value: counts && counts.INSPECTING, to: '/returns' },
  { label: '재입고', value: counts && counts.RESTOCKED, to: '/returns', done: true },
  { label: '격리·폐기', value: counts && counts.QUARANTINED + counts.DISPOSED, notes: counts && [`격리 ${counts.QUARANTINED}`, `폐기 ${counts.DISPOSED}`], to: '/returns', done: true },
]

export const stockStages = (stock) => [
  { label: '가용', value: stock && stock.available, to: '/inventory' },
  { label: '할당', value: stock && stock.allocated, to: '/inventory' },
  { label: '격리', value: stock && stock.quarantined, to: '/inventory?status=QUARANTINED' },
  { label: '만료', value: stock && stock.expired, to: '/inventory?status=EXPIRED' },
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
