// [기능] 지시창. 입력 -> 응답 표시 -> 변경안 미리보기

import { useEffect, useRef, useState } from 'react'
import { useLocation } from 'react-router'
import { sendAssistantMessage } from '../../api/assistant.js'
import { applyChanges, clearMarks, hasApplied, undoChanges } from './applyChanges.js'
import { collectFields } from './collectFields.js'
import './AssistantPanel.css'

// 오류 code를 사용자에게 보여 줄 문구로 바꾼다
function errorText(error) {
  switch (error.code) {
    case 'AI_UNAVAILABLE':
      return 'AI 도우미가 응답하지 않습니다. 잠시 후 다시 시도해 주세요.'
    case 'FORBIDDEN':
      return '대화가 만료되었습니다. 다시 한 번 보내 주세요.'
    default:
      return error.message
  }
}

// 화면 오른쪽 아래의 AI 도우미 지시창
function AssistantPanel() {
  const location = useLocation()
  const [open, setOpen] = useState(false)
  const [message, setMessage] = useState('')
  const [conversationId, setConversationId] = useState(null)
  const [response, setResponse] = useState(null)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [selected, setSelected] = useState(new Set())
  const [canUndo, setCanUndo] = useState(false)
  const [labels, setLabels] = useState(new Map())
  const elementsRef = useRef(new Map())

  useEffect(() => {
    // 저장(폼 제출)하면 강조를 지운다
    const onSubmit = (event) => {
      if (event.target.closest?.('.assistant')) return
      clearMarks()
      setCanUndo(false)
    }
    document.addEventListener('submit', onSubmit)
    return () => {
      document.removeEventListener('submit', onSubmit)
      clearMarks()
    }
  }, [])

  async function handleSend(event) {
    event.preventDefault()
    const text = message.trim()
    if (!text || loading) return

    const { fields, elements } = collectFields()
    elementsRef.current = elements
    setLabels(new Map(fields.map((f) => [f.fieldId, f.label])))
    setLoading(true)
    setError('')
    setNotice('')
    setResponse(null)
    try {
      const data = await sendAssistantMessage({
        message: text,
        conversationId,
        screenId: location.pathname,
        fields,
      })
      setConversationId(data.conversationId) // [13-3]
      setResponse(data)
      setSelected(new Set(data.changes.map((_, index) => index)))
      setMessage('')
    } catch (e) {
      // 서버를 재시작하면 대화 ID가 사라져 403이 온다. 버리고 새 대화로 시작한다
      if (e.code === 'FORBIDDEN') setConversationId(null)
      setError(errorText(e)) // [13-5]
    } finally {
      setLoading(false)
    }
  }

  // 변경안 한 건의 체크를 켜거나 끈다
  function toggle(index) {
    const next = new Set(selected)
    if (!next.delete(index)) next.add(index)
    setSelected(next)
  }

  // 체크한 변경안만 화면의 입력란에 넣는다
  async function handleApply() {
    const changes = response.changes.filter((_, index) => selected.has(index))
    setResponse(null)
    const failed = await applyChanges(changes, elementsRef.current)
    setCanUndo(hasApplied())
    setNotice(
      failed
        ? `${failed}개는 입력란에 넣지 못했습니다. 나머지는 확인 후 저장해 주세요.`
        : '적용했습니다. 확인 후 화면의 저장 버튼을 눌러 주세요.',
    )
  }

  // AI가 넣은 값을 적용 전으로 되돌린다
  async function handleUndo() {
    await undoChanges()
    setCanUndo(false)
    setNotice('적용 전 값으로 되돌렸습니다.')
  }

  // 대화 ID와 화면 표시를 비워 새 대화로 시작한다
  function handleNewConversation() {
    setConversationId(null)
    setResponse(null)
    setError('')
    setNotice('')
  }

  if (!open) {
    return (
      <div className="assistant">
        <button type="button" className="assistant-open" onClick={() => setOpen(true)}>
          AI 도우미
        </button>
      </div>
    )
  }

  return (
    <aside className="assistant assistant-panel" aria-label="AI 도우미">
      <div className="assistant-head">
        <strong>AI 도우미</strong>
        <div>
          <button type="button" onClick={handleNewConversation} disabled={loading}>
            새 대화
          </button>
          <button type="button" onClick={() => setOpen(false)}>
            닫기
          </button>
        </div>
      </div>

      <div className="assistant-body" aria-live="polite">
        {loading && <p className="assistant-muted">생각하는 중입니다. 30초쯤 걸릴 수 있어요.</p>}
        {error && <p className="form-error">{error}</p>}
        {notice && <p>{notice}</p>}
        {!loading && !error && !notice && !response && (
          <p className="assistant-muted">예: 수량 20으로 바꿔줘</p>
        )}

        {response?.type === 'CHANGE' && (
          <>
            <ul className="assistant-changes">
              {response.changes.map((change, index) => (
                <li key={`${change.fieldId}-${index}`}>
                  <label>
                    <input
                      type="checkbox"
                      checked={selected.has(index)}
                      onChange={() => toggle(index)}
                    />
                    <span>
                      {labels.get(change.fieldId) ?? change.fieldId}:{' '}
                      <del>{change.before || '(비어 있음)'}</del> → <b>{change.after}</b>
                    </span>
                  </label>
                </li>
              ))}
            </ul>
            <button type="button" onClick={handleApply} disabled={selected.size === 0}>
              적용
            </button>
          </>
        )}
        {response?.type === 'ANSWER' && (
          <>
            <p className="assistant-answer">{response.answer}</p>
            {response.sources.length > 0 && (
              <p className="assistant-muted">출처: {response.sources.join(', ')}</p>
            )}
          </>
        )}
        {response?.type === 'CLARIFY' && (
          <p className="assistant-answer">
            {response.answer || '어느 입력란을 말하는지 조금 더 알려 주세요.'}
          </p>
        )}
        {response?.warning && <p className="form-error">{response.warning}</p>}

        {canUndo && (
          <button type="button" onClick={handleUndo}>
            되돌리기
          </button>
        )}
      </div>

      <form className="assistant-form" onSubmit={handleSend}>
        <input
          value={message}
          onChange={(e) => setMessage(e.target.value)}
          placeholder="지시를 입력하세요"
          aria-label="AI 도우미에게 보낼 지시"
          maxLength={1000}
        />
        <button type="submit" disabled={loading || !message.trim()}>
          보내기
        </button>
      </form>
    </aside>
  )
}

export default AssistantPanel
