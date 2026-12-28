import { useState } from 'react'
import { Link, Navigate, useLocation, useNavigate } from 'react-router'
import { errorMessage as messageOf } from '../api/client.js'
import { useAuth } from '../auth/useAuth.js'
import AuthFrame from './account/AuthFrame.jsx'

function LoginPage() {
  const { isLoggedIn, signIn } = useAuth()
  const navigate = useNavigate()
  const location = useLocation()
  const [loginId, setLoginId] = useState(location.state?.registeredId ?? '')
  const [password, setPassword] = useState('')
  const [errorMessage, setErrorMessage] = useState('')
  const [submitting, setSubmitting] = useState(false)

  // 로그인 전에 가려던 주소가 있으면 그곳으로, 없으면 첫 화면으로 보낸다.
  const target = location.state?.from
  const from = target ? `${target.pathname}${target.search}${target.hash}` : '/'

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
      setErrorMessage(messageOf(error))
      setSubmitting(false)
    }
  }

  return (
    <AuthFrame title="시스템 로그인" description="조직에서 받은 계정으로 로그인하세요.">
      {location.state?.registeredId && <p role="status">조직 가입이 완료되었습니다. 관리자 계정으로 로그인하세요.</p>}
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
      <div className="account-links">
        <Link to="/signup" className="login-back">조직 가입</Link>
        <Link to="/" className="login-back">메인 화면으로</Link>
      </div>
    </AuthFrame>
  )
}

export default LoginPage
