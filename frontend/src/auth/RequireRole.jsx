import { Navigate, Outlet } from 'react-router'
import { hasRole } from './roles.js'
import { useAuth } from './useAuth.js'

// 정해진 권한이 있는 사람만 아래 화면을 볼 수 있게 감싼다. RequireAuth 안에서 쓴다
function RequireRole({ roles }) {
  const { user } = useAuth()
  return hasRole(user, roles) ? <Outlet /> : <Navigate to="/forbidden" replace />
}

export default RequireRole
