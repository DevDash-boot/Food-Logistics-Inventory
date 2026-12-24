import { Link } from 'react-router'
import { CATEGORY_LABELS, STATUS_LABELS } from './labels.js'

const day = (value) => value.slice(0, 10)
const to = (post) => `/board/handovers/${post.id}`

// 인수인계 목록 표
function HandoverTable({ items, userId }) {
  const mine = (post) => post.writerId === userId && <span className="bd-mine">내 글</span>

  return (
    <table className="hv-table">
      <thead>
        <tr>
          <th>상태</th>
          <th>분류</th>
          <th>제목</th>
          <th>작성자</th>
          <th>작성일</th>
        </tr>
      </thead>
      <tbody>
        {items.map((post) => (
          <tr key={post.id} data-status={post.status}>
            <td>
              <span className="hv-dot" data-status={post.status} />
              {STATUS_LABELS[post.status]}
            </td>
            <td>{CATEGORY_LABELS[post.category]}</td>
            <td>
              <Link to={to(post)}>{post.title}</Link> {mine(post)}
            </td>
            <td>#{post.writerId}</td>
            <td>{day(post.createdAt)}</td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}

export default HandoverTable
