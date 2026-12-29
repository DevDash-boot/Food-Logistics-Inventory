import { ErrorText } from '../../components/PageState.jsx'
import { useState } from 'react'
import { Link, Navigate, useNavigate } from 'react-router'
import { errorMessage } from '../../api/client.js'
import { createUser, signUp } from '../../api/users.js'
import { useAuth } from '../../auth/useAuth.js'
import AuthFrame from './AuthFrame.jsx'
import RoleFields from './RoleFields.jsx'
import { accountRequest } from './accountForm.js'
import { confirmDialog } from '../../components/feedback.js'

export default function AccountCreatePage({ signup = false }) {
  const { isLoggedIn, user } = useAuth()
  const navigate = useNavigate()
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  if (signup && isLoggedIn) return <Navigate to="/me" replace />

  async function submit(event) {
    event.preventDefault()
    if (busy) return
    setError('')
    try {
      const body = accountRequest(new FormData(event.currentTarget), signup)
      if (!signup && body.roleCodes.includes('ORG_ADMIN') &&
        !await confirmDialog(body.name + '님에게 조직 관리자 권한을 부여할까요?')) return
      setBusy(true)
      if (signup) {
        await signUp(body)
        navigate('/login', { replace: true, state: { registeredId: body.loginId } })
      } else {
        await createUser(body)
        navigate('/users', { replace: true, state: { createdId: body.loginId } })
      }
    } catch (e) {
      setBusy(false)
      setError(errorMessage(e))
    }
  }

  const form = (
    <form onSubmit={submit} aria-busy={busy}>
      {signup && <>
        <label htmlFor="organizationName">조직명</label>
        <input id="organizationName" name="organizationName" required autoComplete="organization" maxLength={255} disabled={busy} />
      </>}
      <label htmlFor="name">{signup ? '관리자 이름' : '직원 이름'}</label>
      <input id="name" name="name" required autoComplete={signup ? 'name' : 'off'} maxLength={255} disabled={busy} />
      <label htmlFor="loginId">아이디</label>
      <input id="loginId" name="loginId" required autoComplete={signup ? 'username' : 'off'} maxLength={255} disabled={busy} />
      <label htmlFor="password">비밀번호</label>
      <input id="password" name="password" type="password" autoComplete="new-password" minLength={8} maxLength={72}
        required disabled={busy} aria-describedby="passwordHint" />
      <small id="passwordHint">8~72자 · 공백 없이 영문, 숫자, 특수문자 사용 가능</small>
      <label htmlFor="confirmation">비밀번호 확인</label>
      <input id="confirmation" name="confirmation" type="password" autoComplete="new-password" required maxLength={72} disabled={busy} />
      {!signup && <RoleFields disabled={busy} />}
      <ErrorText>{error}</ErrorText>
      <button type="submit" disabled={busy}>{busy ? '처리 중…' : signup ? '조직 가입' : '직원 계정 생성'}</button>
    </form>
  )

  return signup ? (
    <AuthFrame title="조직 가입" description="새 조직과 첫 관리자 계정을 함께 만듭니다.">
      {form}
      <Link className="login-back" to="/login">이미 계정이 있다면 로그인</Link>
    </AuthFrame>
  ) : (
    <div className="account account-create">
      <Link to="/users">← 사용자 목록</Link>
      <section className="auth-card">
        <h1>직원 계정 생성</h1>
        <p>{user.organizationName} 소속 직원의 계정과 역할을 설정합니다.</p>
        {form}
      </section>
    </div>
  )
}
