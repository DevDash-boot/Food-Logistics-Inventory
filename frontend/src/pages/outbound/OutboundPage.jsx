import { useEffect, useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import { errorMessage } from '../../api/client.js'
import { allocateBatch, fetchOrders, fetchShippedOn, fetchSummary } from '../../api/outbound.js'
import { OUTBOUND_WORKERS, hasRole } from '../../auth/roles.js'
import { useAuth } from '../../auth/useAuth.js'
import BatchResult from './BatchResult.jsx'
import OutboundTable from './OutboundTable.jsx'
import { Empty, ErrorText, Loading } from '../../components/PageState.jsx'
import PickingTaskBoard from './PickingTaskBoard.jsx'
import { DUE_LABELS, IN_PROGRESS, OPEN_ORDER_SORT, ORDER_SORT, STAGE_STATUSES, STATUS_LABELS, countOf, toDateInput } from './status.js'
import './outbound.css'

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
    statuses: STAGE_STATUSES.allocation,
  },
  picking: {
    title: '피킹',
    guide: '할당된 LOT를 창고에서 꺼낼 출고 요청입니다.',
    statuses: STAGE_STATUSES.picking,
  },
  inspection: {
    title: '출고 검수',
    guide: '피킹을 마쳐 검수와 출고 확정을 기다리는 출고 요청입니다.',
    statuses: STAGE_STATUSES.inspection,
  },
  confirmation: {
    title: '출고 확정',
    guide: '검수를 마친 출고 요청을 확정합니다. 확정하면 재고가 차감되고 되돌릴 수 없습니다.',
    statuses: ['INSPECTING', 'SHIPPED'],
  },
}

// 출고 요청 화면 위의 요약 카드. 이름과 기준은 3D 메인 화면과 같다
const KPIS = [
  { label: '오늘 출고 예정', count: (summary) => summary.todayScheduled },
  { label: '처리 중 출고', count: (summary) => countOf(summary, IN_PROGRESS) },
  { label: '할당 대기', tone: 'warn', count: (summary) => countOf(summary, STAGE_STATUSES.allocation) },
  { label: '피킹', tone: 'info', count: (summary) => countOf(summary, STAGE_STATUSES.picking) },
  { label: '출고 검수', tone: 'warn', count: (summary) => countOf(summary, STAGE_STATUSES.inspection) },
]

