import { useEffect, useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { fetchOrders, fetchSummary } from '../../api/outbound.js'
import { STATUS_LABELS, formatDateTime } from './status.js'
import './outbound.css'

// 메뉴 4개는 같은 목록 화면이고, 보여 주는 상태만 다르다.
const STAGES = {
  all: {
    title: '출고 요청',
    guide: '모든 출고 요청을 봅니다. 번호를 누르면 다음 단계를 진행할 수 있습니다.',
    statuses: ['', ...Object.keys(STATUS_LABELS)],
  },
  allocation: {
    title: 'FEFO 할당',
    guide: '유통기한이 빠른 LOT부터 재고를 잡을 출고 요청입니다.',
    statuses: ['REQUESTED', 'WAITING_STOCK'],
  },
  picking: {
    title: '피킹',
    guide: '할당된 LOT를 창고에서 꺼낼 출고 요청입니다.',
    statuses: ['ALLOCATED', 'PICKING'],
  },
  inspection: {
    title: '출고 검수',
    guide: '피킹을 마쳐 검수와 출고 확정을 기다리는 출고 요청입니다.',
    statuses: ['INSPECTING'],
  },
}

function OutboundPage({ stage }) {
  const { title, guide, statuses } = STAGES[stage]
  const navigate = useNavigate()
  const [status, setStatus] = useState(statuses[0])
  const [from, setFrom] = useState('')
  const [to, setTo] = useState('')
  const [page, setPage] = useState(0)
  const [result, setResult] = useState(null)
  const [summary, setSummary] = useState(null)
  const [error, setError] = useState('')
  // 달력은 min/max로 막히지만 직접 입력하면 뒤집힐 수 있다.
  const invalidRange = Boolean(from && to && from > to)

  useEffect(() => {
    if (invalidRange) return
    // 조건을 빠르게 바꿨을 때 늦게 온 이전 응답은 버린다.
    let ignore = false
    fetchOrders({ status, from, to, page, size: 10, sort: 'id,desc' })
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
  }, [status, from, to, page, invalidRange])

  useEffect(() => {
    fetchSummary()
      .then(setSummary)
      .catch((e) => setError(e.message))
  }, [])

  const change = (setter) => (value) => {
    setter(value)
    setPage(0)
  }
  const selectStatus = change(setStatus)
  const openOrder = (e, id) => {
    // 번호 링크는 스스로 이동하고(Ctrl+클릭 포함), 글자를 드래그해 선택한 경우는 이동하지 않는다.
    if (e.target.closest('a') || window.getSelection()?.toString()) return
    navigate(`/outbound/orders/${id}`)
  }

  return (
    <>
      <div className="ob-head">
        <div>
          <h1>{title}</h1>
          <p className="ob-muted">{guide}</p>
        </div>
        {stage === 'all' && (
          <Link to="/outbound/new" className="ob-btn ob-btn-primary">
            + 출고 요청
          </Link>
        )}
      </div>

      {summary && (
        <div className="ob-chips" role="group" aria-label="상태">
          {statuses.map((value) => (
            <button
              key={value || 'all'}
              type="button"
              className="ob-chip"
              aria-pressed={status === value}
              onClick={() => selectStatus(value)}
            >
              {value ? STATUS_LABELS[value] : '전체'}
              {value && <b>{summary.statusCounts[value] ?? 0}</b>}
            </button>
          ))}
          {stage === 'all' && <span className="ob-muted">오늘 출고 예정 {summary.todayScheduled}건</span>}
        </div>
      )}

      <div className="ob-filter">
        <label>
          출고일
          <input type="date" value={from} max={to || undefined} onChange={(e) => change(setFrom)(e.target.value)} />
        </label>
        <label>
          ~
          <input type="date" value={to} min={from || undefined} onChange={(e) => change(setTo)(e.target.value)} />
        </label>
      </div>

      {invalidRange && (
        <p className="form-error" role="alert">
          시작일은 종료일보다 늦을 수 없습니다.
        </p>
      )}

      {error && (
        <p className="form-error" role="alert">
          {error}
        </p>
      )}

      {!result ? (
        !error && <p className="ob-muted">불러오는 중...</p>
      ) : result.content.length === 0 ? (
        <p className="ob-empty">조건에 맞는 출고 요청이 없습니다.</p>
      ) : (
        <div className="ob-table-wrap">
          <table className="ob-table ob-table-cards">
            <thead>
              <tr>
                <th>번호</th>
                <th>출고처</th>
                <th>출고일</th>
                <th className="ob-num">상품 수</th>
                <th className="ob-num">총 수량</th>
                <th>상태</th>
              </tr>
            </thead>
            <tbody>
              {result.content.map((order) => (
                <tr key={order.id} className="ob-row-link" onClick={(e) => openOrder(e, order.id)}>
                  <td data-label="번호">
                    <Link to={`/outbound/orders/${order.id}`}>#{order.id}</Link>
                  </td>
                  <td data-label="출고처">{order.customerName}</td>
                  <td data-label="출고일">{formatDateTime(order.requestedDate)}</td>
                  <td className="ob-num" data-label="상품 수">{order.lines.length}</td>
                  <td className="ob-num" data-label="총 수량">
                    {order.lines.reduce((sum, line) => sum + line.requestedQuantity, 0)}
                  </td>
                  <td data-label="상태">
                    <span className="ob-badge">{STATUS_LABELS[order.status]}</span>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {result && result.totalPages > 1 && (
        <div className="ob-pager">
          <button type="button" className="ob-btn" disabled={page === 0} onClick={() => setPage(page - 1)}>
            이전
          </button>
          <span>
            {page + 1} / {result.totalPages}
          </span>
          <button
            type="button"
            className="ob-btn"
            disabled={page + 1 >= result.totalPages}
            onClick={() => setPage(page + 1)}
          >
            다음
          </button>
        </div>
      )}
    </>
  )
}

export default OutboundPage
