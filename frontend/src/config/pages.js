// 메뉴와 목록 화면의 구성. 각 파트가 실제 화면을 만들면 App.jsx 의 해당 라우트를 교체한다.
export const menuGroups = [
  {
    title: '입고',
    items: [
      {
        path: 'inbound',
        label: '입고 관리',
        description: '입고 예정을 확인하고 검수와 격리를 처리합니다.',
        action: '입고 예정 등록',
        search: '입고 번호, 공급업체 검색',
        columns: ['입고 번호', '공급업체', '입고 예정일', '품목 수', '상태'],
      },
      {
        path: 'inbound/putaway',
        label: '적재(적치)',
        description: '검수를 마친 LOT를 보관 위치에 적치합니다.',
        action: '적치 작업 생성',
        search: 'LOT 번호, 상품명 검색',
        columns: ['작업 번호', '상품', 'LOT', '수량', '보관 위치', '상태'],
      },
    ],
  },
  {
    title: '재고',
    items: [
      {
        path: 'inventory',
        label: '재고·창고',
        description: 'LOT와 유통기한별 재고를 보관 위치 기준으로 조회합니다.',
        action: '재고 실사 시작',
        search: '상품명, LOT 번호, 위치 검색',
        columns: ['상품', 'LOT', '유통기한', '보관 위치', '보유 수량', '할당 수량', '가용 수량'],
        expiryLegend: true,
      },
    ],
  },
  {
    title: '출고',
    items: [
      {
        path: 'outbound',
        label: '출고 관리',
        description: '유통기한이 빠른 LOT부터 할당하고 검수 후 출고를 확정합니다.',
        action: '출고 요청 등록',
        search: '출고 번호, 고객사 검색',
        columns: ['출고 번호', '고객사', '출고 요청일', '품목 수', '상태'],
      },
    ],
  },
  {
    title: '품질',
    items: [
      {
        path: 'returns',
        label: '반품·품질',
        description: '반품을 접수하고 검수 결과에 따라 재입고·격리·폐기합니다.',
        action: '반품 접수',
        search: '반품 번호, 고객사 검색',
        columns: ['반품 번호', '고객사', '접수일', '품목 수', '상태'],
      },
    ],
  },
  {
    title: '관리',
    items: [
      {
        path: 'subscription',
        label: '구독·결제',
        description: '조직의 구독 상태와 결제 내역을 확인합니다.',
        action: '플랜 변경',
        search: '결제 번호 검색',
        columns: ['결제 번호', '플랜', '결제일', '금액', '상태'],
      },
    ],
  },
]
