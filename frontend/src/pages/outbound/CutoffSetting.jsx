import { useEffect, useState } from 'react'
import { errorMessage } from '../../api/client.js'
import { changeCutoff, fetchCutoff } from '../../api/outbound.js'
import { ErrorText } from '../../components/PageState.jsx'
import { toast } from '../../components/feedback.js'

// 당일 출고 마감 시각. 변경은 조직 관리자만 한다
function CutoffSetting({ canChange }) {
  const [saved, setSaved] = useState('')
  const [value, setValue] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    let ignore = false
    fetchCutoff()
      .then(({ cutoffTime }) => {
        if (!ignore) {
          setSaved(cutoffTime.slice(0, 5))
          setValue(cutoffTime.slice(0, 5))
        }
      })
      .catch((e) => !ignore && setError(e.message))
    return () => {
      ignore = true
    }
  }, [])

  async function save(event) {
    event.preventDefault()
    setBusy(true)
    setError('')
    try {
      const { cutoffTime } = await changeCutoff(value)
      setSaved(cutoffTime.slice(0, 5))
      toast('마감 시각을 바꿨습니다.')
    } catch (e) {
      setError(errorMessage(e))
    }
    setBusy(false)
  }

  return (
    <section className="ob-section ob-block">
      <h2>출고 마감 설정</h2>
      <form className="ob-filter" onSubmit={save}>
        <label>
          당일 출고 마감 시각
          {canChange ? (
            <input type="time" required value={value} onChange={(e) => setValue(e.target.value)} />
          ) : (
            <b>{saved || '-'}</b>
          )}
        </label>
        {canChange && (
          <button type="submit" className="ob-btn" disabled={busy || !value || value === saved}>
            마감 시각 저장
          </button>
        )}
      </form>
      <ErrorText>{error}</ErrorText>
    </section>
  )
}

export default CutoffSetting
