import { Link, Outlet, useLocation } from 'react-router'
import ErrorBoundary from '../components/ErrorBoundary.jsx'
import AssistantPanel from '../components/assistant/AssistantPanel.jsx'
import { useAuth } from '../auth/useAuth.js'

function Layout() {
  const { user, isLoggedIn, logout } = useAuth()
  const location = useLocation()

  return (
    <>
      <header>
        <Link to="/">Food Logistics WMS</Link>
        {isLoggedIn && (
          <div className="header-user">
            <span>{user.name}님</span>
            <button type="button" onClick={logout}>
              로그아웃
            </button>
          </div>
        )}
      </header>
      <main>
        {/* 주소가 바뀌면 오류 상태를 풀어 다른 화면으로 이동할 수 있게 한다 */}
        <ErrorBoundary key={location.pathname}>
          <Outlet />
        </ErrorBoundary>
        {isLoggedIn && <AssistantPanel key={`assistant-${location.pathname}`} />}
      </main>
    </>
  )
}

export default Layout
