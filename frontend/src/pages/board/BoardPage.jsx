// [C 담당] 게시판 목록 화면(#124). kind가 'notices'면 공지사항, 'handovers'면 인수인계다.
// 공지사항과 인수인계는 시안을 따로 골라 비교한다.
import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import { fetchHandovers, fetchNotices, fetchPinnedNotices } from '../../api/board.js'
import DesignSwitcher from '../../components/DesignSwitcher.jsx'
import { useDesign } from '../../components/useDesign.js'
import { useAuth } from '../../auth/useAuth.js'
import BoardTabs from './BoardTabs.jsx'
import HandoverViews from './HandoverViews.jsx'
import NoticeViews from './NoticeViews.jsx'
import { BOARD_DESIGNS } from './designs.js'
import { CATEGORY_LABELS, STATUS_LABELS } from './labels.js'
import './board.css'

const GUIDE = {
  notices: '조직 관리자가 알리는 공지입니다. 고정된 공지는 맨 위에 보입니다.',
  handovers: '다음 담당자가 이어받을 일을 남깁니다. 처리가 끝나면 상태를 바꿉니다.',
}

function BoardPage({ kind }) {
  const { user } = useAuth()
  const isNotice = kind === 'notices'
  const isAdmin = (user.roleCodes ?? []).includes('ORG_ADMIN')
  const [design, setDesign] = useDesign(`board-${kind}`, BOARD_DESIGNS)
  const [input, setInput] = useState('')
  const [keyword, setKeyword] = useState('')
  const [category, setCategory] = useState('')
  const [status, setStatus] = useState('')
  const [page, setPage] = useState(0)
  const [result, setResult] = useState(null)
  const [pinned, setPinned] = useState([])
  const [error, setError] = useState('')

  useEffect(() => {
    // 조건을 빠르게 바꿨을 때 늦게 온 이전 응답은 버린다.
    let ignore = false
    const query = { keyword, page, size: 12, sort: 'id,desc' }
    const request = isNotice ? fetchNotices(query) : fetchHandovers({ ...query, category, status })
    request
      .then((data) => {
        if (!ignore) {
          setResult(data)
          setError('')
        }
      })
      .catch((e) => !ignore && setError(e.message))
    return () => {
      ignore = true
    }
  }, [isNotice, keyword, category, status, page])

  useEffect(() => {
    if (!isNotice) return
    fetchPinnedNotices()
      .then(setPinned)
      .catch((e) => setError(e.message))
  }, [isNotice])

  function search(e) {
    e.preventDefault()
    setKeyword(input.trim())
    setPage(0)
  }

  const change = (setter) => (e) => {
    setter(e.target.value)
    setPage(0)
  }

  // 검색하지 않는 첫 쪽에서는 고정 공지를 위 띠로 보여 주므로 목록에서는 뺀다.
  const showPinned = isNotice && !keyword && page === 0 && pinned.length > 0
  const items = result?.content.filter((post) => !(showPinned && post.pinned)) ?? []
  const canWrite = !isNotice || isAdmin

  return (
    <div className="bd" data-design={design}>
      <div className="bd-top">
        <div>
          <h1>{isNotice ? '공지사항' : '인수인계'}</h1>
          <p>{GUIDE[kind]}</p>
        </div>
        <BoardTabs />
      </div>

      <div className="bd-body">
        {showPinned && (
          <div className="bd-pinned" aria-label="고정 공지">
            {pinned.map((post) => (
              <Link key={post.id} to={`/board/notices/${post.id}`}>
                {post.title}
              </Link>
            ))}
          </div>
        )}

        <form className="bd-search" onSubmit={search}>
          <input
            type="search"
            value={input}
            placeholder="제목으로 찾기"
            aria-label="제목 검색"
            onChange={(e) => setInput(e.target.value)}
          />
          {!isNotice && (
            <>
              <select value={category} aria-label="분류" onChange={change(setCategory)}>
                <option value="">모든 분류</option>
                {Object.entries(CATEGORY_LABELS).map(([code, label]) => (
                  <option key={code} value={code}>
                    {label}
                  </option>
                ))}
              </select>
              <select value={status} aria-label="처리 상태" onChange={change(setStatus)}>
                <option value="">모든 상태</option>
                {Object.entries(STATUS_LABELS).map(([code, label]) => (
                  <option key={code} value={code}>
                    {label}
                  </option>
                ))}
              </select>
            </>
          )}
          <button type="submit" className="bd-btn">
            찾기
          </button>
          {canWrite && (
            <Link to={`/board/${kind}/new`} className="bd-btn bd-btn-main">
              {isNotice ? '공지 쓰기' : '인수인계 쓰기'}
            </Link>
          )}
        </form>

        {error && (
          <p className="bd-error" role="alert">
            {error}
          </p>
        )}

        {!result ? (
          !error && <p className="bd-sub">불러오는 중...</p>
        ) : items.length === 0 ? (
          <p className="bd-empty">
            {keyword || category || status
              ? '조건에 맞는 글이 없습니다. 검색어나 필터를 바꿔 보세요.'
              : isNotice
                ? '아직 공지가 없습니다.'
                : '아직 인수인계가 없습니다. 첫 글을 남겨 보세요.'}
          </p>
        ) : isNotice ? (
          <NoticeViews design={design} items={items} />
        ) : (
          <HandoverViews design={design} items={items} category={category} userId={user.id} />
        )}

        {result && result.totalPages > 1 && (
          <div className="bd-pager">
            <button type="button" className="bd-btn" disabled={page === 0} onClick={() => setPage(page - 1)}>
              이전
            </button>
            <span>
              {page + 1} / {result.totalPages}
            </span>
            <button
              type="button"
              className="bd-btn"
              disabled={page + 1 >= result.totalPages}
              onClick={() => setPage(page + 1)}
            >
              다음
            </button>
          </div>
        )}
      </div>

      <DesignSwitcher options={BOARD_DESIGNS} value={design} onChange={setDesign} />
    </div>
  )
}

export default BoardPage
