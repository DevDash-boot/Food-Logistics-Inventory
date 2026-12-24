import { Navigate, Route, Routes } from 'react-router'
import RequireAuth from './auth/RequireAuth.jsx'
import Layout from './layouts/Layout.jsx'
import AssistantDemoPage from './components/assistant/AssistantDemoPage.jsx'
import ForbiddenPage from './pages/ForbiddenPage.jsx'
import BoardDetailPage from './pages/board/BoardDetailPage.jsx'
import BoardFormPage from './pages/board/BoardFormPage.jsx'
import BoardPage from './pages/board/BoardPage.jsx'
import DashboardPage from './pages/dashboard/DashboardPage.jsx'
import HubPage from './pages/hub/HubPage.jsx'
import LoginPage from './pages/LoginPage.jsx'
import NotFoundPage from './pages/NotFoundPage.jsx'
import OutboundCreatePage from './pages/outbound/OutboundCreatePage.jsx'
import OutboundDetailPage from './pages/outbound/OutboundDetailPage.jsx'
import OutboundPage from './pages/outbound/OutboundPage.jsx'
import PickingManagePage from './pages/outbound/PickingManagePage.jsx'

function App() {
  return (
    <Routes>
      <Route element={<Layout />}>
        {/* 로그인 없이 볼 수 있는 화면 */}
        <Route path="login" element={<LoginPage />} />

        {/* 메인 3D 화면. 로그인 전에는 시연 화면이고 로그인 후에도 메인이다 */}
        <Route index element={<HubPage />} />

        {/* 로그인해야 볼 수 있는 화면. 업무 화면은 여기 안에 추가한다 */}
        <Route element={<RequireAuth />}>
          <Route path="dashboard" element={<DashboardPage />} />
          <Route path="forbidden" element={<ForbiddenPage />} />
          {import.meta.env.DEV && <Route path="assistant-demo" element={<AssistantDemoPage />} />}


          {/* 출고관리(C) */}
          <Route path="outbound">
            <Route index element={<OutboundPage key="all" stage="all" />} />
            <Route path="allocation" element={<OutboundPage key="allocation" stage="allocation" />} />
            <Route path="picking" element={<OutboundPage key="picking" stage="picking" />} />
            <Route path="picking/manage" element={<PickingManagePage />} />
            <Route path="inspection" element={<OutboundPage key="inspection" stage="inspection" />} />
            <Route path="confirmation" element={<OutboundPage key="confirmation" stage="confirmation" />} />
            <Route path="new" element={<OutboundCreatePage />} />
            <Route path="orders/:id" element={<OutboundDetailPage />} />
          </Route>

          {/* 게시판(C) */}
          <Route path="board">
            <Route index element={<Navigate to="notices" replace />} />
            <Route path="notices" element={<BoardPage kind="notices" />} />
            <Route path="notices/new" element={<BoardFormPage kind="notices" />} />
            <Route path="notices/:id" element={<BoardDetailPage kind="notices" />} />
            <Route path="notices/:id/edit" element={<BoardFormPage kind="notices" />} />
            <Route path="handovers" element={<BoardPage kind="handovers" />} />
            <Route path="handovers/new" element={<BoardFormPage kind="handovers" />} />
            <Route path="handovers/:id" element={<BoardDetailPage kind="handovers" />} />
            <Route path="handovers/:id/edit" element={<BoardFormPage kind="handovers" />} />
          </Route>
        </Route>

        <Route path="*" element={<NotFoundPage />} />
      </Route>
    </Routes>
  )
}

export default App
