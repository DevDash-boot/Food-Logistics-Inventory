// 출고 상태의 화면 표시 이름
export const STATUS_LABELS = {
  REQUESTED: '요청됨',
  WAITING_STOCK: '재고 대기',
  ALLOCATED: '할당 완료',
  PICKING: '피킹 중',
  INSPECTING: '검수 중',
  SHIPPED: '출고 완료',
  CANCELLED: '취소',
}

// 업무 단계별 출고 상태. 3D 메인 화면과 출고 화면이 같은 기준으로 센다
export const STAGE_STATUSES = {
  allocation: ['REQUESTED', 'WAITING_STOCK'],
  picking: ['ALLOCATED', 'PICKING'],
  inspection: ['INSPECTING'],
}

// 처리 중인 출고 상태
export const IN_PROGRESS = Object.values(STAGE_STATUSES).flat()

export const countOf = (summary, statuses) =>
  statuses.reduce((sum, status) => sum + (summary.statusCounts[status] ?? 0), 0)

// 목록 정렬. 3D 메인 화면의 작업 현황과 같은 순서
export const ORDER_SORT = 'requestedDate,desc'
// 처리할 상태만 볼 때는 납기가 가까운 순
export const OPEN_ORDER_SORT = 'requestedDate,asc'

// 출고 상태 배지의 색
export const STATUS_TONES = {
  WAITING_STOCK: 'warn',
  ALLOCATED: 'info',
  PICKING: 'info',
  INSPECTING: 'warn',
  SHIPPED: 'ok',
  CANCELLED: 'error',
}

// 출고 요청 취소 사유의 화면 표시 이름
export const CANCEL_REASON_LABELS = {
  CUSTOMER_REQUEST: '출고처 요청',
  DUPLICATE_ORDER: '중복 요청',
  WRONG_ENTRY: '입력 오류',
  OUT_OF_STOCK: '재고 부족',
  OTHER: '기타',
}

// 2026-12-20T09:00:00 → 2026-12-20 09:00
export function formatDateTime(value) {
  return value ? value.slice(0, 16).replace('T', ' ') : ''
}

// 지역 시간 기준 날짜 문자열
export function toDateInput(date) {
  const pad = (value) => String(value).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
}

// 창고 이름과 위치 코드. 위치 코드는 창고마다 같을 수 있다
export const stockPlace = (stock) => (stock.locationCode ? `${stock.warehouseName} ${stock.locationCode}` : null)

// 부족 사유 통계가 흩어지지 않게 고르는 값
export const SHORT_REASONS = ['파손', '위치에 없음', '수량 부족', '유통기한 문제']

export const PRIORITY_LABELS = { HIGH: '긴급', NORMAL: '보통', LOW: '낮음' }

// 납기 조건. 출고 완료와 취소는 서버가 뺀다
export const DUE_LABELS = { OVERDUE: '납기 지남', TODAY: '오늘 납기', SOON: '3일 안 납기' }

// 진행 이력의 동작 이름
export const HISTORY_LABELS = {
  OUTBOUND_REQUESTED: '출고 요청 등록',
  OUTBOUND_UPDATED: '출고일·출고처 변경',
  OUTBOUND_LINE_QUANTITY_CHANGED: '수량 변경',
  OUTBOUND_PRIORITY_CHANGED: '우선순위 변경',
  OUTBOUND_CANCELLED: '요청 취소',
  OUTBOUND_ALLOCATED: 'FEFO 할당',
  OUTBOUND_ALLOCATION_RELEASED: '할당 해제',
  OUTBOUND_ALLOCATION_AUTO_RELEASED: '할당 자동 해제',
  PICKING_WAVE_CREATED: '묶음 피킹 생성',
  PICKING_WAVE_TASK_REMOVED: '묶음에서 제외',
  PICKING_STARTED: '피킹 시작',
  PICKING_REASSIGNED: '피킹 담당자 변경',
  PICKING_RESUMED: '피킹 보류 해제',
  PICKING_COMPLETED: '피킹 완료',
  OUTBOUND_INSPECTED: '출고 검수',
  OUTBOUND_SHIPPED: '출고 확정',
}

const CODE_LABELS = {
  ...STATUS_LABELS,
  ...PRIORITY_LABELS,
  ...CANCEL_REASON_LABELS,
  PENDING: '대기',
  IN_PROGRESS: '진행 중',
  COMPLETED: '완료',
  ON_HOLD: '보류',
  PASSED: '합격',
  FAILED: '불합격',
}

// 재고를 기다리다 할당이 자동으로 풀린 시각. 그 뒤에 다시 할당했으면 null
export function autoReleasedAt(history) {
  const last = history?.findLast((item) => item.action.startsWith('OUTBOUND_ALLOCAT'))
  return last?.action === 'OUTBOUND_ALLOCATION_AUTO_RELEASED' ? last.createdAt : null
}

// 이력 문장 속 서버 코드를 화면 이름으로 바꾸고, 바뀌지 않은 값은 뺀다
export function readableSummary(summary) {
  return (summary ?? '')
    .split(', ')
    .filter((part) => !/: (.+) -> \1$/.test(part))
    .join(', ')
    .replace(/\b[A-Z][A-Z_]+\b/g, (code) => CODE_LABELS[code] ?? code)
    .replace(/(\d{4}-\d{2}-\d{2})T(\d{2}:\d{2})[\d:.]*/g, '$1 $2')
    .replace(/출고처: (\d+) ->/, '출고처 번호: $1 ->')
    .replaceAll('->', '→')
}