function OutboundPage({ stage }) {
  const { title, guide, statuses } = STAGES[stage]
  const { user } = useAuth()
  // 납기 조건은 대시보드에서 바로 들어올 수 있게 주소에 둔다
  const [params, setParams] = useSearchParams()
  const due = params.get('due') in DUE_LABELS ? params.get('due') : ''
  const [status, setStatus] = useState(statuses[0])
  const [urgent, setUrgent] = useState(false)
  const [from, setFrom] = useState('')
  const [to, setTo] = useState('')
  const [page, setPage] = useState(0)
  const [result, setResult] = useState(null)
  const [summary, setSummary] = useState(null)
  const [shipped, setShipped] = useState(null)
  const [error, setError] = useState('')
  // 피킹 작업이 바뀌면 올려서 목록과 건수를 다시 읽는다.
  const [reloadKey, setReloadKey] = useState(0)
  // 일괄 할당으로 고른 요청과 결과
  const [selected, setSelected] = useState([])
  const [batch, setBatch] = useState(null)
  const [busy, setBusy] = useState(false)
  const canBatch = stage === 'allocation' && hasRole(user, OUTBOUND_WORKERS)
  // 달력은 min/max로 막히지만 직접 입력하면 뒤집힐 수 있다.
  const invalidRange = Boolean(from && to && from > to)

  useEffect(() => {
    if (invalidRange) return
    // 조건을 빠르게 바꿨을 때 늦게 온 이전 응답은 버린다.
    let ignore = false
    const sort = IN_PROGRESS.includes(status) ? OPEN_ORDER_SORT : ORDER_SORT
    fetchOrders({ status, priority: urgent ? 'HIGH' : '', from, to, dueFilter: due, page, size: 10, sort })
      .then((data) => {
        if (!ignore) {
          setResult(data)
          setError('')
          // 조건이 바뀌어 없어진 쪽에서 마지막 쪽으로 옮긴다
          setPage((current) => Math.min(current, Math.max(data.totalPages - 1, 0)))
        }
      })
      .catch((e) => !ignore && setError(e.message))
    return () => {
      ignore = true
    }
  }, [status, urgent, from, to, due, page, invalidRange, reloadKey])

  useEffect(() => {
    fetchSummary()
      .then(setSummary)
      .catch((e) => setError(e.message))
  }, [reloadKey])

  useEffect(() => {
    if (stage !== 'all') return
    fetchShippedOn(toDateInput(new Date()))
      .then(setShipped)
      .catch((e) => setError(e.message))
  }, [stage])

  // 조건이나 쪽이 바뀌면 보이지 않는 요청이 남지 않게 선택을 비운다
  const movePage = (next) => {
    setSelected([])
    setPage(next)
  }
  const change = (setter) => (value) => {
    setter(value)
    movePage(0)
  }
  const select = (ids, on) =>
    setSelected((current) => [...current.filter((id) => !ids.includes(id)), ...(on ? ids : [])])

  async function allocateSelected() {
    if (!window.confirm(`선택한 ${selected.length}건을 긴급 우선, 출고일 순으로 할당할까요?`)) return
    setBusy(true)
    setError('')
    try {
      setBatch(await allocateBatch(selected))
      setSelected([])
      setReloadKey((key) => key + 1)
    } catch (e) {
      setError(errorMessage(e))
    }
    setBusy(false)
  }
  const selectStatus = change(setStatus)
  const selectUrgent = change(setUrgent)
  const selectDue = change((value) => setParams(value ? { due: value } : {}, { replace: true }))

  return (
    <div className="ol">
      <div className="ob-head">
        <div>
          <h1>{title}</h1>
          <p className="ob-muted">{guide}</p>
        </div>
        {stage === 'all' && hasRole(user, OUTBOUND_WORKERS) && (
          <Link to="/outbound/new" className="ob-btn ob-btn-primary">
            + 출고 요청
          </Link>
        )}
        {stage === 'picking' && hasRole(user, OUTBOUND_WORKERS) && (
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

      {stage === 'all' && (
        <section className="kpis ol-kpis" aria-label="요약">
          <div className="kpi" data-tone="ok">
            <small>오늘 출고</small>
            <strong>{shipped ? `${shipped.orders.toLocaleString('ko-KR')}건` : '-'}</strong>
            {shipped && <span>{shipped.quantity.toLocaleString('ko-KR')}개</span>}
          </div>
          {KPIS.map(({ label, tone, count }) => (
            <div key={label} className="kpi" data-tone={tone}>
              <small>{label}</small>
              <strong>{summary ? `${count(summary) ?? 0}건` : '-'}</strong>
            </div>
          ))}
        </section>
      )}

      <div className="ob-panel">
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
            <small className="ob-muted">전체 기간 주문 건수</small>
          </div>
        )}

        <div className="ob-filter">
          <label>
            납기
            <select className="ob-input" value={due} onChange={(e) => selectDue(e.target.value)}>
              <option value="">전체</option>
              {Object.entries(DUE_LABELS).map(([value, label]) => (
                <option key={value} value={value}>
                  {label}
                </option>
              ))}
            </select>
          </label>
          <label>
            출고일
            <input type="date" aria-label="시작 출고일" value={from} max={to || undefined} onChange={(e) => change(setFrom)(e.target.value)} />
          </label>
          <label>
            ~
            <input type="date" aria-label="종료 출고일" value={to} min={from || undefined} onChange={(e) => change(setTo)(e.target.value)} />
          </label>
          <div className="ob-chips ob-priority-chips" role="group" aria-label="우선순위">
            {[false, true].map((value) => (
              <button
                key={String(value)}
                type="button"
                className="ob-chip"
                aria-pressed={urgent === value}
                onClick={() => selectUrgent(value)}
              >
                {value ? '긴급' : '전체'}
              </button>
            ))}
          </div>
        </div>
      </div>

      <ErrorText>{invalidRange && '시작일은 종료일보다 늦을 수 없습니다.'}</ErrorText>
      <ErrorText>{error}</ErrorText>

      {canBatch && (
        <div className="ob-row ob-batch">
          <button
            type="button"
            className="ob-btn ob-btn-primary"
            disabled={busy || selected.length === 0 || selected.length > 50}
            onClick={allocateSelected}
          >
            일괄 할당 ({selected.length}건)
          </button>
          <span className="ob-muted">한 번에 50건까지 할당합니다.</span>
        </div>
      )}
      {canBatch && batch && <BatchResult batch={batch} onClose={() => setBatch(null)} />}

      {!result ? (
        !error && <Loading />
      ) : result.content.length === 0 ? (
        <Empty>조건에 맞는 출고 요청이 없습니다.</Empty>
      ) : (
        <OutboundTable orders={result.content} selected={canBatch ? selected : undefined} onSelect={select} />
      )}

      {result && result.totalPages > 1 && (
        <div className="ob-pager">
          <button type="button" className="ob-btn" disabled={page === 0} onClick={() => movePage(page - 1)}>
            이전
          </button>
          <span>
            {page + 1} / {result.totalPages}
          </span>
          <button
            type="button"
            className="ob-btn"
            disabled={page + 1 >= result.totalPages}
            onClick={() => movePage(page + 1)}
          >
            다음
          </button>
        </div>
      )}
    </div>
  )
}

export default OutboundPage
