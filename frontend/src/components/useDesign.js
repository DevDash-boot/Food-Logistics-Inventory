import { useState } from 'react'

// 시안 비교용: 고른 시안을 브라우저에 기억한다. 시안을 하나로 정하면 이 파일과 전환 막대를 지운다.
export function useDesign(area, options) {
  const key = `wms-design-${area}`
  const [design, setDesign] = useState(() => {
    const saved = localStorage.getItem(key)
    return options.some((option) => option.id === saved) ? saved : options[0].id
  })

  function choose(id) {
    localStorage.setItem(key, id)
    setDesign(id)
  }

  return [design, choose]
}
