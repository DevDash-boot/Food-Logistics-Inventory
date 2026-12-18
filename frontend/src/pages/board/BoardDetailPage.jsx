import { useEffect, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import {
  changeHandoverStatus,
  createComment,
  deleteComment,
  deleteHandover,
  deleteNotice,
  fetchHandover,
  fetchNotice,
} from '../../api/board.js'
import { useAuth } from '../../auth/useAuth.js'
import BoardTabs from './BoardTabs.jsx'
import { CATEGORY_LABELS, STATUS_LABELS, formatDateTime } from './labels.js'
import DesignSwitcher from '../../components/DesignSwitcher.jsx'
import { useDesign } from '../../components/useDesign.js'
import { BOARD_DESIGNS } from './designs.js'
import './board.css'

// 공지사항(kind='notices')과 인수인계(kind='handovers')의 상세 화면
function BoardDetailPage({ kind }) {
  const { id } = useParams()
  const { user } = useAuth()
  const navigate = useNavigate()
  const isNotice = kind === 'notices'
  const [design, setDesign] = useDesign(`board-${kind}`, BOARD_DESIGNS)
  const isAdmin = (user.roleCodes ?? []).includes('ORG_ADMIN')
  const [post, setPost] = useState(null)
  const [comment, setComment] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    let ignore = false
    ;(isNotice ? fetchNotice(id) : fetchHandover(id))
      .then((data) => !ignore && setPost(data))
      .catch((e) => !ignore && setError(e.message))
    return () => {
      ignore = true
    }
  }, [id, isNotice])

  // 화면의 권한 검사는 편의 기능이다. 실제 검사는 서버가 한다.
  const canManage = isNotice ? isAdmin : post && (isAdmin || post.writerId === user.id)

  async function run(action) {
    setBusy(true)
    setError('')
    try {
      await action()
    } catch (e) {
      setError(e.message)
    } finally {
      setBusy(false)
    }
  }

  const remove = () =>
    window.confirm('이 글을 삭제할까요? 삭제하면 되돌릴 수 없습니다.') &&
    run(async () => {
      await (isNotice ? deleteNotice(id) : deleteHandover(id))
      navigate(`/board/${kind}`)
    })

  const toggleStatus = () =>
    run(async () => {
      const next = post.status === 'OPEN' ? 'DONE' : 'OPEN'
      setPost(await changeHandoverStatus(id, next))
    })

  const addComment = (e) => {
    e.preventDefault()
    if (!comment.trim()) return
    run(async () => {
      const created = await createComment(id, comment.trim())
      setPost((current) => ({ ...current, comments: [...current.comments, created] }))
      setComment('')
    })
  }

  const removeComment = (commentId) =>
    run(async () => {
      await deleteComment(id, commentId)
      setPost((current) => ({
        ...current,
        comments: current.comments.filter((c) => c.id !== commentId),
      }))
    })

  return (
    <div className="bd" data-design={design}>
      <div className="bd-top">
        <Link to={`/board/${kind}`} className="bd-btn">
          목록으로
        </Link>
        <BoardTabs />
      </div>

      <div className="bd-body">
      {error && (
        <p className="bd-error" role="alert">
          {error}
        </p>
      )}
      {!post ? (
        !error && <p className="bd-sub">불러오는 중...</p>
      ) : (
        <article className="bd-doc">
          <div className="bd-doc-head">
          <div className="bd-meta">
            {post.pinned && <b>고정 공지</b>}
            {!isNotice && <b>{CATEGORY_LABELS[post.category]}</b>}
            {!isNotice && (
              <span className="bd-stamp" data-status={post.status}>
                {STATUS_LABELS[post.status]}
              </span>
            )}
          </div>
          <h1>{post.title}</h1>
          <div className="bd-meta">
            <span>작성자 #{post.writerId}</span>
            <span>{formatDateTime(post.createdAt)}</span>
            {post.updatedAt !== post.createdAt && <span>수정 {formatDateTime(post.updatedAt)}</span>}
          </div>
          </div>
          <div className="bd-doc-body">
          <div className="bd-content">{post.content}</div>

          <div className="bd-actions">
            {!isNotice && (
              <button type="button" className="bd-btn bd-btn-main" disabled={busy} onClick={toggleStatus}>
                {post.status === 'OPEN' ? '처리 완료로 바꾸기' : '다시 처리 중으로 바꾸기'}
              </button>
            )}
            {canManage && (
              <>
                <Link to={`/board/${kind}/${id}/edit`} className="bd-btn">
                  수정
                </Link>
                <button type="button" className="bd-btn bd-btn-danger" disabled={busy} onClick={remove}>
                  삭제
                </button>
              </>
            )}
          </div>

          {!isNotice && (
            <section aria-label="댓글">
              <h2>댓글 {post.comments.length}</h2>
              {post.comments.length === 0 ? (
                <p className="bd-sub">아직 댓글이 없습니다.</p>
              ) : (
                <ul className="bd-comments">
                  {post.comments.map((c) => (
                    <li key={c.id}>
                      <div>
                        <p>{c.content}</p>
                        <span className="bd-sub">
                          작성자 #{c.writerId} {formatDateTime(c.createdAt)}
                        </span>
                      </div>
                      {(isAdmin || c.writerId === user.id) && (
                        <button type="button" className="bd-btn" disabled={busy} onClick={() => removeComment(c.id)}>
                          삭제
                        </button>
                      )}
                    </li>
                  ))}
                </ul>
              )}
              <form className="bd-comment-form" onSubmit={addComment}>
                <input
                  value={comment}
                  maxLength={1000}
                  aria-label="댓글 내용"
                  placeholder="댓글을 남기세요"
                  onChange={(e) => setComment(e.target.value)}
                />
                <button type="submit" className="bd-btn bd-btn-main" disabled={busy || !comment.trim()}>
                  댓글 쓰기
                </button>
              </form>
            </section>
          )}
          </div>
        </article>
      )}
      </div>
      <DesignSwitcher options={BOARD_DESIGNS} value={design} onChange={setDesign} />
    </div>
  )
}

export default BoardDetailPage
