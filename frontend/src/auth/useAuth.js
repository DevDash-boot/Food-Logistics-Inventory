import { useContext } from 'react'
import { AuthContext } from './authContext.js'

// 사용 예: const { user, isLoggedIn, signIn, logout } = useAuth()
export function useAuth() {
  const value = useContext(AuthContext)
  if (!value) {
    throw new Error('useAuth는 AuthProvider 안에서만 쓸 수 있습니다.')
  }
  return value
}
