import { useState } from 'react'
import { Navigate, useLocation, useNavigate } from 'react-router'
import { useAuth } from '../auth/useAuth.js'

function LoginPage() {
  const { isLoggedIn, signIn } = useAuth()
  const navigate = useNavigate()
  const location = useLocation()
  const [loginId, setLoginId] = useState('')
  const [password, setPassword] = useState('')
  const [errorMessage, setErrorMessage] = useState('')
  const [submitting, setSubmitting] = useState(false)

  // 로그인 전에 가려던 주소가 있으면 그곳으로, 없으면 첫 화면으로 보낸다.
  const from = location.state?.from?.pathname ?? '/'

  if (isLoggedIn) {
    return <Navigate to={from} replace />
  }

  async function handleSubmit(event) {
    event.preventDefault()
    setErrorMessage('')
    setSubmitting(true)
    try {
      await signIn(loginId.trim(), password)
      navigate(from, { replace: true })
    } catch (error) {
      // 서버가 준 한글 메시지를 그대로 보여 준다. 분기가 필요하면 error.code로 한다.
      setErrorMessage(error.message)
      setSubmitting(false)
    }
  }

  return (
    <section className="auth-card">
      <h1>로그인</h1>
      <form onSubmit={handleSubmit}>
        <label htmlFor="loginId">아이디</label>
        <input
          id="loginId"
          name="loginId"
          value={loginId}
          onChange={(event) => setLoginId(event.target.value)}
          autoComplete="username"
          autoFocus
          required
        />
        <label htmlFor="password">비밀번호</label>
        <input
          id="password"
          name="password"
          type="password"
          value={password}
          onChange={(event) => setPassword(event.target.value)}
          autoComplete="current-password"
          required
        />
        {errorMessage && (
          <p className="form-error" role="alert">
            {errorMessage}
          </p>
        )}
        <button type="submit" disabled={submitting}>
          {submitting ? '로그인 중...' : '로그인'}
        </button>
      </form>
    </section>
  )
}

export default LoginPage
