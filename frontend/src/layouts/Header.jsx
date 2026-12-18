import { Link, NavLink, useLocation } from 'react-router'
import { useAuth } from '../auth/useAuth.js'

// 상단 메뉴. 화면을 만든 파트가 자기 항목에 to(주소)와 items(하위 메뉴)를 채운다. to가 없으면 준비 중으로 보인다.
const MENUS = [
  { label: '대시보드', to: '/dashboard' },
  { label: '입고관리' },
  { label: '재고·창고' },
  {
    label: '출고관리',
    to: '/outbound',
    items: [
      { to: '/outbound', label: '출고 요청', end: true },
      { to: '/outbound/allocation', label: 'FEFO 할당' },
      { to: '/outbound/picking', label: '피킹' },
      { to: '/outbound/inspection', label: '출고 검수' },
      { to: '/outbound/confirmation', label: '출고 확정' },
    ],
  },
  { label: '반품·품질' },
  {
    label: '게시판',
    to: '/board',
    items: [
      { to: '/board/notices', label: '공지사항' },
      { to: '/board/handovers', label: '인수인계' },
    ],
  },
  { label: '구독·결제' },
  { label: '사용자 관리' },
]

function Header() {
  const { user, isLoggedIn, logout } = useAuth()
  const { pathname } = useLocation()
  // 지금 주소가 속한 영역의 하위 메뉴만 둘째 줄에 보여 준다.
  const current = MENUS.find(
    (menu) => menu.to && (pathname === menu.to || pathname.startsWith(`${menu.to}/`)),
  )

  return (
    <header className="app-header">
      <Link to="/" className="app-logo">
        Food Logistics WMS
      </Link>
      {isLoggedIn && (
        <>
          <nav className="app-nav" aria-label="주 메뉴">
            {MENUS.map((menu) =>
              menu.to ? (
                <NavLink key={menu.label} to={menu.to}>
                  {menu.label}
                </NavLink>
              ) : (
                <span key={menu.label} className="app-nav-disabled" title="준비 중">
                  {menu.label}
                </span>
              ),
            )}
          </nav>
          <div className="header-user">
            <span>{user.name}님</span>
            <button type="button" onClick={logout}>
              로그아웃
            </button>
          </div>
          {current?.items && (
            <nav className="app-subnav" aria-label={`${current.label} 하위 메뉴`}>
              {current.items.map((item) => (
                <NavLink key={item.to} to={item.to} end={item.end}>
                  {item.label}
                </NavLink>
              ))}
            </nav>
          )}
        </>
      )}
    </header>
  )
}

export default Header
