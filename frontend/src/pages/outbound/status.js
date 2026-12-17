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

// 2026-12-20T09:00:00 → 2026-12-20 09:00
export function formatDateTime(value) {
  return value ? value.slice(0, 16).replace('T', ' ') : ''
}
