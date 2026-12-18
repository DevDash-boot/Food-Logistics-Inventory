import { Outlet, useLocation } from 'react-router'
import ErrorBoundary from '../components/ErrorBoundary.jsx'
import AssistantPanel from '../components/assistant/AssistantPanel.jsx'
import { useAuth } from '../auth/useAuth.js'
import Footer from './Footer.jsx'
import Header from './Header.jsx'

function Layout() {
  const { isLoggedIn } = useAuth()
  const location = useLocation()

  return (
    <div className="app">
      <Header />
      <main>
        {/* 주소가 바뀌면 오류 상태를 풀어 다른 화면으로 이동할 수 있게 한다 */}
        <ErrorBoundary key={location.pathname}>
          <Outlet />
        </ErrorBoundary>
        {isLoggedIn && <AssistantPanel key={`assistant-${location.pathname}`} />}
      </main>
      <Footer />
    </div>
  )
}

export default Layout
