import { useEffect, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import {
  createHandover,
  createNotice,
  fetchHandover,
  fetchNotice,
  updateHandover,
  updateNotice,
} from '../../api/board.js'
import { CATEGORY_LABELS } from './labels.js'
import DesignSwitcher from '../../components/DesignSwitcher.jsx'
import { useDesign } from '../../components/useDesign.js'
import { BOARD_DESIGNS } from './designs.js'
import './board.css'

// 작성·수정 화면. 주소에 id가 있으면 수정, 없으면 작성이다.
function BoardFormPage({ kind }) {
  const { id } = useParams()
  const navigate = useNavigate()
  const isNotice = kind === 'notices'
  const [design, setDesign] = useDesign(`board-${kind}`, BOARD_DESIGNS)
  const editing = Boolean(id)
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
      .catch((e) => !ignore && setError(e.message))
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
      setError(err.message)
      setSubmitting(false)
    }
  }

  return (
    <div className="bd" data-design={design}>
      <div className="bd-top">
        <h1>
          {isNotice ? '공지' : '인수인계'} {editing ? '수정' : '쓰기'}
        </h1>
      </div>
      <div className="bd-body">
      <form className="bd-form" onSubmit={submit}>
        {!isNotice && (
          <label>
            분류
            <select value={category} onChange={(e) => setCategory(e.target.value)}>
              {Object.entries(CATEGORY_LABELS).map(([code, label]) => (
                <option key={code} value={code}>
                  {label}
                </option>
              ))}
            </select>
          </label>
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
        {error && (
          <p className="bd-error" role="alert">
            {error}
          </p>
        )}
        <div className="bd-actions">
          <button type="submit" className="bd-btn bd-btn-main" disabled={submitting}>
            {editing ? '수정 저장' : '글 올리기'}
          </button>
          <Link to={editing ? `/board/${kind}/${id}` : `/board/${kind}`} className="bd-btn">
            취소
          </Link>
        </div>
      </form>
      </div>
      <DesignSwitcher options={BOARD_DESIGNS} value={design} onChange={setDesign} />
    </div>
  )
}

export default BoardFormPage
