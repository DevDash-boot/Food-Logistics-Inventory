// 출고 흐름 순서와 각 상태를 처리하는 화면 주소
export const FLOW = [
  ['REQUESTED', '/outbound/allocation'],
  ['WAITING_STOCK', '/outbound/allocation'],
  ['ALLOCATED', '/outbound/picking'],
  ['PICKING', '/outbound/picking'],
  ['INSPECTING', '/outbound/inspection'],
  ['SHIPPED', '/outbound'],
]

export const today = () =>
  new Date().toLocaleDateString('ko-KR', { month: 'long', day: 'numeric', weekday: 'long' })
