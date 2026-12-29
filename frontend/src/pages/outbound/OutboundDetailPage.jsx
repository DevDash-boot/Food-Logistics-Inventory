import { useCallback, useEffect, useState } from 'react'
import { Link, useLocation, useNavigate, useParams } from 'react-router'
import { errorMessage } from '../../api/client.js'
import * as api from '../../api/outbound.js'
import { OUTBOUND_WORKERS, hasRole } from '../../auth/roles.js'
import { useAuth } from '../../auth/useAuth.js'
import AllocationPreview from './AllocationPreview.jsx'
import OutboundEditForm from './OutboundEditForm.jsx'
import OutboundHistory from './OutboundHistory.jsx'
import ShortReasonField from './ShortReasonField.jsx'
import { ErrorText, Loading } from '../../components/PageState.jsx'
import { CANCEL_REASON_LABELS, PRIORITY_LABELS, STATUS_LABELS, STATUS_TONES, autoReleasedAt, formatDateTime, stockPlace } from './status.js'
import './outbound.css'
import { confirmDialog, toast } from '../../components/feedback.js'

const STEPS = ['요청', '할당', '피킹', '검수', '출고']
// 상태별 현재 단계 번호
const STEP_OF = {
  REQUESTED: 0,
  WAITING_STOCK: 1,
  ALLOCATED: 2,
  PICKING: 2,
  INSPECTING: 3,
  SHIPPED: 4,
  CANCELLED: -1,
}

async function load(id) {
  const [order, allocations, task, history] = await Promise.all([
    api.fetchOrder(id),
    api.fetchAllocations(id),
    api.fetchPickingTask(id),
    // 이력을 못 읽어도 나머지는 보여 준다
    api.fetchHistory(id).catch(() => null),
  ])
  const shipment = order.status === 'SHIPPED' ? await api.fetchShipment(id).catch(() => null) : null
  return { order, allocations, task, history, shipment }
}

// LOT 번호에서 바로 출고처 추적
const lotLink = ({ lotNumber, inventoryLotId }) =>
  lotNumber ? <Link to={`/outbound/recalls?lot=${encodeURIComponent(lotNumber)}`}>{lotNumber}</Link> : `LOT ${inventoryLotId}`

