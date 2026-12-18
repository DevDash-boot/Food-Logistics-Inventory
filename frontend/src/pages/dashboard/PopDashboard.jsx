// 팝 시안: 두꺼운 검정 테두리와 원색 블록, 커다란 숫자.
import { Link } from 'react-router'
import { useAuth } from '../../auth/useAuth.js'
import { STATUS_LABELS } from '../outbound/status.js'
import { FLOW, today } from './flow.js'
import './dashboard-variants.css'

const COLORS = ['#ff5fa2', '#ffe14d', '#4d7cff', '#3ddc97', '#ff8a3d', '#b36bff']

function PopDashboard({ data }) {
  const { user } = useAuth()
  const { summary, pinned, open, failed, counts, sum } = data

  return (
    <div className="pp">
      <header className="pp-hero">
        <div className="pp-title">
          <h1>{user.name}님!</h1>
          <p>
            {user.organizationName} {today()}
          </p>
        </div>
        <div className="pp-today">
          <b>{summary ? summary.todayScheduled : '-'}</b>
          <span>오늘 나가는 출고</span>
        </div>
      </header>
      {failed.length > 0 && (
        <p className="pp-warn" role="alert">
          {failed.join(', ')}을(를) 불러오지 못했어요.
        </p>
      )}

      <div className="pp-tiles">
        {FLOW.map(([code, to], index) => (
          <Link key={code} to={to} className="pp-tile" style={{ '--bg': COLORS[index], '--tilt': `${index % 2 ? 1 : -1}deg` }}>
            <b>{counts[code] ?? 0}</b>
            <span>{STATUS_LABELS[code]}</span>
          </Link>
        ))}
      </div>

      <div className="pp-row">
        <section className="pp-box" style={{ '--bg': '#fff' }}>
          <h2>챙길 일</h2>
          <ul>
            <li>
              <Link to="/outbound/allocation">FEFO 할당 대기</Link>
              <b>{summary ? sum('REQUESTED', 'WAITING_STOCK') : '-'}</b>
            </li>
            <li>
              <Link to="/outbound/picking">피킹할 출고</Link>
              <b>{summary ? sum('ALLOCATED', 'PICKING') : '-'}</b>
            </li>
            <li>
              <Link to="/outbound/inspection">출고 검수 대기</Link>
              <b>{summary ? sum('INSPECTING') : '-'}</b>
            </li>
            <li>
              <Link to="/board/handovers">처리 중인 인수인계</Link>
              <b>{open ? open.totalElements : '-'}</b>
            </li>
          </ul>
        </section>
        <section className="pp-box" style={{ '--bg': '#ffe14d' }}>
          <h2>재고 위험 현황</h2>
          <p>임박·만료 LOT는 요약 API가 연결되면 여기에 크게 뜹니다.</p>
        </section>
        <section className="pp-box" style={{ '--bg': '#3ddc97' }}>
          <h2>공지와 인수인계</h2>
          <ul>
            {pinned.map((post) => (
              <li key={`n${post.id}`}>
                <Link to={`/board/notices/${post.id}`}>공지 {post.title}</Link>
              </li>
            ))}
            {open?.content.map((post) => (
              <li key={`h${post.id}`}>
                <Link to={`/board/handovers/${post.id}`}>인수인계 {post.title}</Link>
              </li>
            ))}
            {pinned.length === 0 && (!open || open.content.length === 0) && <li>없음</li>}
          </ul>
        </section>
      </div>
    </div>
  )
}

export default PopDashboard
