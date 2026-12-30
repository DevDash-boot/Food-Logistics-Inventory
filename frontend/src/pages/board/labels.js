// 게시판 코드의 화면 표시 이름
export const CATEGORY_LABELS = {
  INBOUND: '입고',
  INVENTORY: '재고',
  OUTBOUND: '출고',
  QUALITY: '품질',
}

// 공지는 대상이 비어 있으면 전체
export const targetLabel = (post, isNotice) => CATEGORY_LABELS[post.category] ?? (isNotice ? '전체' : null)

export const STATUS_LABELS = {
  OPEN: '처리 중',
  DONE: '처리 완료',
}

// 처리 상태 배지의 색
export const STATUS_TONES = {
  OPEN: 'warn',
  DONE: 'ok',
}

// 2026-12-20T09:00:00 → 2026-12-20 09:00
export function formatDateTime(value) {
  return value ? value.slice(0, 16).replace('T', ' ') : ''
}
