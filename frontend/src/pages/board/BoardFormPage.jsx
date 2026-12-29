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
import { ROLE_LABELS } from '../../auth/roleLabels.js'
import BoardTabs from './BoardTabs.jsx'
import Chips from './Chips.jsx'
import { CATEGORY_LABELS } from './labels.js'
import './board.css'

// 내용 끝에 붙이는 자주 쓰는 문구
const PHRASES = {
  notices: [
    ['FEFO 우선 출고', '유통기한이 빠른 LOT부터 먼저 출고해 주세요.'],
    ['온도 점검', '보관 온도를 확인하고 기준을 벗어나면 품질 담당에게 알려 주세요.'],
    ['출고 마감', '당일 출고는 마감 시각까지 등록한 요청만 받습니다.'],
  ],
  handovers: [
    ['확인 요청', '확인 후 댓글로 알려 주세요.'],
    ['교대 잔여 작업', '다음 근무자가 이어서 처리해 주세요.'],
    ['실사 필요', '해당 위치의 실제 수량을 다시 세어 주세요.'],
  ],
}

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
  // 공지의 빈 값은 대상 전체
  const [category, setCategory] = useState(isNotice ? '' : 'INBOUND')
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
        ? { title, content, pinned, displayStartDate, displayEndDate, category: category || null }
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
          <p>{isNotice ? '현장 작업자에게 정확히 전달할 내용을 적습니다.' : '다음 담당자가 바로 이어받을 수 있게 적습니다.'}</p>
        </div>
        {!editing && <BoardTabs create />}
      </div>

      <form className="bd-split bd-write" onSubmit={submit}>
        <div className="bd-card bd-form">
          <div className="bd-field">
            <Chips
              label={isNotice ? '대상' : '분류'}
              value={category}
              options={[...(isNotice ? [['', '전체']] : []), ...Object.entries(CATEGORY_LABELS)]}
              onChange={setCategory}
            />
          </div>
          <label>
            제목
            <input
              value={title}
              maxLength={200}
              required
              placeholder={isNotice ? '예: 냉동 창고 오후 점검 안내' : '예: 우유 1L 실사 수량 확인 요청'}
              onChange={(e) => setTitle(e.target.value)}
            />
          </label>
          <div className="bd-phrases">
            <span>빠른 문구 넣기</span>
            {PHRASES[kind].map(([label, text]) => (
              <button
                key={label}
                type="button"
                onClick={() => setContent((value) => (value ? `${value.trimEnd()}\n${text}` : text))}
              >
                + {label}
              </button>
            ))}
          </div>
          <label>
            내용
            <textarea
              value={content}
              maxLength={10000}
              required
              placeholder="내용을 입력해 주세요."
              onChange={(e) => setContent(e.target.value)}
            />
            <small className="bd-count">{content.length.toLocaleString()} / 10,000</small>
          </label>
          {isNotice && (
            <label className="bd-check">
              <input type="checkbox" checked={pinned} onChange={(e) => setPinned(e.target.checked)} />
              목록 맨 위에 고정
            </label>
          )}
        </div>

        <aside className="bd-card bd-preview" aria-label="목록 노출 미리보기">
          <div className="bd-preview-head">
            <b>목록 노출 미리보기</b>
            <small>실시간</small>
          </div>
          <div className="bd-sample">
            <div className="bd-row-badges">
              {isNotice && pinned && (
                <span className="badge" data-tone="error">
                  고정 공지
                </span>
              )}
              {category && <span className="bd-tag">{CATEGORY_LABELS[category]}</span>}
            </div>
            <p className="bd-row-title">{title || '제목 없음'}</p>
            <p className="bd-excerpt">{content || '내용을 입력하면 여기에 보입니다.'}</p>
            {!editing && (
              <span className="bd-sample-by">
                <span>
                  {user.name} · {(user.roleCodes ?? []).map((code) => ROLE_LABELS[code] ?? code).join(', ')}
                </span>
                <span>{new Date().toLocaleDateString('sv-SE')}</span>
              </span>
            )}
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
