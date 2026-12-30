import { useEffect, useState } from 'react'
import { get } from '../api/client.js'

// 상태 버튼의 건수, 요약 API가 없어 상태마다 전체 건수 조회
export function useStatusCounts(path, statuses, filter, refresh) {
  const key = JSON.stringify([path, statuses, filter])
  const [loaded, setLoaded] = useState(null)

  useEffect(() => {
    let ignore = false
    const [url, codes, query] = JSON.parse(key)
    Promise.all(codes.map((status) => get(url, { ...query, status, size: 1 })))
      .then((pages) => {
        if (ignore) return
        setLoaded({ key, counts: Object.fromEntries(codes.map((code, i) => [code, pages[i].totalElements])) })
      })
      // 건수 조회 실패 시 버튼 이름만 표시
      .catch(() => !ignore && setLoaded(null))
    return () => {
      ignore = true
    }
  }, [key, refresh])

  return loaded?.key === key ? loaded.counts : {}
}
