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
