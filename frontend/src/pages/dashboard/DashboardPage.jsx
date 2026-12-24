// 대시보드: 출고 흐름, 업무 바로가기, 공지와 인수인계
import { Link } from 'react-router'
import { useAuth } from '../../auth/useAuth.js'
import { STATUS_LABELS } from '../outbound/status.js'
import { FLOW, today } from './flow.js'
import { useDashboardData } from './useDashboardData.js'
import './dashboard.css'

function DashboardPage() {
  const { user } = useAuth()
  const { summary, pinned, open, failed, counts, sum, total } = useDashboardData()
  const tasks = [
    ['FEFO 할당 대기', sum('REQUESTED', 'WAITING_STOCK'), '/outbound/allocation', '01'],
    ['피킹할 출고', sum('ALLOCATED', 'PICKING'), '/outbound/picking', '02'],
    ['출고 검수 대기', sum('INSPECTING'), '/outbound/inspection', '03'],
    ['처리 중인 인수인계', open?.totalElements ?? '-', '/board/handovers', '04'],
  ]
  return (
    <div className="cd">
      <header className="cd-hero">
        <div><span>COLD CHAIN</span><h1>콜드체인 운영 현황</h1><p>{user.organizationName} · {today()} · 냉동·냉장 출고의 흐름을 한눈에 확인합니다.</p></div>
        <div className="cd-date"><small>오늘 출고 예정</small><strong>{summary?.todayScheduled ?? '—'}</strong><span>건</span></div>
      </header>
      {failed.length > 0 && <p className="cd-error" role="alert">{failed.join(', ')} 데이터를 불러오지 못했습니다.</p>}
      <section className="cd-flow">
        <div className="cd-section-title"><div><small>OUTBOUND FLOW</small><h2>출고 흐름</h2></div><b>전체 {summary ? total : '—'}건</b></div>
        <div className="cd-stages">
          {FLOW.map(([code, to], i) => {
            const count = counts[code] ?? 0
            return <Link key={code} to={to} className="cd-stage">
              <span>{String(i + 1).padStart(2, '0')}</span><strong>{count}</strong><small>{STATUS_LABELS[code]}</small><i style={{ '--level': `${Math.min(100, count * 12)}%` }} />
            </Link>
          })}
        </div>
      </section>
      <div className="cd-grid">
        <section className="cd-panel cd-work"><div className="cd-section-title"><div><small>YOUR NEXT ACTION</small><h2>업무 바로가기</h2></div></div>
          {tasks.map(([label, count, href, no]) => <Link key={href} to={href} className="cd-task"><span>{no}</span><strong>{label}</strong><b>{summary ? count : '—'}</b><i>↗</i></Link>)}
        </section>
        <section className="cd-panel cd-notices"><div className="cd-section-title"><div><small>NOTICE & HANDOVER</small><h2>센터 소식</h2></div><Link to="/board/notices">전체 보기 ↗</Link></div>
          <ul>{pinned.slice(0, 3).map(post => <li key={post.id}><Link to={`/board/notices/${post.id}`}><small>공지</small><strong>{post.title}</strong></Link></li>)}
          {open?.content.slice(0, 3).map(post => <li key={`h${post.id}`}><Link to={`/board/handovers/${post.id}`}><small>인수인계</small><strong>{post.title}</strong></Link></li>)}
          {pinned.length === 0 && !open?.content.length && <li className="cd-empty">등록된 공지와 인수인계가 없습니다.</li>}</ul>
        </section>
      </div>
    </div>
  )
}
export default DashboardPage
