import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import { fetchMe } from '../../api/auth.js'
import { errorMessage } from '../../api/client.js'
import { ROLE_LABELS } from '../../auth/roleLabels.js'
import { ADMIN, hasRole } from '../../auth/roles.js'
import { useSignOut } from '../../auth/useSignOut.js'
import { ErrorText, Loading } from '../../components/PageState.jsx'
import { menusFor } from '../../layouts/menus.js'
import './account.css'

export default function MyAccountPage() {
  const signOut = useSignOut()
  const [profile, setProfile] = useState(null)
  const [error, setError] = useState('')
  const [version, setVersion] = useState(0)

  useEffect(() => {
    let ignore = false
    fetchMe().then(
      (data) => { if (!ignore) setProfile(data) },
      (e) => { if (!ignore) setError(errorMessage(e)) },
    )
    return () => { ignore = true }
  }, [version])

  if (error) {
    return (
      <div className="account">
        <h1>내 정보</h1>
        <ErrorText onRetry={() => {
          setError('')
          setVersion(version + 1)
        }}>{error}</ErrorText>
      </div>
    )
  }

  const roles = (profile?.roleCodes ?? []).map((code) => ROLE_LABELS[code] ?? code)

  return (
    <div className="account">
      {!profile ? <Loading /> : (
        <section className="account-panel account-profile">
          <header className="account-profile-top">
            <h1>내 정보</h1>
            <span className="badge" data-tone="ok">계정 활성</span>
          </header>

          <div className="account-who">
            <span className="account-avatar" aria-hidden="true">{profile.name.slice(0, 1)}</span>
            <div>
              <b>{profile.name}</b>
              <small>{profile.loginId}</small>
              <span className="account-tags">
                {roles.map((role) => <span className="badge" data-tone="info" key={role}>{role}</span>)}
              </span>
            </div>
          </div>

          <h2>기본 정보</h2>
          <dl>
            <div><dt>아이디</dt><dd>{profile.loginId}</dd></div>
            <div><dt>소속 조직</dt><dd>{profile.organizationName}</dd></div>
            <div><dt>담당 역할</dt><dd>{roles.join(', ')}</dd></div>
            <div><dt>계정 상태</dt><dd className="account-ok">정상 이용 중</dd></div>
          </dl>

          <h2>권한 안내</h2>
          <p>이 계정으로 열 수 있는 주요 메뉴입니다.</p>
          <ul className="account-menus">
            {menusFor(profile).filter((menu) => menu.to).map((menu) => (
              <li key={menu.to}><Link to={menu.to}>{menu.label}</Link></li>
            ))}
          </ul>

          {hasRole(profile, ADMIN) && (
            <>
              <h2>조직 관리</h2>
              <Link to="/users" className="account-row">
                <span><b>조직 사용자 관리</b><small>조직 구성원 및 권한 관리</small></span>
                <span aria-hidden="true">›</span>
              </Link>
            </>
          )}

          <div className="account-logout">
            <button type="button" onClick={signOut}>로그아웃</button>
          </div>
        </section>
      )}
    </div>
  )
}
