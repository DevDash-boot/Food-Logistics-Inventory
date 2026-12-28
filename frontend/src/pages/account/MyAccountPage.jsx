import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import { fetchMe } from '../../api/auth.js'
import { errorMessage } from '../../api/client.js'
import { ADMIN, hasRole } from '../../auth/roles.js'
import { ROLE_LABELS } from '../../auth/roleLabels.js'
import './account.css'

export default function MyAccountPage() {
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

  return (
    <div className="account">
      <h1>내 정보</h1>
      {error ? <p role="alert" className="form-error">{error} <button onClick={() => {
        setError('')
        setVersion(version + 1)
      }}>다시 시도</button></p> : !profile ? <p role="status">내 정보를 불러오는 중입니다.</p> :
        <section className="account-panel account-profile">
          <h2>{profile.name}</h2>
          <dl>
            <dt>아이디</dt><dd>{profile.loginId}</dd>
            <dt>소속 조직</dt><dd>{profile.organizationName}</dd>
            <dt>담당 역할</dt><dd className="account-tags">
              {profile.roleCodes.map((role) => <span className="badge" data-tone="info" key={role}>{ROLE_LABELS[role] ?? role}</span>)}
            </dd>
          </dl>
          {hasRole(profile, ADMIN) && <Link to="/users">조직 사용자 관리 →</Link>}
        </section>}
    </div>
  )
}
