import { Link } from 'react-router'

const no = (id) => String(id).padStart(3, '0')
const day = (value) => value.slice(0, 10)
const to = (post) => `/board/notices/${post.id}`

// 공지사항 목록 표
function NoticeTable({ items }) {
  return (
    <div className="bd-table-wrap">
      <table className="bd-table">
        <thead>
          <tr>
            <th>제목</th>
            <th>작성일</th>
            <th>번호</th>
          </tr>
        </thead>
        <tbody>
          {items.map((post) => (
            <tr key={post.id}>
              <td className="bd-title">
                <Link to={to(post)}>{post.title}</Link>
              </td>
              <td className="bd-num">{day(post.createdAt)}</td>
              <td className="bd-num">{no(post.id)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

export default NoticeTable
