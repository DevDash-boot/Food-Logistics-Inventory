import { Link } from 'react-router'
import { CATEGORY_LABELS, STATUS_LABELS, STATUS_TONES } from './labels.js'

const day = (value) => value.slice(0, 10)
const no = (id) => String(id).padStart(3, '0')
const to = (post) => `/board/handovers/${post.id}`

// 인수인계 목록 표
function HandoverTable({ items, userId }) {
  const mine = (post) => post.writerId === userId && <span className="bd-mine">내 글</span>

  return (
    <div className="bd-table-wrap">
      <table className="bd-table">
        <thead>
          <tr>
            <th>번호</th>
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
              <td className="bd-num">{no(post.id)}</td>
              <td>
                <span className="badge" data-tone={STATUS_TONES[post.status]}>
                  {STATUS_LABELS[post.status]}
                </span>
              </td>
              <td>{CATEGORY_LABELS[post.category]}</td>
              <td className="bd-title">
                <Link to={to(post)}>{post.title}</Link> {mine(post)}
              </td>
              <td>{post.writerName}</td>
              <td className="bd-num">{day(post.createdAt)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

export default HandoverTable
