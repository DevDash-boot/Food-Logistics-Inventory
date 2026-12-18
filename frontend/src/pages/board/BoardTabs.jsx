import { NavLink } from 'react-router'

// 공지사항과 인수인계를 오가는 알약 모양 탭
function BoardTabs() {
  return (
    <nav className="bd-tabs" aria-label="게시판 종류">
      <NavLink to="/board/notices">공지사항</NavLink>
      <NavLink to="/board/handovers">인수인계</NavLink>
    </nav>
  )
}

export default BoardTabs
