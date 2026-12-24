import { Link } from 'react-router'

const no = (id) => String(id).padStart(3, '0')
const day = (value) => value.slice(0, 10)
const to = (post) => `/board/notices/${post.id}`

// 공지사항 목록 표
function NoticeTable({ items }) {
  return (
    <table className="nv-tb">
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
            <td>
              <Link to={to(post)}>{post.title}</Link>
            </td>
            <td>{day(post.createdAt)}</td>
            <td>{no(post.id)}</td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}

export default NoticeTable
