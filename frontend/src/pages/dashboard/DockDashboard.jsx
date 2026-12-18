// 하역장 시안: 출고 단계마다 도크 셔터가 있고, 건수만큼 셔터가 올라가 상자가 보인다.
import { Link } from 'react-router'
import { useAuth } from '../../auth/useAuth.js'
import { STATUS_LABELS } from '../outbound/status.js'
import { FLOW, today } from './flow.js'
import './dashboard.css'

function DockDashboard({ data }) {
  const { user } = useAuth()
  const { summary, pinned, open, failed, counts, sum, max } = data

  return (
    <div className="db">
      <header className="db-hero">
        <div className="db-hello">
          <h1>{user.name}님, 오늘 현황입니다</h1>
          <p>
            {user.organizationName} {today()}
          </p>
        </div>
        <div className="db-today">
          <b>{summary ? summary.todayScheduled : '-'}</b>
          <span>오늘 출고 예정</span>
        </div>
      </header>

      <section className="db-yard" aria-label="전체 현황">
        <h2>출고 하역장</h2>
        {summary ? (
          <ol className="db-docks">
            {FLOW.map(([code, to], index) => {
              const n = counts[code] ?? 0
              // 0건이면 셔터가 닫혀 있고, 건수가 많을수록 더 올라간다.
              const open = n === 0 ? 0 : 0.3 + 0.7 * (n / max)
              return (
                <li key={code} data-zero={n === 0} style={{ '--open': open }}>
                  <Link to={to} aria-label={`게이트 ${index + 1} ${STATUS_LABELS[code]} ${n}건`}>
                    <span className="db-door" aria-hidden="true">
                      {Array.from({ length: Math.min(n, 12) }, (_, i) => (
                        <i key={i} className="db-box" />
                      ))}
                      {n > 12 && <span className="db-more">+{n - 12}</span>}
                      <i className="db-shutter" />
                    </span>
                    <span className="db-gate">
                      <span>{STATUS_LABELS[code]}</span>
                      <b>{n}</b>
                    </span>
                  </Link>
                </li>
              )
            })}
          </ol>
        ) : (
          <p className="db-gate">불러오는 중...</p>
        )}
        <div className="db-floor" aria-hidden="true" />
      </section>

      {failed.length > 0 && (
        <p className="db-notice" role="alert">
          {failed.join(', ')}을(를) 불러오지 못했습니다. 새로 고침해 다시 시도해 주세요.
        </p>
      )}

      <div className="db-grid">
        <section className="db-sign" aria-label="재고 위험 현황">
          <h2>재고 위험 현황</h2>
          <div className="db-closed">
            <p>유통기한 임박·만료 LOT와 부족 재고는 대시보드 요약 API(/api/dashboard/summary)가 준비되면 표시합니다.</p>
          </div>
        </section>

        <section className="db-sign" aria-label="업무 요약">
          <h2>내가 챙길 일</h2>
          <div className="db-sign-body">
            <ul className="db-tasks">
              <li>
                <Link to="/outbound/allocation">
                  FEFO 할당 대기
                  <b>{summary ? sum('REQUESTED', 'WAITING_STOCK') : '-'}</b>
                </Link>
              </li>
              <li>
                <Link to="/outbound/picking">
                  피킹할 출고
                  <b>{summary ? sum('ALLOCATED', 'PICKING') : '-'}</b>
                </Link>
              </li>
              <li>
                <Link to="/outbound/inspection">
                  출고 검수 대기
                  <b>{summary ? sum('INSPECTING') : '-'}</b>
                </Link>
              </li>
              <li>
                <Link to="/board/handovers">
                  처리 중인 인수인계
                  <b>{open ? open.totalElements : '-'}</b>
                </Link>
              </li>
            </ul>
          </div>
        </section>

        <section className="db-sign" aria-label="공지와 인수인계">
          <h2>
            공지와 인수인계
            <Link to="/board/notices">게시판 열기</Link>
          </h2>
          <div className="db-sign-body">
            {pinned.length === 0 && (!open || open.content.length === 0) ? (
              <p className="db-note">고정 공지와 처리 중인 인수인계가 없습니다.</p>
            ) : (
              <ul className="db-list">
                {pinned.map((post) => (
                  <li key={`n${post.id}`}>
                    <Link to={`/board/notices/${post.id}`}>
                      <small>공지</small>
                      {post.title}
                    </Link>
                  </li>
                ))}
                {open?.content.map((post) => (
                  <li key={`h${post.id}`}>
                    <Link to={`/board/handovers/${post.id}`}>
                      <small>인수인계</small>
                      {post.title}
                    </Link>
                  </li>
                ))}
              </ul>
            )}
          </div>
        </section>
      </div>
    </div>
  )
}

export default DockDashboard
