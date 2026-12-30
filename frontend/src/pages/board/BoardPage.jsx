// [C 담당] 게시판 목록 화면(#124). kind가 'notices'면 공지사항, 'handovers'면 인수인계다.
import { useEffect, useState, useSyncExternalStore } from 'react'
import { Link, useSearchParams } from 'react-router'
import { errorMessage } from '../../api/client.js'
import { fetchHandovers, fetchNotices, fetchPinnedNotices } from '../../api/board.js'
import { useAuth } from '../../auth/useAuth.js'
import { Empty, ErrorText, Loading } from '../../components/PageState.jsx'
import BoardStats from './BoardStats.jsx'
import BoardTabs from './BoardTabs.jsx'
import Chips from './Chips.jsx'
import PostList from './PostList.jsx'
import PostPreview from './PostPreview.jsx'
import { CATEGORY_LABELS, STATUS_LABELS } from './labels.js'
import './board.css'

// 미리보기를 옆에 둘 수 있는 화면 폭
const WIDE = window.matchMedia('(min-width: 1200px)')

function useWide() {
  return useSyncExternalStore(
    (notify) => {
      WIDE.addEventListener('change', notify)
      return () => WIDE.removeEventListener('change', notify)
    },
    () => WIDE.matches,
  )
}

// 공지사항과 인수인계를 오갈 때 조건 초기화
function BoardPage({ kind }) {
  return <Board key={kind} kind={kind} />
}

function Board({ kind }) {
  const wide = useWide()
  const [selected, setSelected] = useState(null)
  const { user } = useAuth()
  const isNotice = kind === 'notices'
  const isAdmin = (user.roleCodes ?? []).includes('ORG_ADMIN')
  const [input, setInput] = useState('')
  const [keyword, setKeyword] = useState('')
  const [category, setCategory] = useState('')
  // 처리 상태와 고정 공지만 보기는 요약 카드에서도 바꾸므로 주소에 둔다
  const [params, setParams] = useSearchParams()
  const status = params.get('status') ?? ''
  const pinnedOnly = isNotice && params.get('only') === 'pinned'
  const filterKey = params.toString()
  const [paging, setPaging] = useState({ key: filterKey, page: 0 })
  const page = paging.key === filterKey ? paging.page : 0
  const setPage = (next) => setPaging({ key: filterKey, page: next })
  const setStatus = (value) => setParams(value ? { status: value } : {}, { replace: true })
  const [result, setResult] = useState(null)
  const [pinned, setPinned] = useState([])
  const [error, setError] = useState('')

  useEffect(() => {
    // 조건을 빠르게 바꿨을 때 늦게 온 이전 응답은 버린다.
    let ignore = false
    const query = { keyword, page, size: 12 }
    const request = isNotice ? fetchNotices(query) : fetchHandovers({ ...query, category, status })
    request
      .then((data) => {
        if (!ignore) {
          setResult(data)
          setError('')
        }
      })
      .catch((e) => !ignore && setError(errorMessage(e)))
    return () => {
      ignore = true
    }
  }, [isNotice, keyword, category, status, page])

  useEffect(() => {
    if (!isNotice) return
    fetchPinnedNotices()
      .then(setPinned)
      .catch((e) => setError(errorMessage(e)))
  }, [isNotice])

  function search(e) {
    e.preventDefault()
    setKeyword(input.trim())
    setPage(0)
  }

  const change = (setter) => (value) => {
    setter(value)
    setPage(0)
  }

  // 검색하지 않는 첫 쪽에서는 고정 공지를 위 띠로 보여 주므로 목록에서는 뺀다.
  const showPinned = isNotice && !pinnedOnly && !keyword && page === 0 && pinned.length > 0
  const items = result?.content.filter((post) => !(showPinned && post.pinned)) ?? []
  const canWrite = !isNotice || isAdmin
  const rows = pinnedOnly
    ? pinned.filter((post) => post.title.toLowerCase().includes(keyword.toLowerCase()))
    : showPinned
      ? [...pinned, ...items]
      : items
  const activeId = wide ? (rows.find((post) => post.id === selected) ?? rows[0])?.id : undefined
  // 고정 공지와 일반 공지의 상자 분리
  const groups = showPinned ? [pinned, items].filter((group) => group.length > 0) : [rows]

  return (
    <div className="bd">
      <div className="bd-top">
        <div>
          <h1>{isNotice ? '공지사항' : '인수인계'}</h1>
        </div>
        <div className="bd-top-actions">
          <BoardTabs />
          {canWrite && (
            <Link to={`/board/${kind}/new`} className="bd-btn bd-btn-main">
              {isNotice ? '공지 쓰기' : '인수인계 쓰기'}
            </Link>
          )}
        </div>
      </div>

      <BoardStats />

      <div className={activeId ? 'bd-split' : undefined}>
        <div className="bd-body">
        <div className="bd-card bd-filter">
          {pinnedOnly && (
            <p className="bd-note">
              고정 공지만 보고 있습니다.{' '}
              <Link to="/board/notices" className="bd-btn">
                전체 보기
              </Link>
            </p>
          )}
          {!isNotice && (
            <>
              <Chips
                label="분류"
                value={category}
                options={[['', '전체'], ...Object.entries(CATEGORY_LABELS)]}
                onChange={change(setCategory)}
              />
              <Chips
                label="처리 상태"
                value={status}
                options={[['', '모든 상태'], ...Object.entries(STATUS_LABELS)]}
                onChange={setStatus}
              />
            </>
          )}
          <form className="bd-search" onSubmit={search}>
            <input
              type="search"
              value={input}
              placeholder="제목으로 찾기"
              aria-label="제목 검색"
              onChange={(e) => setInput(e.target.value)}
            />
            <button type="submit" className="bd-btn">
              찾기
            </button>
          </form>
        </div>

        <ErrorText className="bd-gap">{error}</ErrorText>

        {!result ? (
          !error && <Loading />
        ) : rows.length === 0 ? (
          <Empty>
            {keyword || category || status
              ? '조건에 맞는 글이 없습니다. 검색어나 필터를 바꿔 보세요.'
              : isNotice
                ? '아직 공지가 없습니다.'
                : '아직 인수인계가 없습니다. 첫 글을 남겨 보세요.'}
          </Empty>
        ) : (
          <div className="bd-lists">
            {groups.map((group, index) => (
              <PostList
                key={index}
                kind={kind}
                items={group}
                userId={user.id}
                activeId={activeId}
                onSelect={wide ? setSelected : undefined}
              />
            ))}
          </div>
        )}

        {!pinnedOnly && result && result.totalPages > 1 && (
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
        {activeId && <PostPreview kind={kind} id={activeId} />}
      </div>
    </div>
  )
}

export default BoardPage
