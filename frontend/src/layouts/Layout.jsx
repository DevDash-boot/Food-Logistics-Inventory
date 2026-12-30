import { useEffect, useRef, useState } from 'react'
import { Outlet, useLocation } from 'react-router'
import ErrorBoundary from '../components/ErrorBoundary.jsx'
import AssistantPanel from '../components/assistant/AssistantPanel.jsx'
import { assistantEnabled } from '../components/assistant/assistantEnabled.js'
import { useAuth } from '../auth/useAuth.js'
import Footer from './Footer.jsx'
import Header from './Header.jsx'
import Sidebar from './Sidebar.jsx'

const SHOW_ASSISTANT = assistantEnabled(import.meta.env)

function Layout() {
  const { isLoggedIn } = useAuth()
  const location = useLocation()
  const isHub = location.pathname === '/'
  // 메뉴를 연 화면을 기억해, 다른 화면으로 이동하면 저절로 닫힌다
  const [openedAt, setOpenedAt] = useState(null)
  const menuOpen = openedAt === location.key
  const toggleRef = useRef(null)

  function closeMenu() {
    setOpenedAt(null)
    toggleRef.current?.focus()
  }

  useEffect(() => {
    if (!menuOpen) {
      return undefined
    }
    const onKeyDown = (event) => event.key === 'Escape' && closeMenu()
    document.addEventListener('keydown', onKeyDown)
    document.querySelector('.sidebar-close')?.focus()
    return () => document.removeEventListener('keydown', onKeyDown)
  }, [menuOpen])

  const kind = isHub ? 'app-hub' : isLoggedIn ? 'app-work' : 'app-plain'

  return (
    <div className={`app ${kind}`}>
      {isLoggedIn && (
        <>
          <Sidebar open={menuOpen} onClose={closeMenu} />
          {menuOpen && <div className="sidebar-backdrop" onClick={closeMenu} />}
        </>
      )}
      <div className="app-body">
        {isLoggedIn && (
          <Header
            isHub={isHub}
            menuOpen={menuOpen}
            onOpenMenu={() => setOpenedAt(location.key)}
            toggleRef={toggleRef}
          />
        )}
        <main>
          {/* 주소가 바뀌면 오류 상태를 풀어 다른 화면으로 이동할 수 있게 한다 */}
          <ErrorBoundary key={location.pathname}>
            <Outlet />
          </ErrorBoundary>
          {SHOW_ASSISTANT && isLoggedIn && <AssistantPanel key={`assistant-${location.pathname}`} />}
        </main>
        {!isHub && <Footer />}
      </div>
    </div>
  )
}

export default Layout
