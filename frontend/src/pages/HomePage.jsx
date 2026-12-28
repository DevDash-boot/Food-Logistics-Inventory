import { honorific, ROLE_LABELS } from '../auth/roleLabels.js'
import { useAuth } from '../auth/useAuth.js'

function HomePage() {
  const { user } = useAuth()
  const roles = (user.roleCodes ?? []).map((code) => ROLE_LABELS[code] ?? code)

  return (
    <>
      <h1>{honorific(user)}, 안녕하세요</h1>
      <dl className="profile">
        <dt>조직</dt>
        <dd>{user.organizationName}</dd>
        <dt>아이디</dt>
        <dd>{user.loginId}</dd>
        <dt>권한</dt>
        <dd>{roles.join(', ')}</dd>
      </dl>
    </>
  )
}

export default HomePage
