import { useEffect, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { errorMessage } from '../../api/client.js'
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
import { ErrorText, Loading } from '../../components/PageState.jsx'
import BoardTabs from './BoardTabs.jsx'
import { STATUS_LABELS, STATUS_TONES, formatDateTime, targetLabel } from './labels.js'
import './board.css'
import { confirmDialog } from '../../components/feedback.js'

// 공지사항(kind='notices')과 인수인계(kind='handovers')의 상세 화면
function BoardDetailPage({ kind }) {
  const { id } = useParams()
  const { user } = useAuth()
  const navigate = useNavigate()
  const isNotice = kind === 'notices'
  const isAdmin = (user.roleCodes ?? []).includes('ORG_ADMIN')
  const [post, setPost] = useState(null)
  const [comment, setComment] = useState('')
  const [error, setError] = useState('')
  // 댓글 오류, id가 없으면 입력칸 아래
  const [commentError, setCommentError] = useState(null)
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    let ignore = false
    ;(isNotice ? fetchNotice(id) : fetchHandover(id))
      .then((data) => !ignore && setPost(data))
      .catch((e) => !ignore && setError(errorMessage(e)))
    return () => {
      ignore = true
    }
  }, [id, isNotice])

  // 화면의 권한 검사는 편의 기능이다. 실제 검사는 서버가 한다.
  const canManage = isNotice ? isAdmin : post && (isAdmin || post.writerId === user.id)

  async function run(action, showError = setError) {
    setBusy(true)
    setError('')
    setCommentError(null)
    try {
      await action()
    } catch (e) {
      showError(errorMessage(e))
    } finally {
      setBusy(false)
    }
  }

  const remove = async () =>
    (await confirmDialog('이 글을 삭제할까요? 삭제하면 되돌릴 수 없습니다.', { danger: true })) &&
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
      setPost((current) => ({ ...current, comments: [created, ...current.comments] }))
      setComment('')
    }, (text) => setCommentError({ text }))
  }

  const removeComment = (commentId) =>
    run(async () => {
      await deleteComment(id, commentId)
      setPost((current) => ({
        ...current,
        comments: current.comments.filter((c) => c.id !== commentId),
      }))
    }, (text) => setCommentError({ id: commentId, text }))

  return (
    <div className="bd bd-narrow">
      <div className="bd-top">
        <Link to={`/board/${kind}`} className="bd-btn">
          목록으로
        </Link>
        <BoardTabs />
      </div>

      <div className="bd-body">
      <ErrorText className="bd-gap">{error}</ErrorText>
      {!post ? (
        !error && <Loading />
      ) : (
        <article className="bd-doc">
          <div className="bd-doc-head">
          <div className="bd-meta">
            {post.pinned && <b>고정 공지</b>}
            {targetLabel(post, isNotice) && <b>{targetLabel(post, isNotice)}</b>}
            {!isNotice && (
              <span className="badge" data-tone={STATUS_TONES[post.status]}>
                {STATUS_LABELS[post.status]}
              </span>
            )}
          </div>
          <h1>{post.title}</h1>
          <div className="bd-meta">
            <span>작성자 {post.writerName}</span>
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
                          작성자 {c.writerName} {formatDateTime(c.createdAt)}
                        </span>
                        {commentError?.id === c.id && <ErrorText>{commentError.text}</ErrorText>}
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
              {commentError && !commentError.id && <ErrorText>{commentError.text}</ErrorText>}
            </section>
          )}
          </div>
        </article>
      )}
      </div>
    </div>
  )
}

export default BoardDetailPage
