import { useEffect, useState } from 'react'
import { fetchHandovers, fetchPinnedNotices } from '../../api/board.js'
import { fetchSummary } from '../../api/outbound.js'
import { FLOW } from './flow.js'

// 모든 대시보드 시안이 같은 데이터를 쓴다. 한 영역이 실패해도 나머지는 보여 준다.
export function useDashboardData() {
  const [summary, setSummary] = useState(null)
  const [pinned, setPinned] = useState([])
  const [open, setOpen] = useState(null)
  const [failed, setFailed] = useState([])

  useEffect(() => {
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
  const max = Math.max(1, ...FLOW.map(([code]) => counts[code] ?? 0))
  const total = FLOW.reduce((acc, [code]) => acc + (counts[code] ?? 0), 0)

  return { summary, pinned, open, failed, counts, sum, max, total }
}
