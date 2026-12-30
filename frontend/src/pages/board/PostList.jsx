import { Link } from 'react-router'
import { STATUS_LABELS, STATUS_TONES, targetLabel } from './labels.js'

const no = (id) => String(id).padStart(3, '0')
const day = (value) => value.slice(0, 10)

// 게시글 목록. 넓은 화면에서는 누르면 옆 미리보기에 연다
function PostList({ kind, items, userId, activeId, onSelect }) {
  const open = (id) => (e) => {
    // 새 탭 열기와 좁은 화면은 링크 그대로
    if (!onSelect || e.ctrlKey || e.metaKey || e.shiftKey) return
    e.preventDefault()
    onSelect(id)
  }

  return (
    <ul className="bd-list">
      {items.map((post) => (
        <li key={post.id} data-status={post.status}>
          <Link
            to={`/board/${kind}/${post.id}`}
            aria-current={post.id === activeId ? 'true' : undefined}
            onClick={open(post.id)}
          >
            <span className="bd-row-main">
              <span className="bd-row-badges">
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
                {kind === 'handovers' && post.writerId === userId && <span className="bd-mine">내 글</span>}
              </span>
              <span className="bd-row-title">{post.title}</span>
            </span>
            <span className="bd-row-side">
              <span className="bd-num">
                {no(post.id)} · {day(post.createdAt)}
              </span>
              <span>{post.writerName}</span>
            </span>
          </Link>
        </li>
      ))}
    </ul>
  )
}

export default PostList
