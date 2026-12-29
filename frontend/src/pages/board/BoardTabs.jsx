import { NavLink } from 'react-router'
import { useAuth } from '../../auth/useAuth.js'

// 공지사항과 인수인계를 오가는 알약 모양 탭
function BoardTabs({ create = false }) {
  const { user } = useAuth()
  // 작성 화면 탭. 공지 작성은 조직 관리자만
  const suffix = create ? '/new' : ''
  const showNotices = !create || (user.roleCodes ?? []).includes('ORG_ADMIN')
  return (
    <nav className="bd-tabs" aria-label="게시판 종류">
      {showNotices && <NavLink to={`/board/notices${suffix}`}>공지사항{create && ' 작성'}</NavLink>}
      <NavLink to={`/board/handovers${suffix}`}>인수인계{create && ' 작성'}</NavLink>
    </nav>
  )
}

export default BoardTabs
