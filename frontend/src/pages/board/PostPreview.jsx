import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import { errorMessage } from '../../api/client.js'
import { fetchHandover, fetchNotice } from '../../api/board.js'
import { ErrorText, Loading } from '../../components/PageState.jsx'
import { STATUS_LABELS, STATUS_TONES, formatDateTime, targetLabel } from './labels.js'

// 목록 옆의 선택한 글 전문
function PostPreview({ kind, id }) {
  const [loaded, setLoaded] = useState({ id: null, post: null, error: '' })

  useEffect(() => {
    let ignore = false
    ;(kind === 'notices' ? fetchNotice(id) : fetchHandover(id))
      .then((post) => !ignore && setLoaded({ id, post, error: '' }))
      .catch((e) => !ignore && setLoaded({ id, post: null, error: errorMessage(e) }))
    return () => {
      ignore = true
    }
  }, [kind, id])

  const { post, error } = loaded.id === id ? loaded : {}

  return (
    <aside className="bd-card bd-preview" aria-label="선택한 글">
      <ErrorText>{error}</ErrorText>
      {!post ? (
        !error && <Loading />
      ) : (
        <>
          <div className="bd-row-badges">
            {post.pinned && (
              <span className="badge" data-tone="error">
                고정 공지
              </span>
            )}
            {post.status && (
              <span className="badge" data-tone={STATUS_TONES[post.status]}>
                {STATUS_LABELS[post.status]}
              </span>
            )}
            {targetLabel(post, kind === 'notices') && <span className="bd-tag">{targetLabel(post, kind === 'notices')}</span>}
            <span className="bd-sub">NO. {String(post.id).padStart(3, '0')}</span>
          </div>
          <h2>{post.title}</h2>
          <dl className="bd-facts">
            <div>
              <dt>작성자</dt>
              <dd>{post.writerName}</dd>
            </div>
            <div>
              <dt>등록 일시</dt>
              <dd>{formatDateTime(post.createdAt)}</dd>
            </div>
          </dl>
          <div className="bd-content">{post.content}</div>
          <Link to={`/board/${kind}/${post.id}`} className="bd-btn bd-btn-main bd-block">
            {kind === 'notices' ? '전체 화면' : `전체 화면 · 댓글 ${post.comments.length}`}
          </Link>
        </>
      )}
    </aside>
  )
}

export default PostPreview
