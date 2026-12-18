// 관제탑 시안: 어두운 관제실에 단계별 컬러 게이지를 놓는다.
import { Link } from 'react-router'
import { useAuth } from '../../auth/useAuth.js'
import { STATUS_LABELS } from '../outbound/status.js'
import { FLOW, today } from './flow.js'
import './dashboard-variants.css'

const HUES = [200, 165, 130, 45, 330, 270]

function TowerDashboard({ data }) {
  const { user } = useAuth()
  const { summary, pinned, open, failed, counts, sum, max, total } = data

  return (
    <div className="tw">
      <header className="tw-head">
        <div>
          <h1>{user.name}님의 관제 화면</h1>
          <p>
            {user.organizationName} {today()}
          </p>
        </div>
        <div className="tw-kpi">
          <b>{summary ? summary.todayScheduled : '-'}</b>
          <span>오늘 출고 예정</span>
        </div>
        <div className="tw-kpi tw-kpi-2">
          <b>{summary ? total : '-'}</b>
          <span>진행 중인 출고 전체</span>
        </div>
      </header>
      {failed.length > 0 && (
        <p className="tw-warn" role="alert">
          {failed.join(', ')}을(를) 불러오지 못했습니다.
        </p>
      )}

      <div className="tw-rings">
        {FLOW.map(([code, to], index) => {
          const n = counts[code] ?? 0
          return (
            <Link
              key={code}
              to={to}
              className="tw-ring"
              style={{ '--p': `${(n / max) * 100}%`, '--hue': HUES[index] }}
              aria-label={`${STATUS_LABELS[code]} ${n}건`}
            >
              <span className="tw-donut">
                <b>{n}</b>
              </span>
              <span>{STATUS_LABELS[code]}</span>
            </Link>
          )
        })}
      </div>

      <div className="tw-cols">
        <section className="tw-card">
          <h2>내가 챙길 일</h2>
          <ul className="tw-tasks">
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
        <section className="tw-card">
          <h2>재고 위험 현황</h2>
          <p className="tw-off">신호 없음. 대시보드 요약 API가 연결되면 임박·만료 LOT를 여기에 띄웁니다.</p>
        </section>
        <section className="tw-card">
          <h2>최근 소식</h2>
          <ul className="tw-feed">
            {pinned.map((post) => (
              <li key={`n${post.id}`} style={{ '--hue': 45 }}>
                <Link to={`/board/notices/${post.id}`}>{post.title}</Link>
              </li>
            ))}
            {open?.content.map((post) => (
              <li key={`h${post.id}`} style={{ '--hue': 200 }}>
                <Link to={`/board/handovers/${post.id}`}>{post.title}</Link>
              </li>
            ))}
            {pinned.length === 0 && (!open || open.content.length === 0) && <li style={{ '--hue': 0 }}>새 소식이 없습니다.</li>}
          </ul>
        </section>
      </div>
    </div>
  )
}

export default TowerDashboard
