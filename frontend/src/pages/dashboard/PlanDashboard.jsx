// 평면도 시안: 청사진 위에 출고 단계를 창고 구역으로 그린다. 건수만큼 팔레트가 놓인다.
import { Link } from 'react-router'
import { useAuth } from '../../auth/useAuth.js'
import { STATUS_LABELS } from '../outbound/status.js'
import { FLOW, today } from './flow.js'
import './dashboard-variants.css'

function PlanDashboard({ data }) {
  const { user } = useAuth()
  const { summary, pinned, open, failed, counts, sum } = data

  return (
    <div className="pl">
      <header className="pl-head">
        <h1>{user.organizationName} 출고 동선도</h1>
        <p>
          {today()} 오늘 출고 예정 <b>{summary ? summary.todayScheduled : '-'}</b>건
        </p>
      </header>
      {failed.length > 0 && (
        <p className="pl-warn" role="alert">
          {failed.join(', ')}을(를) 불러오지 못했습니다.
        </p>
      )}

      <div className="pl-main">
        <div className="pl-plan" role="group" aria-label="출고 단계별 구역">
          {FLOW.map(([code, to], index) => {
            const n = counts[code] ?? 0
            return (
              <Link key={code} to={to} className="pl-room" data-empty={n === 0}>
                <h2>
                  {index + 1}. {STATUS_LABELS[code]}
                </h2>
                <b>{n}</b>
                <span className="pl-pallets" aria-hidden="true">
                  {Array.from({ length: Math.min(n, 18) }, (_, i) => (
                    <i key={i} />
                  ))}
                </span>
              </Link>
            )
          })}
          <div className="pl-gate" aria-hidden="true">
            출고 도크
          </div>
        </div>

        <aside className="pl-side">
          <section>
            <h2>내가 챙길 일</h2>
            <dl>
              <dt>FEFO 할당 대기</dt>
              <dd>{summary ? sum('REQUESTED', 'WAITING_STOCK') : '-'}</dd>
              <dt>피킹할 출고</dt>
              <dd>{summary ? sum('ALLOCATED', 'PICKING') : '-'}</dd>
              <dt>출고 검수 대기</dt>
              <dd>{summary ? sum('INSPECTING') : '-'}</dd>
              <dt>처리 중인 인수인계</dt>
              <dd>{open ? open.totalElements : '-'}</dd>
            </dl>
          </section>
          <section>
            <h2>재고 위험 현황</h2>
            <p className="pl-dash">대시보드 요약 API가 준비되면 이 칸에 표시합니다.</p>
          </section>
          <section>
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
        </aside>
      </div>
    </div>
  )
}

export default PlanDashboard
