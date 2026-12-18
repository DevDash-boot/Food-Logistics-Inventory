import { Route, Routes } from 'react-router'
import RequireAuth from './auth/RequireAuth.jsx'
import Layout from './layouts/Layout.jsx'
import AssistantDemoPage from './components/assistant/AssistantDemoPage.jsx'
import ForbiddenPage from './pages/ForbiddenPage.jsx'
import HomePage from './pages/HomePage.jsx'
import LoginPage from './pages/LoginPage.jsx'
import NotFoundPage from './pages/NotFoundPage.jsx'
import OutboundCreatePage from './pages/outbound/OutboundCreatePage.jsx'
import OutboundDetailPage from './pages/outbound/OutboundDetailPage.jsx'
import OutboundPage from './pages/outbound/OutboundPage.jsx'

function App() {
  return (
    <Routes>
      <Route element={<Layout />}>
        {/* 로그인 없이 볼 수 있는 화면 */}
        <Route path="login" element={<LoginPage />} />

        {/* 로그인해야 볼 수 있는 화면. 업무 화면은 여기 안에 추가한다 */}
        <Route element={<RequireAuth />}>
          <Route index element={<HomePage />} />
          <Route path="forbidden" element={<ForbiddenPage />} />
          {import.meta.env.DEV && <Route path="assistant-demo" element={<AssistantDemoPage />} />}

          {/* 출고관리(C) */}
          <Route path="outbound">
            <Route index element={<OutboundPage key="all" stage="all" />} />
            <Route path="allocation" element={<OutboundPage key="allocation" stage="allocation" />} />
            <Route path="picking" element={<OutboundPage key="picking" stage="picking" />} />
            <Route path="inspection" element={<OutboundPage key="inspection" stage="inspection" />} />
            <Route path="new" element={<OutboundCreatePage />} />
            <Route path="orders/:id" element={<OutboundDetailPage />} />
          </Route>
        </Route>

        <Route path="*" element={<NotFoundPage />} />
      </Route>
    </Routes>
  )
}

export default App
