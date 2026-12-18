// 대시보드: 전체 현황(출고 흐름), 재고 위험 현황, 업무 요약
import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import { fetchHandovers, fetchPinnedNotices } from '../../api/board.js'
import { fetchSummary } from '../../api/outbound.js'
import { useAuth } from '../../auth/useAuth.js'
import { STATUS_LABELS } from '../outbound/status.js'
import './dashboard.css'

// 출고 흐름 순서와 각 상태를 처리하는 화면 주소
const FLOW = [
  ['REQUESTED', '/outbound/allocation'],
  ['WAITING_STOCK', '/outbound/allocation'],
  ['ALLOCATED', '/outbound/picking'],
  ['PICKING', '/outbound/picking'],
  ['INSPECTING', '/outbound/inspection'],
  ['SHIPPED', '/outbound'],
]

const today = () =>
  new Date().toLocaleDateString('ko-KR', { month: 'long', day: 'numeric', weekday: 'long' })

function DashboardPage() {
  const { user } = useAuth()
  const [summary, setSummary] = useState(null)
  const [pinned, setPinned] = useState([])
  const [open, setOpen] = useState(null)
  const [failed, setFailed] = useState([])

  useEffect(() => {
    // 한 영역이 실패해도 나머지는 보여 준다.
    Promise.allSettled([
      fetchSummary(),
      fetchPinnedNotices(),
      fetchHandovers({ status: 'OPEN', size: 5, sort: 'id,desc' }),
    ]).then(([outbound, notices, handovers]) => {
      const failures = []
      if (outbound.status === 'fulfilled') setSummary(outbound.value)
      else failures.push('출고 현황')
      if (notices.status === 'fulfilled') setPinned(notices.value)
      else failures.push('공지')
      if (handovers.status === 'fulfilled') setOpen(handovers.value)
      else failures.push('인수인계')
      setFailed(failures)
    })
  }, [])

  const counts = summary?.statusCounts ?? {}
  const sum = (...codes) => codes.reduce((total, code) => total + (counts[code] ?? 0), 0)

  return (
    <div className="db">
      <h1 className="db-hello">{user.name}님, 오늘 현황입니다</h1>
      <p className="db-sub">
        {user.organizationName} {today()}
      </p>

      {failed.length > 0 && (
        <p className="db-error" role="alert">
          {failed.join(', ')}을(를) 불러오지 못했습니다. 새로 고침해 다시 시도해 주세요.
        </p>
      )}

      <section className="db-panel" aria-label="전체 현황">
        <h2>
          출고 흐름
          {summary && <span>오늘 출고 예정 {summary.todayScheduled}건</span>}
        </h2>
        {summary ? (
          <ol className="db-belt">
            {FLOW.map(([code, to]) => (
              <li key={code} data-zero={!counts[code]} style={{ flexGrow: counts[code] ?? 0 }}>
                <Link to={to}>
                  <b>{counts[code] ?? 0}</b>
                  <span>{STATUS_LABELS[code]}</span>
                </Link>
              </li>
            ))}
          </ol>
        ) : (
          <p className="db-note">불러오는 중...</p>
        )}
      </section>

      <div className="db-grid">
        <section className="db-panel" aria-label="재고 위험 현황">
          <h2>재고 위험 현황</h2>
          <div className="db-pending">
            <p className="db-note">
              유통기한 임박·만료 LOT와 부족 재고는 대시보드 요약 API(/api/dashboard/summary)가 준비되면 이곳에 표시합니다.
            </p>
          </div>
        </section>

        <section className="db-panel" aria-label="업무 요약">
          <h2>내가 챙길 일</h2>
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
        </section>

        <section className="db-panel" aria-label="공지와 인수인계">
          <h2>
            공지와 인수인계
            <Link to="/board/notices">게시판 열기</Link>
          </h2>
          {pinned.length === 0 && (!open || open.content.length === 0) ? (
            <p className="db-note">고정 공지와 처리 중인 인수인계가 없습니다.</p>
          ) : (
            <ul className="db-list">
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
            </ul>
          )}
        </section>
      </div>
    </div>
  )
}

export default DashboardPage
