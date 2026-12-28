import { useEffect, useState } from 'react'
import { errorMessage } from '../../api/client.js'
import { fetchInboundOrders } from '../../api/inbound.js'
import { Link } from 'react-router'
import { useAuth } from '../../auth/useAuth.js'
import { hasRole, INBOUND_WORKERS } from '../../auth/roles.js'
import { statuses } from './receiving.js'
import './inbound.css'

const initialQuery = { supplierId: '', status: '', sort: 'id,desc', page: 0, size: 10 }

function InboundPage() {
  const { user } = useAuth()
  const [query, setQuery] = useState(initialQuery)
  const [result, setResult] = useState(null)
  const [error, setError] = useState('')

  useEffect(() => {
    // 검색 조건을 바꾼 뒤에 도착한 이전 응답은 무시한다.
    let ignore = false
    fetchInboundOrders(query)
      .then((data) => {
        if (ignore) return
        const lastPage = Math.max(0, data.totalPages - 1)
        if (query.page > lastPage) {
          setQuery({ ...query, page: lastPage })
          return
        }
        setResult(data)
      })
      .catch((e) => {
        if (!ignore) setError(errorMessage(e))
      })
    return () => {
      ignore = true
    }
  }, [query])

  function load(changes) {
    setError('')
    setResult(null)
    setQuery({ ...query, ...changes })
  }

  function search(event) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    load({ supplierId: form.get('supplierId'), page: 0 })
  }

  return (
    <div className="inbound">
      <div className="inbound-toolbar">
        <h1>입고 요청</h1>
        {hasRole(user, INBOUND_WORKERS) && <Link className="inbound-primary" to="/inbound/new">+ 입고 요청 등록</Link>}
      </div>
      <p>입고 번호를 선택하면 품목과 검수 결과를 확인할 수 있습니다.</p>

      <div className="inbound-filters">
        <div role="group" aria-label="입고 상태">
          {['', ...Object.keys(statuses)].map((status) => (
            <button
              key={status}
              type="button"
              aria-pressed={query.status === status}
              onClick={() => load({ status, page: 0 })}
            >
              {status ? statuses[status].label : '전체'}
            </button>
          ))}
        </div>
        <form onSubmit={search} onReset={() => load(initialQuery)}>
          <label>
            거래처 번호
            <input name="supplierId" inputMode="numeric" pattern="[1-9][0-9]*" maxLength={19}
              title="1 이상의 거래처 번호를 입력하세요." placeholder="번호 입력" />
          </label>
          <button type="submit">검색</button>
          <button type="reset">초기화</button>
        </form>
      </div>

      <div className="inbound-toolbar">
        <strong aria-live="polite">
          {query.supplierId && `거래처 #${query.supplierId} · `}
          {result && `총 ${result.totalElements.toLocaleString('ko-KR')}건`}
        </strong>
        <select aria-label="정렬 기준" value={query.sort} onChange={(e) => load({ sort: e.target.value, page: 0 })}>
          <option value="id,desc">최근 등록순</option>
          <option value="id,asc">오래된 등록순</option>
          <option value="expectedDate,asc">입고 예정일 빠른순</option>
          <option value="expectedDate,desc">입고 예정일 늦은순</option>
        </select>
      </div>

      {error ? (
        <div className="inbound-message" role="alert">
          <p className="form-error">{error}</p>
          <button type="button" onClick={() => load({})}>다시 시도</button>
        </div>
      ) : !result ? (
        <div className="inbound-message" role="status">입고 요청을 불러오는 중입니다.</div>
      ) : !result.content.length ? (
        <div className="inbound-message" role="status">
          {query.status || query.supplierId ? '조건에 맞는 입고 요청이 없습니다.' : '등록된 입고 요청이 없습니다.'}
        </div>
      ) : (
        <>
          <InboundTable orders={result.content} />
          {result.totalPages > 1 && (
            <nav className="inbound-pages" aria-label="입고 목록 페이지">
              <button disabled={query.page === 0} onClick={() => load({ page: query.page - 1 })}>이전</button>
              <span>{query.page + 1} / {result.totalPages}</span>
              <button disabled={query.page + 1 >= result.totalPages} onClick={() => load({ page: query.page + 1 })}>다음</button>
            </nav>
          )}
        </>
      )}
    </div>
  )
}

function InboundTable({ orders }) {
  return (
    <table aria-label="입고 요청 목록">
      <thead>
        <tr>
          <th>입고 번호</th>
          <th>거래처</th>
          <th>입고 예정일</th>
          <th>품목 수</th>
          <th>상태</th>
          <th>등록 일시</th>
        </tr>
      </thead>
      <tbody>
        {orders.map((order) => {
          const status = statuses[order.status]
          return (
            <tr key={order.inboundOrderId}>
              <td data-label="입고 번호"><Link to={`/inbound/${order.inboundOrderId}`}><strong>#{order.inboundOrderId}</strong></Link></td>
              <td data-label="거래처">{order.supplierName}</td>
              <td data-label="입고 예정일">{order.expectedDate}</td>
              <td data-label="품목 수">{order.lineCount}종</td>
              <td data-label="상태">
                <span className="badge" data-tone={status?.tone}>{status?.label ?? order.status}</span>
              </td>
              <td data-label="등록 일시">{order.createdAt?.slice(0, 16).replace('T', ' ')}</td>
            </tr>
          )
        })}
      </tbody>
    </table>
  )
}

export default InboundPage
