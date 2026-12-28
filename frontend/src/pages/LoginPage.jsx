import { useState } from 'react'
import { Link, Navigate, useLocation, useNavigate } from 'react-router'
import { errorMessage as messageOf } from '../api/client.js'
import { useAuth } from '../auth/useAuth.js'
import brandMark from '../assets/brand-mark.svg'

function LoginPage() {
  const { isLoggedIn, signIn } = useAuth()
  const navigate = useNavigate()
  const location = useLocation()
  const [loginId, setLoginId] = useState('')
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
    <div className="login">
      <section className="login-intro">
        <Link to="/" className="brand">
          <img src={brandMark} alt="" className="brand-mark" />
          <span>
            <b>Food Logistics WMS</b>
            <small>식품 물류센터 관리 시스템</small>
          </span>
        </Link>
        <div className="login-copy">
          <h2>입고부터 출고, 반품까지 하나의 기준으로.</h2>
          <p>LOT와 유통기한을 기준으로 재고를 관리하고, 기한이 빠른 상품부터 출고합니다.</p>
        </div>
      </section>
      <div className="login-form">
        <section className="auth-card">
          <h1>시스템 로그인</h1>
          <p>조직에서 받은 계정으로 로그인하세요.</p>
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
          <Link to="/" className="login-back">
            메인 화면으로
          </Link>
        </section>
      </div>
    </div>
  )
}

export default LoginPage
