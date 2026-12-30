import { Link, NavLink, useLocation } from 'react-router'
import { ROLE_LABELS } from '../auth/roleLabels.js'
import { useAuth } from '../auth/useAuth.js'
import { useSignOut } from '../auth/useSignOut.js'
import brandMark from '../assets/brand-mark.svg'
import Icon from './Icon.jsx'
import { findMenu, menusFor } from './menus.js'

// 왼쪽 메뉴. 좁은 화면과 메인 화면에서는 여닫는 서랍이 된다
function Sidebar({ open, onClose }) {
  const { user } = useAuth()
  const signOut = useSignOut()
  const { pathname } = useLocation()
  const current = findMenu(pathname)
  const roles = (user.roleCodes ?? []).map((code) => ROLE_LABELS[code] ?? code)

  return (
    <aside id="app-sidebar" className={`sidebar ${open ? 'is-open' : ''}`}>
      <div className="sidebar-head">
        <Link to="/" className="brand" title="메인 화면으로">
          <img src={brandMark} alt="" className="brand-mark" />
          <span>
            <b>Food Logistics WMS</b>
            <small>{user.organizationName}</small>
          </span>
        </Link>
        <button type="button" className="icon-btn sidebar-close" aria-label="메뉴 닫기" onClick={onClose}>
          <Icon name="close" />
        </button>
      </div>

      <nav className="sidebar-nav" aria-label="주 메뉴">
        {menusFor(user).map((menu, index, menus) =>
          menu.to ? (
            <div key={menu.label} className={['sidebar-item', menu.to === current?.to && 'is-current',
              index > 0 && menu.group !== menus[index - 1].group && 'sidebar-group'].filter(Boolean).join(' ')}>
              <NavLink to={menu.to} className="sidebar-link">
                <Icon name={menu.icon} />
                {menu.label}
              </NavLink>
              {menu.items && (
                <div className="sidebar-sub">
                  {menu.items.map((item) => (
                    <NavLink key={item.to} to={item.to} end={item.end}>
                      {item.label}
                    </NavLink>
                  ))}
                </div>
              )}
            </div>
          ) : (
            <span key={menu.label} className="sidebar-link is-disabled">
              <Icon name={menu.icon} />
              {menu.label}
              <small>준비 중</small>
            </span>
          ),
        )}
      </nav>

      <div className="sidebar-user">
        <span>
          <b>{user.name}</b>
          <small>{roles.join(', ')}</small>
        </span>
        <Link to="/me" className="account-icon" aria-label="내 정보" title="내 정보" onClick={onClose}>
          <Icon name="user" />
        </Link>
        <button type="button" className="logout-btn" onClick={signOut}>
          로그아웃
        </button>
      </div>
    </aside>
  )
}

export default Sidebar
