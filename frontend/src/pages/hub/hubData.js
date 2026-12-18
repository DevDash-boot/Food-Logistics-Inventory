// 메인 화면에 보이는 시연용 샘플 값
// 서버 데이터가 아니다

export const KPIS = [
  { key: 'stock', label: '전체 재고', value: '125,430', unit: '개', tone: 'amber' },
  { key: 'out', label: '오늘 출고', value: '18,720', unit: '개', tone: 'green' },
  { key: 'in', label: '오늘 입고', value: '16,530', unit: '개', tone: 'blue' },
  { key: 'order', label: '처리 중 주문', value: '12', unit: '건', tone: 'purple' },
]

export const RINGS = [
  { key: 'fill', label: '적재율', value: 78, tone: 'blue' },
  { key: 'run', label: '가동률', value: 92, tone: 'green' },
  { key: 'ok', label: '정상', value: 98, tone: 'purple' },
]

export const LEGEND = [
  { label: 'AGV', tone: 'blue' },
  { label: '지게차', tone: 'amber' },
  { label: '작업자', tone: 'green' },
  { label: '트럭', tone: 'truck' },
  { label: '랙', tone: 'rack' },
  { label: '냉동 창고', tone: 'frozen' },
  { label: '냉장 창고', tone: 'chilled' },
]

// 트럭이 도는 단계의 화면 표시
export const DOCK_PHASE = {
  arriving: { text: '도착 중', tone: 'blue' },
  working: { text: '작업 중', tone: 'green' },
  leaving: { text: '출발', tone: 'purple' },
  waiting: { text: '도착 예정', tone: 'idle' },
}

const EVENT_TEMPLATES = [
  { tone: 'blue', title: 'AGV #A-01 이동 중', detail: '(A-03 → 출고구역)' },
  { tone: 'green', title: '작업자 김○○ 출고 피킹 완료', detail: '(B-02)' },
  { tone: 'amber', title: '지게차 #F-01 이동 중', detail: '(보관구역 → A-01)' },
  { tone: 'green', title: '입고 상품 적치 완료', detail: '(A-04)' },
  { tone: 'purple', title: '출고 주문 처리 중', detail: '(#ORD-20261218-001)' },
  { tone: 'blue', title: 'AGV #A-02 충전 구역 복귀', detail: '(C-01)' },
  { tone: 'green', title: '냉장 LOT 유통기한 점검 완료', detail: '(B-03)' },
  { tone: 'blue', title: '냉동 창고 온도 -18.2℃ 정상', detail: '(냉동 창고)' },
  { tone: 'green', title: '냉장 창고 적치 완료', detail: '(냉장 창고)' },
]

export function makeEvent(index, time) {
  const template = EVENT_TEMPLATES[index % EVENT_TEMPLATES.length]
  return { ...template, id: index, time }
}
