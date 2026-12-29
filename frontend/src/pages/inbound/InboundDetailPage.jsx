import { ErrorText, Loading } from '../../components/PageState.jsx'
import { useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { cancelInspection, cancelOrder, confirmOrder, fetchOrder } from '../../api/inbound.js'
import { errorMessage } from '../../api/client.js'
import { hasRole, INBOUND_WORKERS } from '../../auth/roles.js'
import { useAuth } from '../../auth/useAuth.js'
import { statuses } from './receiving.js'
import { useResource } from './useResource.js'
import OrderForm from './OrderForm.jsx'
import InspectionForm from './InspectionForm.jsx'
import InspectionAction from './InspectionAction.jsx'

const dateTime = (value) => value?.slice(0, 16).replace('T', ' ')
const results = { PASSED: '합격', PARTIAL_PASS: '부분 합격', FAILED: '불합격' }

export default function InboundDetailPage({ inspection = false }) {
  const { id } = useParams()
  return /^[1-9]\d*$/.test(id) ? <Detail key={id} id={id} inspection={inspection} /> : <Link to="/inbound">입고 목록으로 돌아가기</Link>
}

function Detail({ id, inspection }) {
  const navigate = useNavigate()
  const { user } = useAuth()
  const { data: order, error, reload } = useResource(fetchOrder, id)
  const [mode, setMode] = useState('')
  const [busy, setBusy] = useState(false)
  const [failure, setFailure] = useState('')
  const [notice, setNotice] = useState('')

  function saved(message) {
    setNotice(message)
    setMode('')
    setFailure('')
    reload()
  }

  async function action(confirming) {
    const prompt = confirming ? '합격 수량 ' + passed + '개를 적치 대기로 확정할까요?' : '입고 요청을 취소할까요? 취소 후에는 검수할 수 없습니다.'
    if (busy || !window.confirm(prompt)) return
    setBusy(true)
    setNotice('')
    try {
      if (confirming) await confirmOrder(id)
      else await cancelOrder(id)
      saved(confirming ? '입고를 확정했습니다. 적치 완료 후 가용 재고에 반영됩니다.' : '입고 요청을 취소했습니다.')
    } catch (e) {
      setFailure(errorMessage(e))
      if (e.status === 409) reload()
    } finally {
      setBusy(false)
    }
  }

  async function undoInspection() {
    if (busy || !window.confirm('검수 시작을 취소할까요? 입고 요청 상태로 돌아가 수정하거나 취소할 수 있습니다.')) return
    setBusy(true)
    setNotice('')
    try {
      await cancelInspection(id)
      saved('검수 시작을 취소했습니다.')
    } catch (e) {
      setFailure(errorMessage(e))
      if (e.status === 409) reload()
    } finally {
      setBusy(false)
    }
  }

  const canWrite = hasRole(user, INBOUND_WORKERS)
  const requested = canWrite && order?.status === 'REQUESTED'
  const canConfirm = canWrite && ['PASSED', 'PARTIAL_PASSED'].includes(order?.status)
  if (requested && mode === 'edit') {
    return <OrderForm order={order} onClose={() => setMode('')} onSaved={saved} />
  }
  if (inspection && canWrite && order?.status === 'INSPECTING') {
    return <InspectionForm order={order} onClose={() => navigate('/inbound/' + id)}
      onSaved={() => navigate('/inbound/' + id, { replace: true })} />
  }

  const rows = order?.lineDetailRes ?? []
  // 상세 응답은 LOT마다 예정 수량과 품목 실수량을 반복한다.
  const groups = Object.values(Object.groupBy(rows, (row) => row.inboundLineId))
  const missingCount = groups.filter(([line]) => line.receivedQuantity === 0).length
  const passed = rows.reduce((sum, row) => sum + (row.passQuantity ?? 0), 0)
  const failed = rows.reduce((sum, row) => sum + (row.failQuantity ?? 0), 0)
  const status = statuses[order?.status]

  return (
    <div className="inbound">
      <div className="receiving-actions">
        <Link to="/inbound">← 입고 요청 목록</Link>
        <Link to={order?.status === 'INSPECTING' ? '/inbound/inspection?status=INSPECTING' : '/inbound/inspection'}>입고 검수 목록</Link>
      </div>
      {notice && <p role="status">{notice}</p>}
      <ErrorText>{failure}</ErrorText>
      {error ? <ErrorText onRetry={reload}>{error}</ErrorText>
        : !order ? <Loading />
        : <>
          <div className="inbound-toolbar">
            <h1>입고 상세 #{id} <span className="badge" data-tone={status?.tone}>{status?.label ?? order.status}</span></h1>
            {requested && <div className="receiving-actions">
              <button disabled={busy} onClick={() => action(false)}>요청 취소</button>
              <button disabled={busy} onClick={() => setMode('edit')}>수정</button>
              <InspectionAction order={order} disabled={busy} reload={reload} />
            </div>}
            {canWrite && order.status === 'INSPECTING' && <div className="receiving-actions">
              <button disabled={busy} onClick={undoInspection}>검수 시작 취소</button>
              <InspectionAction order={order} reload={reload} />
            </div>}
          </div>
          {['PUTAWAY_PENDING', 'COMPLETED'].includes(order.status) &&
            <p><Link to={'/inbound/putaway?orderId=' + id}>이 입고의 적치 작업 보기 →</Link></p>}
          <div className="receiving-card receiving-grid">
            <div>거래처<strong>{order.supplierName}</strong></div>
            <div>입고 예정일<strong>{order.expectedDate}</strong></div>
            <div>등록 일시<strong>{dateTime(order.createdAt)}</strong></div>
          </div>
          <div className="inbound-toolbar">
            <h2>입고 품목 · {groups.length}건</h2>
            {missingCount > 0 && <span className="badge" data-tone="warn">미도착 {missingCount}건</span>}
            {passed + failed > 0 && <strong>합격 {passed}개 · 불합격 {failed}개</strong>}
          </div>
          {groups.map((lots) => <ProductDetail key={lots[0].inboundLineId} lots={lots} />)}
          {canConfirm && <div className="inbound-toolbar">
            <span>합격분만 적치 대기로 전환합니다.</span>
            <button className="inbound-primary" disabled={busy} onClick={() => action(true)}>입고 확정</button>
          </div>}
          {failed > 0 && <p>불합격 수량은 입고 확정에서 제외됩니다.{' '}
            <Link to="/inbound/quality-holds">격리 재고 확인</Link> · <Link to="/inbound/return-to-supplier">반송 이력</Link>
          </p>}
        </>}
    </div>
  )
}

function ProductDetail({ lots }) {
  const line = lots[0]
  return (
    <section className="receiving-card">
      <div className="inbound-toolbar">
        <h2>{line.productName} · #{line.productId}</h2>
        <strong>예정 {line.expectedQuantity}개 · {line.receivedQuantity == null ? '미검수' : line.receivedQuantity === 0 ? '미도착 · 실입고 0개' : '실입고 ' + line.receivedQuantity + '개'}</strong>
      </div>
      {line.missingReason && <div className="receiving-lot">
        <p className="receiving-missing-reason">미도착 사유 · {line.missingReason}</p>
      </div>}
      {lots.filter((lot) => lot.inspectionId != null).map((lot) => (
        <div key={lot.inspectionId} className="receiving-lot">
          <div className="inbound-toolbar">
            <strong>{lot.lotNumber || '검수 #' + lot.inspectionId} · {results[lot.result]}</strong>
            <span>실입고 {lot.lotReceivedQuantity}개 · 합격 {lot.passQuantity}개 · 불합격 {lot.failQuantity}개</span>
          </div>
          <div className="receiving-grid">
            <div>제조일시<strong>{dateTime(lot.manufactureDate)}</strong></div>
            <div>소비기한<strong>{dateTime(lot.expirationDate)}</strong></div>
            <div>온도 · 검수자<strong>{lot.temperature == null ? '미기록' : lot.temperature + '℃'} · {lot.inspectorName}</strong></div>
          </div>
          {lot.reason && <p className="form-error">불합격 사유 · {lot.reason}</p>}
        </div>
      ))}
    </section>
  )
}
