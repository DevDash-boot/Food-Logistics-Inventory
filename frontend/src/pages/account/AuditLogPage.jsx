import { useEffect, useState } from 'react'
import { fetchAuditLogs } from '../../api/audit.js'
import { errorMessage } from '../../api/client.js'
import { useAuth } from '../../auth/useAuth.js'
import { Empty, ErrorText, Loading } from '../../components/PageState.jsx'
import { ACTION_LABELS, TARGET_LABELS, summaryText } from './auditLabels.js'
import './account.css'

const initial = { targetType: '', targetId: '', page: 0, size: 20, sort: 'id,desc' }

export default function AuditLogPage() {
  const { user } = useAuth()
  const [query, setQuery] = useState(initial)
  const [targetType, setTargetType] = useState('')
  const [result, setResult] = useState(null)
  const [error, setError] = useState('')

  useEffect(() => {
    let ignore = false
    fetchAuditLogs(query).then(
      (data) => { if (!ignore) setResult(data) },
      (e) => { if (!ignore) setError(errorMessage(e)) },
    )
    return () => { ignore = true }
  }, [query])

  function load(changes) {
    setResult(null)
    setError('')
    setQuery({ ...query, ...changes })
  }

  function search(event) {
    event.preventDefault()
    const id = new FormData(event.currentTarget).get('targetId')
    load({ targetType, targetId: targetType ? (id ?? '') : '', page: 0 })
  }

  function reset() {
    setTargetType('')
    load(initial)
  }

  return (
    <div className="account">
      <h1>감사 로그</h1>
      <p>{user.organizationName}에서 처리한 재고·상태 변경 이력입니다.</p>
      <form className="account-panel account-search" onSubmit={search} onReset={reset}>
        <label>대상
          <select value={targetType} onChange={(e) => setTargetType(e.target.value)}>
            <option value="">전체 대상</option>
            {Object.entries(TARGET_LABELS).map(([code, label]) => <option key={code} value={code}>{label}</option>)}
          </select>
        </label>
        <label>대상 번호
          <input name="targetId" type="number" min="1" disabled={!targetType}
            placeholder={targetType ? '번호 입력' : '대상을 먼저 선택'} />
        </label>
        <div className="account-actions">
          <button type="submit" className="account-primary">검색</button>
          <button type="reset">초기화</button>
        </div>
      </form>
      <div className="account-toolbar">
        <strong aria-live="polite">{result && '총 ' + result.totalElements.toLocaleString('ko-KR') + '건'}</strong>
        <select aria-label="정렬 기준" value={query.sort} onChange={(e) => load({ sort: e.target.value, page: 0 })}>
          <option value="id,desc">최근순</option>
          <option value="id,asc">오래된순</option>
        </select>
      </div>
      {error ? <ErrorText onRetry={() => load({})}>{error}</ErrorText>
        : !result ? <Loading />
        : !result.content.length ? <Empty>조건에 맞는 감사 로그가 없습니다.</Empty>
        : <>
          <table className="audit-table" aria-label="감사 로그 목록">
            <thead><tr><th>일시</th><th>처리자</th><th>행위</th><th>대상</th><th>변경 내용</th></tr></thead>
            <tbody>
              {result.content.map((log) => (
                <tr key={log.id}>
                  <td data-label="일시">{log.createdAt.slice(0, 19).replace('T', ' ')}</td>
                  <td data-label="처리자">{log.username}</td>
                  <td data-label="행위">{ACTION_LABELS[log.action] ?? log.action}</td>
                  <td data-label="대상">{TARGET_LABELS[log.targetType] ?? log.targetType} #{log.targetId}</td>
                  <td data-label="변경 내용">{summaryText(log.changeSummary)}</td>
                </tr>
              ))}
            </tbody>
          </table>
          {result.totalPages > 1 && <nav aria-label="감사 로그 페이지" className="account-pages">
            <button disabled={!query.page} onClick={() => load({ page: query.page - 1 })}>이전</button>
            {query.page + 1} / {result.totalPages}
            <button disabled={query.page + 1 >= result.totalPages} onClick={() => load({ page: query.page + 1 })}>다음</button>
          </nav>}
        </>}
    </div>
  )
}
