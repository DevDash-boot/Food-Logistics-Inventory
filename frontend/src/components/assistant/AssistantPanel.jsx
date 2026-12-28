// [기능] 지시창. 입력 -> 응답 표시 -> 변경안 미리보기

import { useEffect, useRef, useState } from 'react'
import { createPortal } from 'react-dom'
import { useLocation, useNavigate } from 'react-router'
import { sendAssistantMessage } from '../../api/assistant.js'
import { applyChanges, clearMarks, hasApplied, undoChanges, undoLastChange } from './applyChanges.js'
import { collectFields } from './collectFields.js'
import { findNewOrder, findOrderEdit, findScreen, isChangeRequest, trimOptions } from './screens.js'
import { useOpenDialog } from './useOpenDialog.js'
import assistantIcon from '../../assets/ai-assistant.png'
import './AssistantPanel.css'

// 오류 code를 사용자에게 보여 줄 문구로 바꾼다
function errorText(error) {
  switch (error.code) {
    case 'FORBIDDEN':
      return '대화가 만료되었습니다. 다시 한 번 보내 주세요.'
    default:
      return error.message
  }
}

// 출고 요청 변경 양식의 수량 입력란
const EDIT_QUANTITY = 'main input[id^="edit-line-"]'

// 화면 오른쪽 아래의 AI 도우미 지시창
function AssistantPanel() {
  const location = useLocation()
  const navigate = useNavigate()
  // 다른 화면에서 이동해 오면서 이어서 보낼 지시
  const pending = location.state?.assistantMessage
  const [open, setOpen] = useState(Boolean(pending))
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
  const dialog = useOpenDialog()
  // 모달 밖은 눌리지 않아, 창이 열리면 그 안에 그린다
  const place = (panel) => (dialog ? createPortal(panel, dialog) : panel)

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

  // 입력창의 지시를 보낸다
  function handleSend(event) {
    event.preventDefault()
    const text = message.trim()
    if (!text || loading) return
    send(text)
  }

  // 지금 화면의 입력란과 함께 지시를 서버에 보내고 응답을 표시한다
  async function send(text, moved = false) {
    const target = findOrderEdit(text)
    const onTarget = target?.path === location.pathname && Boolean(document.querySelector(EDIT_QUANTITY))
    // 갈 화면이 정해진 지시는 모델을 부르지 않고 바로 이동
    const direct = target && !onTarget ? target : findNewOrder(text, location.pathname)
    if (direct) {
      setResponse(null)
      setError('')
      setMessage('')
      setNotice(moved ? '수량을 바꿀 수 없는 요청입니다. 할당 전(요청됨·재고 대기) 요청만 바꿀 수 있습니다.' : '')
      if (!moved) moveTo(direct, text)
      return
    }
    const { fields, elements } = collectFields()
    elementsRef.current = elements
    setLabels(new Map(fields.map((f) => [f.fieldId, f.label])))
    setLoading(true)
    setError('')
    setNotice('')
    setResponse(null)
    try {
      const data = await sendAssistantMessage({
        // 화면에서 정해진 요청 번호는 모델에 보내지 않음
        message: onTarget ? text.replace(/\d+\s*번\s*출고(\s*요청)?(의)?\s*/, '') : text,
        conversationId,
        screenId: location.pathname,
        fields: trimOptions(fields, text),
      })
      setConversationId(data.conversationId)
      setResponse(data)
      const screen = data.type === 'CHANGE' ? null : findScreen(text, location.pathname, fields.map((field) => field.label))
      setSelected(new Set(data.changes.map((_, index) => index)))
      setMessage('')
      // 한 번 이동한 지시는 다시 이동하지 않음
      if (screen && !moved && isChangeRequest(text)) moveTo(screen, text)
    } catch (e) {
      // 서버를 재시작하면 대화 ID가 사라져 403이 온다. 버리고 새 대화로 시작한다
      if (e.code === 'FORBIDDEN') setConversationId(null)
      setError(errorText(e))
    } finally {
      setLoading(false)
    }
  }

  // 그 입력란이 있는 화면으로 이동해 같은 지시를 이어서 처리
  function moveTo(screen, text) {
    navigate(screen.path, { state: { assistantMessage: text, orderId: screen.orderId } })
  }

  useEffect(() => {
    if (!pending) return
    const { orderId } = location.state
    let tries = 0
    // 새 화면의 선택 목록과 변경 양식 로딩 대기
    const timer = setInterval(() => {
      tries += 1
      const loading = [...document.querySelectorAll('main select')].some((select) => select.options.length <= 1)
      const ready = orderId
        ? document.querySelector('main h1')?.textContent.startsWith(`#${orderId} `) &&
          document.querySelector(EDIT_QUANTITY)
        : !loading
      if (!ready && tries < 8) return
      clearInterval(timer)
      navigate(location.pathname, { replace: true, state: null })
      send(pending, true)
    }, 500)
    return () => clearInterval(timer)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [pending])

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
  async function handleUndo(undo, done) {
    await undo()
    setCanUndo(hasApplied())
    setNotice(done)
  }

  // 대화 ID와 화면 표시를 비워 새 대화로 시작한다
  function handleNewConversation() {
    setConversationId(null)
    setResponse(null)
    setError('')
    setNotice('')
  }

  if (!open) {
    return place(
      <div className="assistant">
        <button type="button" className="assistant-open" onClick={() => setOpen(true)}>
          <img src={assistantIcon} alt="" />
          AI 도우미
        </button>
      </div>,
    )
  }

  return place(
    <aside className="assistant assistant-panel" aria-label="AI 도우미">
      <div className="assistant-head">
        <strong>
          <img src={assistantIcon} alt="" />
          AI 도우미
        </strong>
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
          <div>
            <button
              type="button"
              onClick={() => handleUndo(undoLastChange, '직전에 적용한 값을 되돌렸습니다.')}
              disabled={loading}
            >
              직전 적용 되돌리기
            </button>{' '}
            <button
              type="button"
              onClick={() => handleUndo(undoChanges, '적용 전 값으로 모두 되돌렸습니다.')}
              disabled={loading}
            >
              모두 되돌리기
            </button>
          </div>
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
    </aside>,
  )
}

export default AssistantPanel
