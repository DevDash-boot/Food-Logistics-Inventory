import { useEffect, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { errorMessage } from '../../api/client.js'
import {
  createHandover,
  createNotice,
  fetchHandover,
  fetchNotice,
  updateHandover,
  updateNotice,
} from '../../api/board.js'
import { ErrorText } from '../../components/PageState.jsx'
import { useAuth } from '../../auth/useAuth.js'
import BoardTabs from './BoardTabs.jsx'
import Chips from './Chips.jsx'
import { CATEGORY_LABELS } from './labels.js'
import './board.css'

// 작성·수정 화면. 주소에 id가 있으면 수정, 없으면 작성이다.
function BoardFormPage({ kind }) {
  const { id } = useParams()
  const navigate = useNavigate()
  const isNotice = kind === 'notices'
  const editing = Boolean(id)
  const { user } = useAuth()
  const [title, setTitle] = useState('')
  const [content, setContent] = useState('')
  const [pinned, setPinned] = useState(false)
  const [category, setCategory] = useState('INBOUND')
  // 화면에 없는 값 보관
  const [hidden, setHidden] = useState({ displayStartDate: null, displayEndDate: null, outboundOrderId: null })
  const [error, setError] = useState('')
  const [submitting, setSubmitting] = useState(false)

  useEffect(() => {
    if (!editing) return
    let ignore = false
    ;(isNotice ? fetchNotice(id) : fetchHandover(id))
      .then((post) => {
        if (ignore) return
        setTitle(post.title)
        setContent(post.content)
        setPinned(post.pinned)
        if (post.category) setCategory(post.category)
        setHidden({
          displayStartDate: post.displayStartDate ?? null,
          displayEndDate: post.displayEndDate ?? null,
          outboundOrderId: post.outboundOrderId ?? null,
        })
      })
      .catch((e) => !ignore && setError(errorMessage(e)))
    return () => {
      ignore = true
    }
  }, [editing, id, isNotice])

  async function submit(e) {
    e.preventDefault()
    setSubmitting(true)
    setError('')
    try {
      const { displayStartDate, displayEndDate } = hidden
      // 출고 분류만 출고 요청 연결
      const outboundOrderId = category === 'OUTBOUND' ? hidden.outboundOrderId : null
      const body = isNotice
        ? { title, content, pinned, displayStartDate, displayEndDate }
        : { category, title, content, outboundOrderId }
      let saved
      if (isNotice) {
        saved = editing ? await updateNotice(id, body) : await createNotice(body)
      } else {
        saved = editing ? await updateHandover(id, body) : await createHandover(body)
      }
      navigate(`/board/${kind}/${saved.id}`)
    } catch (err) {
      setError(errorMessage(err))
      setSubmitting(false)
    }
  }

  const back = editing ? `/board/${kind}/${id}` : `/board/${kind}`

  return (
    <div className="bd">
      <Link to={back} className="bd-back">
        ← {editing ? '글로' : '목록으로'}
      </Link>
      <div className="bd-top">
        <div>
          <h1>
            {isNotice ? '공지' : '인수인계'} {editing ? '수정' : '쓰기'}
          </h1>
          <p>{isNotice ? '현장 작업자에게 알릴 내용을 적습니다.' : '다음 담당자가 이어받을 일을 적습니다.'}</p>
        </div>
        {!editing && <BoardTabs create />}
      </div>

      <form className="bd-split bd-write" onSubmit={submit}>
        <div className="bd-card bd-form">
          {!isNotice && (
            <div className="bd-field">
              <span>분류</span>
              <Chips
                label="분류"
                value={category}
                options={Object.entries(CATEGORY_LABELS)}
                onChange={setCategory}
              />
            </div>
          )}
          <label>
            제목
            <input value={title} maxLength={200} required onChange={(e) => setTitle(e.target.value)} />
          </label>
          <label>
            내용
            <textarea value={content} maxLength={10000} required onChange={(e) => setContent(e.target.value)} />
          </label>
          {isNotice && (
            <label className="bd-check">
              <input type="checkbox" checked={pinned} onChange={(e) => setPinned(e.target.checked)} />
              목록 맨 위에 고정
            </label>
          )}
        </div>

        <aside className="bd-card bd-preview" aria-label="목록 노출 미리보기">
          <b>목록 노출 미리보기</b>
          <div className="bd-sample">
            <div className="bd-row-badges">
              {isNotice && pinned && (
                <span className="badge" data-tone="error">
                  고정 공지
                </span>
              )}
              {!isNotice && <span className="bd-tag">{CATEGORY_LABELS[category]}</span>}
            </div>
            <p className="bd-row-title">{title || '제목 없음'}</p>
            <p className="bd-excerpt">{content || '내용을 입력하면 여기에 보입니다.'}</p>
            {!editing && <span className="bd-sub">{user.name}</span>}
          </div>
          <ErrorText>{error}</ErrorText>
          <button type="submit" className="bd-btn bd-btn-main bd-block" disabled={submitting}>
            {editing ? '수정 저장' : '글 올리기'}
          </button>
          <Link to={back} className="bd-btn bd-block">
            취소
          </Link>
        </aside>
      </form>
    </div>
  )
}

export default BoardFormPage
