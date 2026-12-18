import { Link } from 'react-router'
import { CATEGORY_LABELS, STATUS_LABELS } from './labels.js'
import './board-views.css'

const day = (value) => value.slice(0, 10)
const to = (post) => `/board/handovers/${post.id}`

function Stamp({ post }) {
  return (
    <span className="bd-stamp" data-status={post.status}>
      {STATUS_LABELS[post.status]}
    </span>
  )
}

// 인수인계 목록. 시안마다 글을 놓는 방식이 완전히 다르다.
function HandoverViews({ design, items, category, userId }) {
  const mine = (post) => post.writerId === userId && <span className="bd-mine">내 글</span>

  if (['terminal', 'editorial', 'zen', 'guild', 'arcade', 'glacier', 'flap'].includes(design)) {
    return (
      <ul className={`bd-new-list bd-new-${design}`}>
        {items.map((post, index) => (
          <li key={post.id} data-status={post.status}>
            <Link to={to(post)}>
              <span className="bd-new-index">{String(index + 1).padStart(2, '0')}</span>
              <span className="bd-new-copy">
                <small>{CATEGORY_LABELS[post.category]} · {STATUS_LABELS[post.status]} · {day(post.createdAt)}</small>
                <strong>{post.title}</strong>
              </span>
              {mine(post)}
              <span className="bd-new-arrow" aria-hidden="true">↗</span>
            </Link>
          </li>
        ))}
      </ul>
    )
  }

  if (design === 'blueprint') {
    return (
      <ul className="hv-sheets">
        {items.map((post) => (
          <li key={post.id} data-status={post.status}>
            <Link to={to(post)}>
              <h3>{post.title}</h3>
              <dl className="hv-block">
                <div>
                  <dt>분류</dt>
                  <dd>{CATEGORY_LABELS[post.category]}</dd>
                </div>
                <div>
                  <dt>상태</dt>
                  <dd>
                    <Stamp post={post} />
                  </dd>
                </div>
                <div>
                  <dt>작성일</dt>
                  <dd>{day(post.createdAt)}</dd>
                </div>
              </dl>
            </Link>
          </li>
        ))}
      </ul>
    )
  }

  if (design === 'sticky') {
    return (
      <ul className="hv-notes">
        {items.map((post) => (
          <li
            key={post.id}
            data-category={post.category}
            data-status={post.status}
            style={{ '--tilt': `${((post.id % 5) - 2) * 1.2}deg` }}
          >
            <Link to={to(post)}>
              <small>{CATEGORY_LABELS[post.category]}</small>
              <h3>{post.title}</h3>
              <span className="hv-note-foot">
                <Stamp post={post} />
                <span>{day(post.createdAt)}</span>
                {mine(post)}
              </span>
            </Link>
          </li>
        ))}
      </ul>
    )
  }

  if (design === 'feed') {
    return (
      <ol className="hv-feed">
        {items.map((post) => (
          <li key={post.id} data-status={post.status}>
            <span className="hv-avatar" aria-hidden="true">
              {String(post.writerId).slice(-2)}
            </span>
            <Link to={to(post)}>
              <span className="hv-feed-top">
                <b>작성자 #{post.writerId}</b>
                <span>{day(post.createdAt)}</span>
                {mine(post)}
              </span>
              <h3>{post.title}</h3>
              <span className="hv-feed-tags">
                <span className="hv-chip">{CATEGORY_LABELS[post.category]}</span>
                <Stamp post={post} />
              </span>
            </Link>
          </li>
        ))}
      </ol>
    )
  }

  if (design === 'table') {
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

  return (
    <div className="hv-rack">
      {Object.entries(CATEGORY_LABELS)
        .filter(([code]) => !category || code === category)
        .map(([code, label]) => {
          const boxes = items.filter((post) => post.category === code)
          return (
            <section key={code} className="hv-bay" aria-label={`${label} 선반`}>
              <h2>
                {label}
                <b>{boxes.filter((post) => post.status === 'OPEN').length}</b>
              </h2>
              {boxes.length === 0 ? (
                <p>비어 있는 선반입니다.</p>
              ) : (
                <ul>
                  {boxes.map((post) => (
                    <li key={post.id}>
                      <Link to={to(post)} className="hv-box" data-status={post.status}>
                        <h3>{post.title}</h3>
                        <span className="hv-box-meta">
                          <Stamp post={post} />
                          <span>{day(post.createdAt)}</span>
                          {mine(post)}
                        </span>
                      </Link>
                    </li>
                  ))}
                </ul>
              )}
            </section>
          )
        })}
    </div>
  )
}

export default HandoverViews
