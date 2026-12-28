// [기능] 지금 열려 있는 창(dialog)을 알려 준다. 없으면 null

import { useEffect, useState } from 'react'

const findOpen = () => document.querySelector('main dialog[open]')

export function useOpenDialog() {
  const [dialog, setDialog] = useState(null)

  useEffect(() => {
    const update = () => setDialog(findOpen())
    update()
    const observer = new MutationObserver(update)
    observer.observe(document.querySelector('main'), {
      subtree: true,
      childList: true,
      attributes: true,
      attributeFilter: ['open'],
    })
    return () => observer.disconnect()
  }, [])

  return dialog
}
