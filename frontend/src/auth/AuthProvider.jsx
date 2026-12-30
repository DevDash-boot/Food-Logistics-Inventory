import { useCallback, useEffect, useMemo, useState } from 'react'
import { fetchMe, login, logout as endSession } from '../api/auth.js'
import { renewSession, setUnauthorizedHandler } from '../api/client.js'
import { getStoredUser, isSessionExpired, setStoredUser } from '../api/session.js'
import { AuthContext } from './authContext.js'

const ACTIVITY_EVENTS = ['pointerdown', 'keydown', 'wheel']

function AuthProvider({ children }) {
  // 새로 고침하거나 새 창을 열어도 로그인이 유지되도록 저장된 사용자로 시작한다.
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

  // 조작하면 로그인 시간을 갱신하고, 조작 없이 30분이 지나면 로그아웃한다.
  useEffect(() => {
    if (!user) {
      return
    }
    const options = { capture: true, passive: true }
    ACTIVITY_EVENTS.forEach((type) => window.addEventListener(type, renewSession, options))
    const timer = setInterval(() => {
      if (isSessionExpired()) {
        logout()
      }
    }, 10_000)
    return () => {
      ACTIVITY_EVENTS.forEach((type) => window.removeEventListener(type, renewSession, options))
      clearInterval(timer)
    }
  }, [user, logout])

  // 다른 창에서 로그인·로그아웃하면 이 창도 따라간다.
  useEffect(() => {
    const sync = (event) => {
      if (event.key === 'wms.user' || event.key === null) {
        setUser(getStoredUser())
      }
    }
    window.addEventListener('storage', sync)
    return () => window.removeEventListener('storage', sync)
  }, [])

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
