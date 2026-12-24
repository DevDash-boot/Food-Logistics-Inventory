import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import { fetchOrders, fetchSummary } from '../../api/outbound.js'
import DesignSwitcher from '../../components/DesignSwitcher.jsx'
import { useDesign } from '../../components/useDesign.js'
import OutboundViews from './OutboundViews.jsx'
import PickingTaskBoard from './PickingTaskBoard.jsx'
import { OUTBOUND_DESIGNS } from './designs.js'
import { STATUS_LABELS } from './status.js'
import './outbound.css'
import './outbound-views.css'

// 메뉴 5개는 같은 목록 화면이고, 보여 주는 상태만 다르다.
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
  confirmation: {
    title: '출고 확정',
    guide: '검수를 마친 출고 요청을 확정합니다. 확정하면 재고가 차감되고 되돌릴 수 없습니다.',
    statuses: ['INSPECTING', 'SHIPPED'],
  },
}

function OutboundPage({ stage }) {
  const { title, guide, statuses } = STAGES[stage]
  const [design, setDesign] = useDesign('outbound', OUTBOUND_DESIGNS)
  const [status, setStatus] = useState(statuses[0])
  const [from, setFrom] = useState('')
  const [to, setTo] = useState('')
  const [page, setPage] = useState(0)
  const [result, setResult] = useState(null)
  const [summary, setSummary] = useState(null)
  const [error, setError] = useState('')
  // 피킹 작업이 바뀌면 올려서 목록과 건수를 다시 읽는다.
  const [reloadKey, setReloadKey] = useState(0)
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
  }, [status, from, to, page, invalidRange, reloadKey])

  useEffect(() => {
    fetchSummary()
      .then(setSummary)
      .catch((e) => setError(e.message))
  }, [reloadKey])

  const change = (setter) => (value) => {
    setter(value)
    setPage(0)
  }
  const selectStatus = change(setStatus)

  return (
    <div className="ol" data-design={design}>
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
        {stage === 'picking' && (
          <Link to="/outbound/picking/manage" className="ob-btn">
            피킹 관리
          </Link>
        )}
      </div>

      {stage === 'picking' && (
        <>
          <PickingTaskBoard onChanged={() => setReloadKey((key) => key + 1)} />
          <h2>피킹 대상 출고 요청</h2>
        </>
      )}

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
          <input type="date" aria-label="시작 출고일" value={from} max={to || undefined} onChange={(e) => change(setFrom)(e.target.value)} />
        </label>
        <label>
          ~
          <input type="date" aria-label="종료 출고일" value={to} min={from || undefined} onChange={(e) => change(setTo)(e.target.value)} />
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
        <OutboundViews design={design} orders={result.content} statuses={statuses} />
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
      <DesignSwitcher options={OUTBOUND_DESIGNS} value={design} onChange={setDesign} />
    </div>
  )
}

export default OutboundPage
