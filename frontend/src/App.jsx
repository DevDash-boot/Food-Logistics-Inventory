import { Navigate, Route, Routes } from 'react-router'
import RequireAuth from './auth/RequireAuth.jsx'
import RequireRole from './auth/RequireRole.jsx'
import { ADMIN, INBOUND_WORKERS, OUTBOUND_WORKERS } from './auth/roles.js'
import InboundDetailPage from './pages/inbound/InboundDetailPage.jsx'
import OrderForm from './pages/inbound/OrderForm.jsx'
import Layout from './layouts/Layout.jsx'
import AssistantDemoPage from './components/assistant/AssistantDemoPage.jsx'
import ForbiddenPage from './pages/ForbiddenPage.jsx'
import BoardDetailPage from './pages/board/BoardDetailPage.jsx'
import BoardFormPage from './pages/board/BoardFormPage.jsx'
import BoardPage from './pages/board/BoardPage.jsx'
import DashboardPage from './pages/dashboard/DashboardPage.jsx'
import HubPage from './pages/hub/HubPage.jsx'
import InventoryPage from './pages/inventory/InventoryPage.jsx'
import Products from './pages/inventory/Products.jsx'
import Masters from './pages/inventory/Masters.jsx'
import Locations from './pages/inventory/Locations.jsx'
import Movements from './pages/inventory/Movements.jsx'
import Stocktakes from './pages/inventory/Stocktakes.jsx'
import Transactions from './pages/inventory/Transactions.jsx'
import Disposals from './pages/inventory/Disposals.jsx'
import InboundPage from './pages/inbound/InboundPage.jsx'
import QuarantinePage from './pages/inbound/QuarantinePage.jsx'
import PutawayPage from './pages/inbound/PutawayPage.jsx'
import PutawayDetailPage from './pages/inbound/PutawayDetailPage.jsx'
import LoginPage from './pages/LoginPage.jsx'
import AccountCreatePage from './pages/account/AccountCreatePage.jsx'
import MyAccountPage from './pages/account/MyAccountPage.jsx'
import UserManagementPage from './pages/account/UserManagementPage.jsx'
import AuditLogPage from './pages/account/AuditLogPage.jsx'
import NotFoundPage from './pages/NotFoundPage.jsx'
import CustomerPage from './pages/outbound/CustomerPage.jsx'
import OutboundCreatePage from './pages/outbound/OutboundCreatePage.jsx'
import OutboundDetailPage from './pages/outbound/OutboundDetailPage.jsx'
import OutboundPage from './pages/outbound/OutboundPage.jsx'
import OutboundStatementPage from './pages/outbound/OutboundStatementPage.jsx'
import PickingManagePage from './pages/outbound/PickingManagePage.jsx'
import RecallPage from './pages/outbound/RecallPage.jsx'
import ReturnQualityPage from './pages/returnquality/ReturnQualityPage.jsx'
import SubscriptionPage from './pages/subscription/SubscriptionPage.jsx'

function App() {
  return (
    <Routes>
      <Route element={<Layout />}>
        {/* 로그인 없이 볼 수 있는 화면 */}
        <Route path="login" element={<LoginPage />} />
        <Route path="signup" element={<AccountCreatePage signup />} />

        {/* 메인 3D 화면. 로그인 전에는 시연 화면이고 로그인 후에도 메인이다 */}
        <Route index element={<HubPage />} />

        {/* 로그인해야 볼 수 있는 화면. 업무 화면은 여기 안에 추가한다 */}
        <Route element={<RequireAuth />}>
          <Route path="dashboard" element={<DashboardPage />} />
          <Route path="me" element={<MyAccountPage />} />
          <Route element={<RequireRole roles={ADMIN} />}>
            <Route path="users" element={<UserManagementPage />} />
            <Route path="users/new" element={<AccountCreatePage />} />
            <Route path="users/audit-logs" element={<AuditLogPage />} />
          </Route>
          <Route path="forbidden" element={<ForbiddenPage />} />
          {import.meta.env.DEV && <Route path="assistant-demo" element={<AssistantDemoPage />} />}

          {/* 입고관리(A) */}
          <Route path="inbound" element={<InboundPage />} />
          <Route path="inbound/inspection" element={<InboundPage key="inspection" inspection />} />
          <Route path="inbound/quality-holds" element={<QuarantinePage key="holds" />} />
          <Route path="inbound/putaway" element={<PutawayPage />} />
          <Route path="inbound/putaway/:taskId" element={<PutawayDetailPage />} />
          <Route path="inbound/return-to-supplier" element={<QuarantinePage key="returns" history />} />
          <Route path="inbound/:id" element={<InboundDetailPage />} />
          <Route element={<RequireRole roles={INBOUND_WORKERS} />}>
            <Route path="inbound/inspection/:id" element={<InboundDetailPage inspection />} />
            <Route path="inbound/new" element={<OrderForm />} />
          </Route>

          {/* 반품·품질, 구독·결제(D) */}
          <Route path="returns" element={<ReturnQualityPage />} />
          <Route path="subscription" element={<SubscriptionPage />} />

          {/* 재고·창고(B) */}
          <Route path="inventory">
            <Route index element={<InventoryPage />} />
            <Route path="products" element={<Products />} />
            <Route path="suppliers" element={<Masters key="supplier" />} />
            <Route path="warehouses" element={<Masters key="warehouse" warehouse />} />
            <Route path="locations" element={<Locations />} />
            <Route path="movements" element={<Movements />} />
            <Route path="stocktakes" element={<Stocktakes />} />
            <Route path="disposals" element={<Disposals />} />
            <Route path="transactions" element={<Transactions />} />
          </Route>

          {/* 출고관리(C) */}
          <Route path="outbound">
            <Route index element={<OutboundPage key="all" stage="all" />} />
            <Route path="allocation" element={<OutboundPage key="allocation" stage="allocation" />} />
            <Route path="picking" element={<OutboundPage key="picking" stage="picking" />} />
            <Route path="inspection" element={<OutboundPage key="inspection" stage="inspection" />} />
            <Route path="confirmation" element={<OutboundPage key="confirmation" stage="confirmation" />} />
            <Route path="customers" element={<CustomerPage />} />
            <Route path="recalls" element={<RecallPage />} />
            <Route path="orders/:id" element={<OutboundDetailPage />} />
            <Route path="orders/:id/statement" element={<OutboundStatementPage />} />
            <Route element={<RequireRole roles={OUTBOUND_WORKERS} />}>
              <Route path="new" element={<OutboundCreatePage />} />
              <Route path="picking/manage" element={<PickingManagePage />} />
            </Route>
          </Route>

          {/* 게시판(C) */}
          <Route path="board">
            <Route index element={<Navigate to="notices" replace />} />
            <Route path="notices" element={<BoardPage kind="notices" />} />
            <Route path="notices/:id" element={<BoardDetailPage kind="notices" />} />
            <Route element={<RequireRole roles={ADMIN} />}>
              <Route path="notices/new" element={<BoardFormPage kind="notices" />} />
              <Route path="notices/:id/edit" element={<BoardFormPage kind="notices" />} />
            </Route>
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
