import { startTransition } from 'react'
import { useNavigate } from 'react-router'
import { useAuth } from './useAuth.js'

// 로그아웃 버튼용. 로그인 전 소개 화면으로 간다.
// 만료로 끊긴 경우는 logout만 불려 로그인 화면으로 가고, 다시 로그인하면 하던 화면으로 돌아온다.
export function useSignOut() {
  const { logout } = useAuth()
  const navigate = useNavigate()

  // 이동과 로그아웃을 한 번에 반영해야 로그인 화면을 거치지 않는다
  return () =>
    startTransition(() => {
      navigate('/')
      logout()
    })
}
