import { useState } from 'react'
import { Link, useLocation, useParams } from 'react-router'
import { errorMessage } from '../../api/client.js'
import { completeTask, fetchDestinations, fetchTask, holdTask, startTask } from '../../api/putaway.js'
import { hasRole, PUTAWAY_WORKERS } from '../../auth/roles.js'
import { useAuth } from '../../auth/useAuth.js'
import { useResource } from './useResource.js'
import { storage } from './receiving.js'
import { completionRequest, taskStates, timeLabel, units } from './putaway.js'
import './inbound.css'
import './putaway.css'

export default function PutawayDetailPage() {
  const { taskId } = useParams()
  const { search } = useLocation()
  return (
    <div className="inbound putaway">
      <Link to={'/inbound/putaway' + search}>← 적치 작업 목록</Link>
      {/^[1-9]\d*$/.test(taskId) ? <TaskDetail key={taskId} id={taskId} /> : <p role="alert">잘못된 작업 번호입니다.</p>}
    </div>
  )
}

function TaskDetail({ id }) {
  const { user } = useAuth()
  const { data: task, error, reload } = useResource(fetchTask, id)
  const [busy, setBusy] = useState(false)
  const [notice, setNotice] = useState('')
  const [failure, setFailure] = useState('')
  const canWrite = hasRole(user, PUTAWAY_WORKERS)

  async function run(action, message) {
    if (busy) return
    setBusy(true)
    setNotice('')
    setFailure('')
    try {
      await action()
      setNotice(message)
      reload()
    } catch (e) {
      // 다른 작업자가 먼저 처리했거나 응답이 유실된 경우 재전송하지 않고 최신 이력을 확인한다.
      if (e.status === 0 || e.status >= 500) {
        setFailure('처리 결과를 확인하지 못했습니다. 다시 작업하기 전에 잔량과 이력을 확인하세요.')
        reload()
      } else {
        setFailure(errorMessage(e))
        if ([400, 404, 409].includes(e.status)) reload()
      }
    } finally {
      setBusy(false)
    }
  }

  const state = taskStates[task?.status]
  return (
    <>
      {notice && <p className="receiving-card" role="status">{notice}</p>}
      {failure && <p className="form-error" role="alert">{failure}</p>}
      {error ? <div role="alert" className="inbound-message">{error} <button onClick={reload}>다시 시도</button></div>
        : !task ? <p role="status">적치 작업을 불러오는 중입니다.</p>
        : <>
          <div className="inbound-toolbar">
            <h1>적치 작업 #{task.taskId} <span className="badge" data-tone={state?.tone}>{state?.label ?? task.status}</span></h1>
            <div className="receiving-actions">
              <button disabled={busy} onClick={reload}>새로고침</button>
              {canWrite && ['PENDING', 'ON_HOLD'].includes(task.status) &&
                <button className="inbound-primary" disabled={busy}
                  onClick={() => run(() => startTask(id), task.status === 'PENDING' ? '작업을 시작했습니다.' : '작업을 재개했습니다.')}>
                  {task.status === 'PENDING' ? '작업 시작' : '작업 재개'}
                </button>}
            </div>
          </div>
          <section className="receiving-card">
            <div className="inbound-toolbar">
              <h2>{task.productName} · 상품 #{task.productId}</h2>
              <Link to={'/inbound/' + task.inboundOrderId}>입고 #{task.inboundOrderId} 보기</Link>
            </div>
            <div className="receiving-grid">
              <div>LOT 번호<strong>{task.lotNumber}</strong></div>
              <div>보관 유형<strong>{storage[task.storageType]}</strong></div>
              <div>제조일 / 소비기한<strong>{task.manufacturedDate} / {task.expirationDate}</strong></div>
              <div>작업 담당자<strong>{task.assigneeName || '미배정'}</strong></div>
              <div>생성 일시<strong>{timeLabel(task.createdAt)}</strong></div>
              <div>시작 일시<strong>{timeLabel(task.startedAt)}</strong></div>
              {task.completedAt && <div>완료 일시<strong>{timeLabel(task.completedAt)}</strong></div>}
            </div>
            <div className="putaway-total">
              <span>예정 {units(task.plannedQuantity)} · 완료 {units(task.completedQuantity)}</span>
              <strong>잔량 {units(task.remainingQuantity)}</strong>
            </div>
            <progress aria-label="적치 진행률" value={task.completedQuantity} max={task.plannedQuantity} />
            {task.holdReason && <div className="receiving-lot">
              <strong>{task.status === 'ON_HOLD' ? '보류 사유' : '최근 보류 사유'} · {task.holdReason}</strong>
              <small>{task.heldStaffName} · {timeLabel(task.heldAt)}</small>
            </div>}
          </section>
          {canWrite && task.status === 'IN_PROGRESS' && <TaskActions task={task} busy={busy} run={run} />}
          <h2 className="inbound-toolbar">위치별 적치 이력 · {task.lines.length}건</h2>
          {!task.lines.length ? <p className="inbound-message">아직 적치한 수량이 없습니다.</p>
            : <table aria-label="위치별 적치 이력">
              <thead><tr><th>창고 / 위치</th><th>적치 수량</th><th>처리 후 잔량</th><th>처리자</th><th>처리 일시</th></tr></thead>
              <tbody>
                {task.lines.map((line) => (
                  <tr key={line.lineId}>
                    <td data-label="창고 / 위치">{line.warehouseName} · {line.locationCode}</td>
                    <td data-label="적치 수량">{units(line.quantity)}</td>
                    <td data-label="처리 후 잔량">{units(line.remainingQuantity)}</td>
                    <td data-label="처리자">{line.processorName}</td>
                    <td data-label="처리 일시">{timeLabel(line.createdAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>}
        </>}
    </>
  )
}

function TaskActions({ task, busy, run }) {
  const [holding, setHolding] = useState(false)

  function hold(event) {
    event.preventDefault()
    const reason = new FormData(event.currentTarget).get('reason').trim()
    if (reason) run(() => holdTask(task.taskId, reason), '적치 작업을 보류했습니다.')
  }

  return (
    <section className="receiving-card">
      <div className="inbound-toolbar">
        <h2>{holding ? '작업 보류' : '위치별 적치'}</h2>
        <button disabled={busy} onClick={() => setHolding(!holding)}>{holding ? '돌아가기' : '작업 보류'}</button>
      </div>
      {holding ? <form className="receiving-form" onSubmit={hold}>
        <label>보류 사유
          <input name="reason" disabled={busy} required maxLength={1000} pattern=".*\S.*"
            title="공백을 제외한 사유를 입력하세요." placeholder="예시) 냉장 위치 여유 공간 확인" />
        </label>
        <button type="submit" disabled={busy}>보류 확정</button>
      </form> : <PlacementForm task={task} busy={busy} run={run} />}
    </section>
  )
}

function PlacementForm({ task, busy, run }) {
  const { data: locations, error, reload } = useResource(fetchDestinations, task.storageType)
  const [locationId, setLocationId] = useState('')
  const [quantity, setQuantity] = useState('')
  const [warning, setWarning] = useState('')
  const location = locations?.find((item) => String(item.id) === locationId)
  const max = location && Math.min(task.remainingQuantity, location.remainingCapacity)

  function submit(event) {
    event.preventDefault()
    try {
      const body = completionRequest(task, location, quantity)
      const description = location.warehouseName + ' · ' + location.code + '에 ' + units(body.quantity)
      if (!window.confirm(description + '를 적치할까요? 처리 즉시 재고에 반영됩니다.')) return
      run(() => completeTask(task.taskId, body), description + '를 적치했습니다.')
    } catch (e) {
      setWarning(errorMessage(e))
    }
  }

  if (error) return <div role="alert">{error} <button onClick={reload}>위치 다시 조회</button></div>
  if (!locations) return <p role="status">보관 위치를 확인하는 중입니다.</p>
  if (!locations.length) return <p role="status">여유 공간이 있는 {storage[task.storageType]} 위치가 없습니다. <button onClick={reload}>위치 다시 조회</button></p>

  return (
    <form className="receiving-form" onSubmit={submit}>
      <div className="receiving-grid">
        <label>창고 / 보관 위치
          <select required value={locationId} disabled={busy} onChange={(e) => {
            setLocationId(e.target.value)
            setQuantity('')
            setWarning('')
          }}>
            <option value="">위치 선택</option>
            {locations.map((item) => <option key={item.id} value={item.id}>
              {item.warehouseName} · {item.code} (여유 {units(item.remainingCapacity)})
            </option>)}
          </select>
        </label>
        <label>적치 수량{location && ' · 최대 ' + units(max)}
          <input type="number" required min="1" max={max} disabled={busy || !location}
            value={quantity} onChange={(e) => setQuantity(e.target.value)} />
        </label>
      </div>
      {warning && <p className="form-error" role="alert">{warning}</p>}
      <div className="putaway-total">
        <span aria-live="polite">{location && Number.isInteger(Number(quantity)) && quantity > 0 && quantity <= max
          ? '처리 후 잔량 ' + units(task.remainingQuantity - quantity) : '적치한 수량만 재고에 반영됩니다.'}</span>
        <div className="receiving-actions">
          <button type="button" disabled={busy || !location} onClick={() => setQuantity(String(max))}>최대 수량</button>
          <button type="submit" disabled={busy || !location}>{busy ? '처리 중…' : '적치 확정'}</button>
        </div>
      </div>
    </form>
  )
}
