import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import { errorMessage } from '../../api/client.js'
import { fetchLot } from '../../api/inventory.js'
import { fetchRecalls, registerRecall, releaseRecall, traceLot } from '../../api/outbound.js'
import { ADMIN, hasRole } from '../../auth/roles.js'
import { useAuth } from '../../auth/useAuth.js'
import { Empty, ErrorText, Loading } from '../../components/PageState.jsx'
import { STATUS_LABELS, formatDateTime } from './status.js'
import './outbound.css'

// 목록 응답에는 LOT 번호가 없어 추적 조회로 채운다
async function loadRecalls() {
  const recalls = await fetchRecalls()
  return Promise.all(
    recalls.map(async (recall) => ({
      ...recall,
      lotNumber: (await traceLot(recall.lotId).catch(() => null))?.lotNumber,
    })),
  )
}

const orderLink = (id) => <Link to={`/outbound/orders/${id}`}>출고 #{id}</Link>

// LOT 출고처 추적과 리콜 등록·해제
function RecallPage() {
  const { user } = useAuth()
  const isAdmin = hasRole(user, ADMIN)
  const [recalls, setRecalls] = useState(null)
  const [lotNumber, setLotNumber] = useState('')
  const [trace, setTrace] = useState(null)
  const [reason, setReason] = useState('')
  // 등록 직후 알려 주는 아직 나가지 않은 요청
  const [pending, setPending] = useState(null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    let ignore = false
    loadRecalls()
      .then((rows) => !ignore && setRecalls(rows))
      .catch((e) => !ignore && setError(e.message))
    return () => {
      ignore = true
    }
  }, [])

  async function run(action) {
    setBusy(true)
    setError('')
    try {
      await action()
    } catch (e) {
      setError(errorMessage(e))
    }
    setBusy(false)
  }

  const search = (event) => {
    event.preventDefault()
    run(async () => {
      setTrace(null)
      setPending(null)
      const lot = await fetchLot(lotNumber.trim())
      setTrace(await traceLot(lot.lotId))
    })
  }

  const register = (event) => {
    event.preventDefault()
    if (!window.confirm(`${trace.lotNumber}을(를) 리콜로 등록할까요? 등록하면 이 LOT는 출고할 수 없습니다.`)) return
    run(async () => {
      const result = await registerRecall(trace.lotId, reason.trim())
      setPending(result.pendingOrders)
      setReason('')
      setRecalls(await loadRecalls())
    })
  }

  const release = (recall) => {
    if (!window.confirm(`${recall.lotNumber ?? `LOT ${recall.lotId}`} 리콜을 해제할까요?`)) return
    run(async () => {
      await releaseRecall(recall.id)
      setPending(null)
      setRecalls(await loadRecalls())
    })
  }

  const recalled = trace && recalls?.some((recall) => recall.lotId === trace.lotId)

  return (
    <div className="ol">
      <div className="ob-head">
        <div>
          <h1>LOT 리콜·추적</h1>
          <p className="ob-muted">LOT가 나간 출고처를 찾고, 문제가 있는 LOT의 출고를 막습니다.</p>
        </div>
      </div>

      <ErrorText>{error}</ErrorText>

      <section className="ob-section">
        <h2>출고처 추적</h2>
        <form className="ob-filter" onSubmit={search}>
          <label>
            LOT 번호
            <input required value={lotNumber} placeholder="LOT-20261229-1" onChange={(e) => setLotNumber(e.target.value)} />
          </label>
          <button type="submit" className="ob-btn ob-btn-primary" disabled={busy || !lotNumber.trim()}>
            추적
          </button>
        </form>

        {trace &&
          (trace.shipments.length === 0 ? (
            <Empty>{trace.lotNumber}은(는) 아직 출고된 곳이 없습니다.</Empty>
          ) : (
            <div className="ob-table-wrap">
              <table className="ob-table">
                <thead>
                  <tr>
                    <th>출고 요청</th>
                    <th>출고처</th>
                    <th className="ob-num">수량</th>
                    <th>출고 시각</th>
                  </tr>
                </thead>
                <tbody>
                  {trace.shipments.map((shipment) => (
                    <tr key={shipment.outboundOrderId}>
                      <td>{orderLink(shipment.outboundOrderId)}</td>
                      <td>{shipment.customerName}</td>
                      <td className="ob-num">{shipment.quantity}</td>
                      <td>{formatDateTime(shipment.shippedAt)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          ))}

        {trace && isAdmin && !recalled && (
          <form className="ob-actions" onSubmit={register}>
            <input
              className="ob-input"
              required
              maxLength={255}
              aria-label="리콜 사유"
              placeholder="리콜 사유"
              value={reason}
              onChange={(e) => setReason(e.target.value)}
            />
            <button type="submit" className="ob-btn ob-btn-danger" disabled={busy || !reason.trim()}>
              {trace.lotNumber} 리콜 등록
            </button>
          </form>
        )}

        {pending && (
          <p role="status">
            리콜로 등록했습니다.
            {pending.length === 0
              ? ' 이 LOT를 잡고 있는 출고 요청은 없습니다.'
              : ' 아래 요청은 이 LOT를 잡고 있으니 할당을 해제해 주세요.'}
          </p>
        )}
        {pending?.map((order) => (
          <p key={order.outboundOrderId}>
            {orderLink(order.outboundOrderId)} · {order.customerName} · {STATUS_LABELS[order.status]} · {order.quantity}개
          </p>
        ))}
      </section>

      <section className="ob-section">
        <h2>리콜 중인 LOT</h2>
        {!recalls ? (
          !error && <Loading />
        ) : recalls.length === 0 ? (
          <Empty>리콜 중인 LOT가 없습니다.</Empty>
        ) : (
          <div className="ob-table-wrap">
            <table className="ob-table">
              <thead>
                <tr>
                  <th>LOT</th>
                  <th>사유</th>
                  <th>등록 시각</th>
                  {isAdmin && <th />}
                </tr>
              </thead>
              <tbody>
                {recalls.map((recall) => (
                  <tr key={recall.id}>
                    <td>{recall.lotNumber ?? `LOT ${recall.lotId}`}</td>
                    <td>{recall.reason}</td>
                    <td>{formatDateTime(recall.createdAt)}</td>
                    {isAdmin && (
                      <td>
                        <button type="button" className="ob-btn" disabled={busy} onClick={() => release(recall)}>
                          리콜 해제
                        </button>
                      </td>
                    )}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </div>
  )
}

export default RecallPage
