import { useCallback, useEffect, useMemo, useState } from 'react'
import { fetchMe, login, logout as endSession } from '../api/auth.js'
import { setUnauthorizedHandler } from '../api/client.js'
import { getStoredUser, setStoredUser } from '../api/session.js'
import { AuthContext } from './authContext.js'

function AuthProvider({ children }) {
  // 새로 고침해도 로그인이 유지되도록 저장된 사용자로 시작한다.
  const [user, setUser] = useState(getStoredUser)

  const logout = useCallback(() => {
    endSession()
    setUser(null)
  }, [])

  const signIn = useCallback(async (loginId, password) => {
    const me = await login(loginId, password)
    setUser(me)
    return me
  }, [])

  // API가 401을 돌려주면(토큰 만료 등) 로그인 정보를 지운다. 그러면 보호된 화면이 로그인 화면으로 보낸다.
  useEffect(() => {
    setUnauthorizedHandler(logout)
    return () => setUnauthorizedHandler(null)
  }, [logout])

  // 저장된 토큰이 아직 유효한지 한 번 확인하고, 이름·권한이 바뀌었으면 갱신한다.
  // 만료되었으면 위의 401 처리로 로그아웃된다.
  useEffect(() => {
    if (!getStoredUser()) {
      return
    }
    fetchMe()
      .then((me) => {
        setStoredUser(me)
        setUser(me)
      })
      .catch(() => {})
  }, [])

  const value = useMemo(
    () => ({ user, isLoggedIn: user !== null, signIn, logout }),
    [user, signIn, logout],
  )

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}

export default AuthProvider
