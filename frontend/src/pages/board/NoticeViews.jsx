import { Link } from 'react-router'
import './board-views.css'

const no = (id) => String(id).padStart(3, '0')
const day = (value) => value.slice(0, 10)

// 공지사항 목록. 시안마다 모양이 다르다.
function NoticeViews({ design, items }) {
  const to = (post) => `/board/notices/${post.id}`

  if (['terminal', 'editorial', 'zen', 'guild', 'arcade', 'glacier', 'flap'].includes(design)) {
    return (
      <ul className={`bd-new-list bd-new-${design}`}>
        {items.map((post, index) => (
          <li key={post.id}>
            <Link to={to(post)}>
              <span className="bd-new-index">{String(index + 1).padStart(2, '0')}</span>
              <span className="bd-new-copy">
                <small>{post.pinned ? '중요 공지' : '운영 공지'} · {day(post.createdAt)}</small>
                <strong>{post.title}</strong>
              </span>
              <span className="bd-new-arrow" aria-hidden="true">↗</span>
            </Link>
          </li>
        ))}
      </ul>
    )
  }

  if (design === 'blueprint') {
    return (
      <table className="nv-bp">
        <thead>
          <tr>
            <th>번호</th>
            <th>공지명</th>
            <th>작성일</th>
          </tr>
        </thead>
        <tbody>
          {items.map((post) => (
            <tr key={post.id}>
              <td>{no(post.id)}</td>
              <td>
                <Link to={to(post)}>{post.title}</Link>
              </td>
              <td>{day(post.createdAt)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    )
  }

  if (design === 'sticky') {
    return (
      <ul className="nv-paper">
        {items.map((post) => (
          <li key={post.id} style={{ '--tilt': `${((post.id % 5) - 2) * 0.9}deg` }}>
            <Link to={to(post)}>
              <h3>{post.title}</h3>
              <small>{day(post.createdAt)}</small>
            </Link>
          </li>
        ))}
      </ul>
    )
  }

  if (design === 'feed') {
    return (
      <ul className="nv-cards">
        {items.map((post) => (
          <li key={post.id}>
            <Link to={to(post)}>
              <span className="nv-badge">공지</span>
              <h3>{post.title}</h3>
              <small>{day(post.createdAt)}</small>
            </Link>
          </li>
        ))}
      </ul>
    )
  }

  if (design === 'table') {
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

  return (
    <ul className="nv-rack">
      {items.map((post) => (
        <li key={post.id}>
          <Link to={to(post)}>
            <span className="nv-date">
              <b>{post.createdAt.slice(8, 10)}</b>
              <small>{post.createdAt.slice(0, 7)}</small>
            </span>
            <h3>{post.title}</h3>
          </Link>
        </li>
      ))}
    </ul>
  )
}

export default NoticeViews
