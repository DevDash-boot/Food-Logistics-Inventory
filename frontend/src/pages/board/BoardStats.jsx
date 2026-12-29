import { useEffect, useState } from 'react'
import { fetchHandovers, fetchNotices, fetchPinnedNotices } from '../../api/board.js'

const total = (data) => data.totalElements

// 게시판 요약 건수
function BoardStats() {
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
    ['pinned', '고정 공지', 'error'],
    ['notices', '전체 공지', 'info'],
    ['open', '처리 중 인수인계', 'warn'],
    ['done', '완료 인수인계', 'ok'],
  ]

  return (
    <div className="kpis">
      {cards.map(([key, label, tone]) => (
        <div key={key} className="kpi" data-tone={tone}>
          <small>{label}</small>
          <strong>{counts[key] === undefined ? '-' : `${counts[key]}건`}</strong>
        </div>
      ))}
    </div>
  )
}

export default BoardStats
