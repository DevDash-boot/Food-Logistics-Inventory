import { Link, NavLink, Outlet } from 'react-router'
import { menuGroups } from '../config/pages.js'

const linkClass = ({ isActive }) => (isActive ? 'menu-active' : undefined)

// 넓은 화면은 왼쪽 메뉴 고정, 좁은 화면은 메뉴 버튼으로 여닫는다.
function Layout() {
  const closeMenu = () => {
    document.getElementById('side-menu').checked = false
  }

  return (
    <div className="drawer lg:drawer-open">
      <input id="side-menu" type="checkbox" className="drawer-toggle" />

      <div className="drawer-content flex min-h-screen flex-col bg-base-200">
        <header className="navbar gap-2 border-b border-base-300 bg-base-100 px-4">
          <label htmlFor="side-menu" className="btn btn-ghost btn-sm lg:hidden">
            메뉴
          </label>
          <div className="ml-auto">
            <Link to="/login" className="btn btn-outline btn-sm">
              로그인
            </Link>
          </div>
        </header>
        <main className="w-full flex-1 p-4 lg:p-8">
          <Outlet />
        </main>
      </div>

      <div className="drawer-side">
        <label htmlFor="side-menu" aria-label="메뉴 닫기" className="drawer-overlay" />
        <nav className="min-h-full w-60 bg-neutral text-neutral-content">
          <Link to="/" onClick={closeMenu} className="block px-5 py-4 text-lg font-bold">
            Food Logistics WMS
          </Link>
          <ul className="menu w-full px-3">
            <li>
              <NavLink to="/" end onClick={closeMenu} className={linkClass}>
                대시보드
              </NavLink>
            </li>
            {menuGroups.map((group) => (
              <li key={group.title}>
                <h2 className="menu-title text-neutral-content/60">{group.title}</h2>
                <ul>
                  {group.items.map((item) => (
                    <li key={item.path}>
                      <NavLink to={`/${item.path}`} end onClick={closeMenu} className={linkClass}>
                        {item.label}
                      </NavLink>
                    </li>
                  ))}
                </ul>
              </li>
            ))}
          </ul>
        </nav>
      </div>
    </div>
  )
}

export default Layout
