import { useEffect, useState } from 'react'
import { Link, useLocation } from 'react-router'
import { fetchHandovers, fetchNotices, fetchPinnedNotices } from '../../api/board.js'

const total = (data) => data.totalElements

// 게시판 요약 건수
function BoardStats() {
  const { pathname, search } = useLocation()
  const [counts, setCounts] = useState({})

  useEffect(() => {
    let ignore = false
    const load = (key, request) =>
      request
        .then((value) => !ignore && setCounts((current) => ({ ...current, [key]: value })))
        .catch(() => {})
    load('pinned', fetchPinnedNotices().then((list) => list.length))
    load('notices', fetchNotices({ size: 1 }).then(total))
    load('open', fetchHandovers({ status: 'OPEN', size: 1 }).then(total))
    load('done', fetchHandovers({ status: 'DONE', size: 1 }).then(total))
    return () => {
      ignore = true
    }
  }, [])

  const cards = [
    ['pinned', '고정 공지', 'error', '/board/notices?only=pinned'],
    ['notices', '전체 공지', 'info', '/board/notices'],
    ['open', '처리 중 인수인계', 'warn', '/board/handovers?status=OPEN'],
    ['done', '완료 인수인계', 'ok', '/board/handovers?status=DONE'],
  ]

  return (
    <div className="kpis">
      {cards.map(([key, label, tone, to]) => (
        <Link
          key={key}
          to={to}
          className="kpi bd-stat"
          data-tone={tone}
          aria-current={`${pathname}${search}` === to ? 'page' : undefined}
        >
          <small>{label}</small>
          <strong>{counts[key] === undefined ? '-' : `${counts[key]}건`}</strong>
        </Link>
      ))}
    </div>
  )
}

export default BoardStats
