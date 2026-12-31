import { ADMIN, INBOUND_WORKERS, OUTBOUND_WORKERS, hasRole } from '../auth/roles.js'

// 주 메뉴. 화면을 만든 파트가 자기 항목에 to(주소)와 items(하위 메뉴)를 채운다. to가 없으면 준비 중으로 보인다.
// group이 바뀌는 곳에는 사이드바에 구분선을 긋는다.
// roles를 적은 항목은 그 권한이 있는 사람에게만 보인다.
export const MENUS = [
  { label: '대시보드', icon: 'dashboard', to: '/dashboard' },
  {
    label: '재고·창고',
    icon: 'inventory',
    to: '/inventory',
    items: [
      { to: '/inventory', label: '재고 현황', end: true },
      { to: '/inventory/movements', label: '재고 이동' },
      { to: '/inventory/stocktakes', label: '재고 실사' },
      { to: '/inventory/disposals', label: '만료 재고 폐기' },
      { to: '/inventory/transactions', label: '재고 거래 이력' },
      { to: '/inventory/products', label: '상품 관리' },
      { to: '/inventory/suppliers', label: '거래처 관리' },
      { to: '/inventory/warehouses', label: '창고 관리' },
      { to: '/inventory/locations', label: '보관 위치' },
    ],
  },
  {
    label: '입고관리',
    icon: 'inbound',
    to: '/inbound',
    items: [
      { to: '/inbound', label: '입고 요청 목록', end: true },
      { to: '/inbound/new', label: '입고 요청 등록', roles: INBOUND_WORKERS },
      { to: '/inbound/inspection', label: '입고 검수' },
      { to: '/inbound/putaway', label: '적치 작업' },
      { to: '/inbound/quality-holds', label: '격리 재고' },
      { to: '/inbound/return-to-supplier', label: '반송 이력' },
    ],
  },
  {
    label: '출고관리',
    icon: 'outbound',
    to: '/outbound',
    items: [
      { to: '/outbound', label: '출고 요청', end: true },
      { to: '/outbound/allocation', label: 'FEFO 할당', roles: OUTBOUND_WORKERS },
      { to: '/outbound/picking', label: '피킹', roles: OUTBOUND_WORKERS, end: true },
      { to: '/outbound/picking/manage', label: '피킹 관리', roles: OUTBOUND_WORKERS },
      { to: '/outbound/inspection', label: '출고 검수', roles: OUTBOUND_WORKERS },
      { to: '/outbound/confirmation', label: '출고 확정', roles: OUTBOUND_WORKERS },
      { to: '/outbound/customers', label: '출고처' },
      { to: '/outbound/recalls', label: 'LOT 리콜·추적' },
    ],
  },
  { label: '반품·품질', icon: 'returns', to: '/returns' },
  {
    label: '게시판',
    group: 'community',
    icon: 'board',
    to: '/board',
    items: [
      { to: '/board/notices', label: '공지사항' },
      { to: '/board/handovers', label: '인수인계' },
    ],
  },
  {
    label: '사용자 관리',
    group: 'admin',
    icon: 'users',
    roles: ADMIN,
    to: '/users',
    items: [
      { to: '/users', label: '사용자 목록', end: true },
      { to: '/users/new', label: '직원 계정 생성' },
      { to: '/users/audit-logs', label: '감사 로그' },
    ],
  },
  { label: '구독·결제', icon: 'billing', to: '/subscription', group: 'admin' },
]

// 이 사용자에게 보여 줄 메뉴
export const menusFor = (user) =>
  MENUS.filter((menu) => hasRole(user, menu.roles)).map((menu) => ({
    ...menu,
    items: menu.items?.filter((item) => hasRole(user, item.roles)),
  }))

// 지금 주소가 속한 메뉴
export const findMenu = (pathname) =>
  MENUS.find((menu) => menu.to && (pathname === menu.to || pathname.startsWith(`${menu.to}/`)))
