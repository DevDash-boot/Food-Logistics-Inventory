// 출고 시안(목록·상세·등록 공통). 비슷한 시안은 합쳐서 서로 다른 것만 남긴다.
export const OUTBOUND_DESIGNS = [
  { id: 'table', label: '기본 표', note: '지금의 표 화면' },
  { id: 'kanban', label: '칸반', note: '상태별 열에 카드를 놓는다' },
  { id: 'waybill', label: '운송장', note: '택배 송장과 바코드' },
  { id: 'track', label: '진행 트랙', note: '주문마다 5단계 진행 막대' },
  { id: 'control', label: '관제', note: '어두운 화면에 수량 막대' },
  { id: 'mono', label: '모노크롬', note: '흑백 타이포그래피와 얇은 구분선' },
  { id: 'inventory', label: '인벤토리', note: 'RPG 아이템 슬롯과 희귀도 프레임' },
  { id: 'arcade', label: '아케이드', note: '오락실 네온 스코어보드 카드' },
  { id: 'glacier', label: '콜드체인 빙하', note: '서리 낀 얼음빛 패널과 남색 글씨' },
  { id: 'kraft', label: '크라프트', note: '산지직송 상자에 붙인 종이 라벨' },
  { id: 'flap', label: '플립보드', note: '공항 출발 안내판처럼 한 줄씩' },
]
