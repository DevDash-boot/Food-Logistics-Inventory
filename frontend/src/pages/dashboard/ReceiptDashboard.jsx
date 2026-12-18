// 영수증 시안: 감열지 출력물처럼 한 줄에 하나씩 적는다.
import { Link } from 'react-router'
import { useAuth } from '../../auth/useAuth.js'
import { STATUS_LABELS } from '../outbound/status.js'
import { FLOW } from './flow.js'
import './dashboard-variants.css'

function Line({ to, label, value }) {
  const content = (
    <>
      <span>{label}</span>
      <i aria-hidden="true" />
      <b>{value}</b>
    </>
  )
  return to ? (
    <Link to={to} className="rc-line">
      {content}
    </Link>
  ) : (
    <div className="rc-line">{content}</div>
  )
}

function ReceiptDashboard({ data }) {
  const { user } = useAuth()
  const { summary, pinned, open, failed, counts, sum } = data
  const now = new Date().toLocaleString('ko-KR', { dateStyle: 'medium', timeStyle: 'short' })

  return (
    <div className="rc">
      <div className="rc-paper">
        <h1>{user.organizationName}</h1>
        <p className="rc-center">출고 현황 전표</p>
        <p className="rc-center">{now}</p>
        <p className="rc-center">담당 {user.name}</p>
        {failed.length > 0 && <p className="rc-warn">** {failed.join(', ')} 조회 실패 **</p>}

        <hr />
        <h2>출고 흐름</h2>
        {FLOW.map(([code, to]) => (
          <Line key={code} to={to} label={STATUS_LABELS[code]} value={summary ? `${counts[code] ?? 0}건` : '-'} />
        ))}
        <hr />
        <div className="rc-total">
          <span>오늘 출고 예정</span>
          <b>{summary ? summary.todayScheduled : '-'}건</b>
        </div>
        <hr />
        <h2>내가 챙길 일</h2>
        <Line to="/outbound/allocation" label="FEFO 할당 대기" value={summary ? sum('REQUESTED', 'WAITING_STOCK') : '-'} />
        <Line to="/outbound/picking" label="피킹할 출고" value={summary ? sum('ALLOCATED', 'PICKING') : '-'} />
        <Line to="/outbound/inspection" label="출고 검수 대기" value={summary ? sum('INSPECTING') : '-'} />
        <Line to="/board/handovers" label="처리 중인 인수인계" value={open ? open.totalElements : '-'} />
        <hr />
        <h2>재고 위험 현황</h2>
        <p className="rc-note">요약 API 연결 전입니다.</p>
        <hr />
        <h2>공지·인수인계</h2>
        {pinned.map((post) => (
          <Link key={`n${post.id}`} to={`/board/notices/${post.id}`} className="rc-memo">
            [공지] {post.title}
          </Link>
        ))}
        {open?.content.map((post) => (
          <Link key={`h${post.id}`} to={`/board/handovers/${post.id}`} className="rc-memo">
            [인수] {post.title}
          </Link>
        ))}
        {pinned.length === 0 && (!open || open.content.length === 0) && <p className="rc-note">없음</p>}
        <div className="rc-barcode" aria-hidden="true" />
        <p className="rc-center">오늘도 안전하게 출고하세요</p>
      </div>
    </div>
  )
}

export default ReceiptDashboard
