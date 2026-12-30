import { Link, NavLink, useLocation } from 'react-router'
import { honorific } from '../auth/roleLabels.js'
import { useAuth } from '../auth/useAuth.js'
import { useSignOut } from '../auth/useSignOut.js'
import brandMark from '../assets/brand-mark.svg'
import Icon from './Icon.jsx'
import { findMenu, menusFor } from './menus.js'

// 상단 줄. 업무 화면은 현재 위치를, 메인 화면(isHub)은 가로 메뉴를 보여 준다
function Header({ isHub, menuOpen, onOpenMenu, toggleRef }) {
  const { user } = useAuth()
  const signOut = useSignOut()
  const { pathname } = useLocation()
  const current = findMenu(pathname)

  return (
    <header className="app-header">
      <button
        ref={toggleRef}
        type="button"
        className="icon-btn app-menu-toggle"
        aria-label="메뉴 열기"
        aria-expanded={menuOpen}
        aria-controls="app-sidebar"
        onClick={onOpenMenu}
      >
        <Icon name="menu" />
      </button>

      {isHub ? (
        <>
          <Link to="/" className="app-logo">
            <img src={brandMark} alt="" className="brand-mark" />
            Food Logistics WMS
          </Link>
          <nav className="app-nav" aria-label="주 메뉴">
            {menusFor(user).map((menu) =>
              menu.to ? (
                <div key={menu.label} className="app-nav-item">
                  <NavLink to={menu.to}>{menu.label}</NavLink>
                  {menu.items && (
                    <div className="app-nav-sub">
                      {menu.items.map((item) => (
                        <NavLink key={item.to} to={item.to} end={item.end}>
                          {item.label}
                        </NavLink>
                      ))}
                    </div>
                  )}
                </div>
              ) : (
                <span key={menu.label} className="is-disabled" title="준비 중">
                  {menu.label}
                </span>
              ),
            )}
          </nav>
          <div className="header-user">
            <span className="account-name">{honorific(user)}</span>
            <Link to="/me" className="account-icon" aria-label="내 정보" title="내 정보">
              <Icon name="user" />
            </Link>
            <button type="button" className="logout-btn" onClick={signOut}>
              로그아웃
            </button>
          </div>
        </>
      ) : (
        <p className="app-crumb">
          <Link to="/" className="app-crumb-home" title="메인 화면으로">
            <img src={brandMark} alt="" />
            <span>
              {user.organizationName.startsWith('FLoW') ? (
                <>
                  <em>FLoW</em>
                  {user.organizationName.slice(4)}
                </>
              ) : (
                user.organizationName
              )}
            </span>
          </Link>
          {current && <b>{current.label}</b>}
          {pathname === '/me' && <b>내 정보</b>}
        </p>
      )}
    </header>
  )
}

export default Header
