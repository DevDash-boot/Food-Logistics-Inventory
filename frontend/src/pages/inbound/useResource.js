import { useEffect, useState } from 'react'
import { errorMessage } from '../../api/client.js'

export function useResource(load, arg) {
  const [result, setResult] = useState({})
  const [version, setVersion] = useState(0)
  useEffect(() => {
    let ignore = false
    load(arg).then(
      (data) => { if (!ignore) setResult({ data }) },
      (e) => { if (!ignore) setResult({ error: errorMessage(e) }) },
    )
    return () => { ignore = true }
  }, [load, arg, version])

  function reload() {
    setResult({})
    setVersion((v) => v + 1)
  }
  return { ...result, reload }
}