function OutboundDetailPage() {
  const { id } = useParams()
  const navigate = useNavigate()
  // AI 도우미가 변경 양식을 열며 이동한 요청 번호
  const editRequest = useLocation().state?.orderId
  const { user } = useAuth()
  const canWork = hasRole(user, OUTBOUND_WORKERS)
  const [data, setData] = useState(null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [reason, setReason] = useState('')
  const [cancelReason, setCancelReason] = useState('CUSTOMER_REQUEST')
  const [cancelMemo, setCancelMemo] = useState('')
  const [editing, setEditing] = useState(false)
  // 변경 양식 옆에 보여 줄 오류
  const [editError, setEditError] = useState('')
  // 복사 버튼 아래에 보여 줄 오류
  const [copyError, setCopyError] = useState('')
  // 검수 영역에 보여 줄 오류
  const [inspectError, setInspectError] = useState('')
  // 피킹 라인별 입력값. 손대지 않은 라인은 할당 수량 그대로 보낸다.
  const [picks, setPicks] = useState({})

  const [preview, setPreview] = useState(null)

  const reload = useCallback(async () => setData(await load(id)), [id])

  useEffect(() => {
    let ignore = false
    load(id)
      .then((loaded) => !ignore && setData(loaded))
      .catch((e) => !ignore && setError(e.message))
    return () => {
      ignore = true
    }
  }, [id])

  useEffect(() => {
    if (editRequest === id) setEditing(true)
  }, [editRequest, id])

  // 상태를 바꾸는 요청은 모두 여기를 거치고, 끝나면 서버 상태를 다시 읽는다.
  async function run(action, { confirm, danger, done: message, showError = setError } = {}) {
    if (confirm && !(await confirmDialog(confirm, { danger }))) {
      return
    }
    setBusy(true)
    setError('')
    setEditError('')
    setInspectError('')
    setCopyError('')
    setPreview(null)
    let done = true
    try {
      await action()
      setReason('')
      toast(message)
    } catch (e) {
      done = false
      showError(errorMessage(e))
    }
    try {
      await reload()
    } catch (e) {
      setError(e.message)
    }
    setBusy(false)
    return done
  }

  async function saveEdit(action) {
    if (await run(action, { showError: setEditError, done: '출고 요청을 변경했습니다.' })) {
      setEditing(false)
    }
  }

  // 재고를 바꾸지 않는 조회라 화면을 다시 읽지 않는다
  async function showPreview() {
    setBusy(true)
    setError('')
    try {
      setPreview(await api.previewAllocation(id))
    } catch (e) {
      setError(errorMessage(e))
    }
    setBusy(false)
  }

  async function copy() {
    if (!await confirmDialog('출고처와 상품이 같은 새 출고 요청을 만들까요? 출고일은 가능한 가장 이른 날로 정해집니다.')) {
      return
    }
    setBusy(true)
    setCopyError('')
    try {
      navigate(`/outbound/orders/${(await api.copyOrder(id)).id}`)
    } catch (e) {
      setCopyError(errorMessage(e))
      setBusy(false)
    }
  }

  if (!data) {
    return error ? <ErrorText>{error}</ErrorText> : <Loading />
  }

  const { order, allocations, task, history, shipment } = data
  const { status } = order
  const step = STEP_OF[status]
  const activeAllocations = allocations.filter((a) => a.status !== 'RELEASED')
  const hasAllocated = allocations.some((a) => a.status === 'ALLOCATED')
  const beforeAllocation = status === 'REQUESTED' || status === 'WAITING_STOCK'
  const releasedAt = status === 'REQUESTED' ? autoReleasedAt(history) : null
  const editable = canWork && status !== 'SHIPPED' && status !== 'CANCELLED'
  const allocatedTotal = task ? task.lines.reduce((sum, line) => sum + line.allocatedQuantity, 0) : 0
  // 시작과 완료를 묶음 단위로만 받는 작업
  const inWave = task?.waveId != null
  const pickedTotal = task ? task.lines.reduce((sum, line) => sum + (line.quantity ?? 0), 0) : 0
  const shortTotal = allocatedTotal - pickedTotal

  // 같은 LOT의 줄 구분용 입력란 이름
  const lotName = (line) => {
    const duplicated = task.lines.filter((l) => l.inventoryLotId === line.inventoryLotId).length > 1
    return `${line.lotNumber ?? `LOT ${line.inventoryLotId}`}${duplicated ? ` ${stockPlace(line) ?? line.pickSequence}` : ''}`
  }
  const pickOf = (line) => picks[line.id] ?? { quantity: String(line.allocatedQuantity), shortReason: '' }
  const setPick = (line, patch) => setPicks({ ...picks, [line.id]: { ...pickOf(line), ...patch } })

  function completePicking() {
    return run(async () => {
      await api.completePicking(
        task.id,
        task.lines.map((line) => {
          const pick = pickOf(line)
          return {
            pickingLineId: line.id,
            quantity: pick.quantity === '' ? null : Number(pick.quantity),
            shortReason: pick.shortReason.trim() || null,
          }
        }),
      )
      setPicks({})
    }, { done: '피킹을 완료했습니다.' })
  }

  const button = (label, onClick, kind = '') => (
    <button type="button" className={`ob-btn ${kind}`} disabled={busy} onClick={onClick}>
      {label}
    </button>
  )

  const failReasonInput = (
    <input
      className="ob-input"
      placeholder="불합격 사유"
      aria-label="불합격 사유"
      value={reason}
      onChange={(e) => setReason(e.target.value)}
    />
  )

  return (
    <div className="ol">
      <div className="ob-head">
        <div>
          <h1>
            #{order.id} {order.customerName} <span className="badge" data-tone={STATUS_TONES[status]}>{STATUS_LABELS[status]}</span>
          </h1>
          <p className="ob-muted">
            출고일 {formatDateTime(order.requestedDate)} · 우선순위 {PRIORITY_LABELS[order.priority] ?? order.priority}
          </p>
          {releasedAt && (
            <p className="ob-muted">재고 부족으로 {formatDateTime(releasedAt)}에 할당이 해제됐습니다. 재고를 확인하고 다시 할당해 주세요.</p>
          )}
          {status === 'CANCELLED' && order.cancelReason && (
            <p className="ob-muted">
              취소 사유 {CANCEL_REASON_LABELS[order.cancelReason] ?? order.cancelReason}
              {order.cancelMemo && ` · ${order.cancelMemo}`}
            </p>
          )}
        </div>
        <div className="ob-row">
          <Link to="/outbound" className="ob-btn">
            목록
          </Link>
          {status === 'SHIPPED' && (
            <Link to={`/outbound/orders/${id}/statement`} className="ob-btn">
              명세서 인쇄
            </Link>
          )}
          {canWork && button('복사', copy)}
          {editable && !editing && button('변경', () => setEditing(true))}
        </div>
      </div>
      <ErrorText>{copyError}</ErrorText>

      {status !== 'CANCELLED' && (
        <ol className="ob-steps">
          {STEPS.map((label, index) => (
            <li
              key={label}
              className={index < step ? 'done' : index === step ? 'current' : ''}
              aria-current={index === step ? 'step' : undefined}
            >
              {label}
            </li>
          ))}
        </ol>
      )}

      {editing && editable && (
        <OutboundEditForm
          key={order.id}
          order={order}
          priorityOnly={!beforeAllocation || hasAllocated}
          busy={busy}
          serverError={editError}
          onSave={saveEdit}
          onClose={() => {
            setEditing(false)
            setEditError('')
          }}
        />
      )}

      <section className="ob-section">
        <h2>요청 상품</h2>
        <div className="ob-table-wrap">
          <table className="ob-table">
            <thead>
              <tr>
                <th>상품</th>
                <th className="ob-num">요청 수량</th>
                {beforeAllocation && <th className="ob-num">가용 수량</th>}
              </tr>
            </thead>
            <tbody>
              {order.lines.map((line) => (
                <tr key={line.id}>
                  <td>{line.productName}</td>
                  <td className="ob-num">{line.requestedQuantity}</td>
                  {beforeAllocation && <td className="ob-num">{line.availableQuantity ?? '-'}</td>}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>

      {preview && preview.outboundOrderId === order.id && beforeAllocation && (
        <AllocationPreview preview={preview} lines={order.lines} />
      )}

      {activeAllocations.length > 0 && (
        <section className="ob-section">
          <h2>FEFO 할당 결과</h2>
          <div className="ob-table-wrap">
            <table className="ob-table">
              <thead>
                <tr>
                  <th>상품</th>
                  <th>LOT</th>
                  <th className="ob-num">할당 수량</th>
                </tr>
              </thead>
              <tbody>
                {activeAllocations.map((allocation) => (
                  <tr key={allocation.id}>
                    <td>{order.lines.find((line) => line.id === allocation.outboundLineId)?.productName ?? '-'}</td>
                    <td>{lotLink(allocation)}</td>
                    <td className="ob-num">{allocation.quantity}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      )}

      {task && (
        <section className="ob-section">
          <h2>피킹</h2>
          <div className="ob-table-wrap">
            <table className="ob-table ob-table-cards">
              <thead>
                <tr>
                  <th className="ob-num">동선 순서</th>
                  <th>위치</th>
                  <th>상품</th>
                  <th>LOT</th>
                  <th>유통기한</th>
                  <th className="ob-num">할당 수량</th>
                  <th>피킹 수량</th>
                  <th>부족 사유</th>
                </tr>
              </thead>
              <tbody>
                {task.lines.map((line) => (
                  <tr key={line.id}>
                    <td className="ob-num" data-label="동선 순서">{line.pickSequence}</td>
                    <td data-label="위치">{stockPlace(line) ?? '-'}</td>
                    <td data-label="상품">{line.productName}</td>
                    <td data-label="LOT">{line.lotNumber ?? `LOT ${line.inventoryLotId}`}</td>
                    <td data-label="유통기한">{line.expirationDate ?? '-'}</td>
                    <td className="ob-num" data-label="할당 수량">{line.allocatedQuantity}</td>
                    {canWork && status === 'PICKING' && task.pickingStatus === 'IN_PROGRESS' && !inWave ? (
                      <>
                        <td data-label="피킹 수량">
                          <input
                            className="ob-input"
                            type="number"
                            min="0"
                            max={line.allocatedQuantity}
                            aria-label={`${lotName(line)} 피킹 수량`}
                            value={pickOf(line).quantity}
                            onChange={(e) => setPick(line, { quantity: e.target.value })}
                          />
                        </td>
                        <td data-label="부족 사유" className="ob-reason">
                          {Number(pickOf(line).quantity) < line.allocatedQuantity && (
                            <ShortReasonField
                              label={lotName(line)}
                              value={pickOf(line).shortReason}
                              onChange={(shortReason) => setPick(line, { shortReason })}
                            />
                          )}
                        </td>
                      </>
                    ) : (
                      <>
                        <td data-label="피킹 수량">{line.quantity ?? '-'}</td>
                        <td data-label="부족 사유">{line.shortReason ?? ''}</td>
                      </>
                    )}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      )}

      {canWork && inWave && (status === 'ALLOCATED' || status === 'PICKING') && (
        <p className="ob-muted" role="status">
          묶음 #{task.waveId}에 속한 작업입니다. <Link to="/outbound/picking">피킹 화면</Link>에서 묶음 단위로 처리해 주세요.
        </p>
      )}

      {status !== 'INSPECTING' && <ErrorText className="ob-section">{error || inspectError}</ErrorText>}

      {canWork && beforeAllocation && (
        <div className="ob-actions">
          <select
            className="ob-input"
            aria-label="취소 사유"
            value={cancelReason}
            onChange={(e) => setCancelReason(e.target.value)}
          >
            {Object.entries(CANCEL_REASON_LABELS).map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </select>
          <input
            className="ob-input"
            aria-label="취소 메모"
            placeholder={cancelReason === 'OTHER' ? '취소 메모 (필수)' : '취소 메모 (선택)'}
            maxLength={500}
            value={cancelMemo}
            onChange={(e) => setCancelMemo(e.target.value)}
          />
          {button(
            '요청 취소',
            () =>
              run(() => api.cancelOrder(id, cancelReason, cancelMemo.trim() || null), {
                confirm: '이 출고 요청을 취소할까요?',
                danger: true,
                done: '출고 요청을 취소했습니다.',
              }),
            'ob-btn-danger',
          )}
          {!hasAllocated && button('할당 미리보기', showPreview)}
          {hasAllocated
            ? button('할당 해제', () => run(() => api.releaseOrder(id), { confirm: '잡아 둔 재고를 풀까요?', done: '할당을 해제했습니다.' }))
            : button('FEFO 할당', () => run(() => api.allocateOrder(id), { done: '할당을 처리했습니다.' }), 'ob-btn-primary')}
        </div>
      )}

      {canWork && status === 'ALLOCATED' && task && (
        <div className="ob-actions">
          {button('할당 해제', () => run(() => api.releaseOrder(id), { confirm: '잡아 둔 재고를 풀까요?', done: '할당을 해제했습니다.' }))}
          {!inWave && button('피킹 시작', () => run(() => api.startPicking(task.id), { done: '피킹을 시작했습니다.' }), 'ob-btn-primary')}
        </div>
      )}

      {canWork && status === 'PICKING' && task?.pickingStatus === 'ON_HOLD' && (
        <p className="ob-notice" role="status">
          검수 불합격으로 보류 중입니다. 상품을 확인한 뒤 보류를 해제해 주세요.
        </p>
      )}

      {canWork && status === 'PICKING' && task && (
        <div className="ob-actions">
          {task.pickingStatus !== 'IN_PROGRESS' &&
            button('리콜 LOT 할당 해제', () =>
              run(() => api.releaseOrder(id), { confirm: '리콜된 LOT가 있을 때만 풀 수 있습니다. 잡아 둔 재고를 풀까요?', done: '할당을 해제했습니다.' }),
            )}
          {task.pickingStatus === 'PENDING' &&
            !inWave &&
            button('피킹 시작', () => run(() => api.startPicking(task.id), { done: '피킹을 시작했습니다.' }), 'ob-btn-primary')}
          {task.pickingStatus === 'IN_PROGRESS' && !inWave && button('피킹 완료', completePicking, 'ob-btn-primary')}
          {task.pickingStatus === 'ON_HOLD' && (
            <>
              {button('보류 해제', () => run(() => api.resumePicking(task.id), { done: '보류를 해제했습니다.' }), 'ob-btn-primary')}
            </>
          )}
        </div>
      )}

      {canWork && status === 'INSPECTING' && (
        <>
          <section className="ob-section">
            <h2>출고 검수</h2>
            {order.inspectionResult === 'PASSED' ? (
              <>
                <p role="status">검수에 합격했습니다.{pickedTotal > 0 && ' 아래에서 출고를 확정해 주세요.'}</p>
                <p className="ob-muted">불합격으로 정정하면 처음부터 다시 피킹합니다.</p>
                <div className="ob-actions">
                  {failReasonInput}
                  {button(
                    '불합격으로 정정',
                    () =>
                      run(
                        () => api.inspectOrder(id, 'FAILED', reason),
                        {
                          showError: setInspectError,
                          confirm: '합격을 불합격으로 바꿀까요? 입력한 피킹 수량이 지워지고 다시 피킹해야 합니다.',
                          danger: true,
                          done: '검수 불합격으로 정정했습니다.',
                        },
                      ),
                    'ob-btn-danger',
                  )}
                </div>
              </>
            ) : (
              <div className="ob-actions">
                {failReasonInput}
                {button('검수 불합격', () => run(() => api.inspectOrder(id, 'FAILED', reason), { done: '검수 불합격을 기록했습니다.', showError: setInspectError }), 'ob-btn-danger')}
                {button('불합격 후 보류', () => run(() => api.inspectOrder(id, 'FAILED', reason, true), { done: '불합격 후 보류했습니다.', showError: setInspectError }), 'ob-btn-danger')}
                {button('검수 합격', () => run(() => api.inspectOrder(id, 'PASSED', null), { confirm: '검수 합격으로 기록할까요?', done: '검수 합격으로 기록했습니다.', showError: setInspectError }))}
              </div>
            )}
            <ErrorText>{inspectError}</ErrorText>
          </section>

          <section className="ob-section">
            <h2>출고 확정</h2>
            {task && pickedTotal === 0 ? (
              <>
                <p className="ob-notice" role="status">실제로 담은 상품이 없어 확정할 수 없습니다. 할당을 해제해 주세요.</p>
                <div className="ob-actions">
                  {button('할당 해제', () => run(() => api.releaseOrder(id), { confirm: '잡아 둔 재고를 풀까요?', done: '할당을 해제했습니다.' }))}
                </div>
              </>
            ) : (
              <>
                <p>
                  실출고 <b>{pickedTotal}</b>개 (할당 {allocatedTotal}개)
                  {shortTotal > 0 && ` · 덜 담은 ${shortTotal}개는 출고 가능 재고로 돌아가고 실사할 재고에 표시됩니다`}
                </p>
                <p className="ob-muted">확정하면 재고가 차감되며 되돌릴 수 없습니다.</p>
                <div className="ob-actions">
                  {button(
                    '출고 확정',
                    () =>
                      run(
                        () => api.confirmOrder(id),
                        { confirm: `실출고 ${pickedTotal}개를 확정할까요? 확정하면 되돌릴 수 없습니다.`, done: '출고를 확정했습니다.' },
                      ),
                    'ob-btn-primary',
                  )}
                </div>
              </>
            )}
          </section>
        </>
      )}

      {status === 'INSPECTING' && <ErrorText className="ob-section">{error}</ErrorText>}

      {status === 'SHIPPED' && !shipment && <ErrorText className="ob-section">출고 확정 결과를 불러오지 못했습니다.</ErrorText>}
      {shipment && (
        <section className="ob-section">
          <h2>출고 확정 결과</h2>
          <p>
            {formatDateTime(shipment.shippedAt)}에 {shipment.confirmedByName ? `${shipment.confirmedByName}님이 ` : ''}출고를 확정했습니다. 실출고{' '}
            <b>{shipment.lines.reduce((sum, line) => sum + line.quantity, 0)}</b>개
          </p>
          <div className="ob-table-wrap">
            <table className="ob-table">
              <thead>
                <tr>
                  <th>LOT</th>
                  <th>위치</th>
                  <th className="ob-num">실출고 수량</th>
                </tr>
              </thead>
              <tbody>
                {shipment.lines.map((line, index) => (
                  <tr key={index}>
                    <td>{lotLink(line)}</td>
                    <td>{line.locationCode ?? '-'}</td>
                    <td className="ob-num">{line.quantity}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      )}

      <OutboundHistory history={history} />
    </div>
  )
}

export default OutboundDetailPage
