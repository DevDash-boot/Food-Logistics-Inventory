import { Navigate, Outlet, useLocation } from 'react-router'
import { useAuth } from './useAuth.js'

// 로그인한 사람만 아래 화면을 볼 수 있게 감싼다. 아니면 로그인 화면으로 보내고,
// 로그인하면 원래 가려던 주소로 돌아오도록 현재 위치를 함께 넘긴다.
function RequireAuth() {
  const { isLoggedIn } = useAuth()
  const location = useLocation()

  if (!isLoggedIn) {
    return <Navigate to="/login" replace state={{ from: location }} />
  }
  return <Outlet />
}

export default RequireAuth
