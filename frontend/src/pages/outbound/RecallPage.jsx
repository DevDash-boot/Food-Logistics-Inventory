import { useEffect, useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import { errorMessage } from '../../api/client.js'
import { fetchRecalls, registerRecall, releaseRecall, searchLots, traceLot } from '../../api/outbound.js'
import { ADMIN, hasRole } from '../../auth/roles.js'
import { useAuth } from '../../auth/useAuth.js'
import { confirmDialog, toast } from '../../components/feedback.js'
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
  // 다른 화면의 LOT 번호에서 넘어온 값
  const linkedLot = useSearchParams()[0].get('lot') ?? ''
  const [lotNumber, setLotNumber] = useState(linkedLot)
  const [candidates, setCandidates] = useState([])
  const [trace, setTrace] = useState(null)
  const [reason, setReason] = useState('')
  // 등록 직후 알려 주는 아직 나가지 않은 요청
  const [pending, setPending] = useState(null)
  const [error, setError] = useState('')
  // 누른 버튼 옆에 보여 줄 오류
  const [failure, setFailure] = useState(null)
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

  async function run(action, at = 'trace') {
    setBusy(true)
    setError('')
    setFailure(null)
    try {
      await action()
    } catch (e) {
      setFailure({ at, text: errorMessage(e) })
    }
    setBusy(false)
  }

  const showTrace = (lotId) =>
    run(async () => {
      setTrace(null)
      setPending(null)
      setTrace(await traceLot(lotId))
    })

  // 입력한 일부 글자가 들어간 LOT 후보
  useEffect(() => {
    let ignore = false
    const timer = setTimeout(() => {
      searchLots(lotNumber.trim())
        .then((lots) => !ignore && setCandidates(lots))
        .catch((e) => !ignore && setFailure({ at: 'trace', text: errorMessage(e) }))
    }, 250)
    return () => {
      ignore = true
      clearTimeout(timer)
    }
  }, [lotNumber])

  // LOT 번호를 눌러 넘어온 경우 바로 추적
  useEffect(() => {
    if (!linkedLot) return
    let ignore = false
    searchLots(linkedLot)
      .then(async (lots) => {
        const lot = lots.find((item) => item.lotNumber === linkedLot)
        const found = lot && (await traceLot(lot.lotId))
        if (!ignore && found) setTrace(found)
      })
      .catch((e) => !ignore && setFailure({ at: 'trace', text: errorMessage(e) }))
    return () => {
      ignore = true
    }
  }, [linkedLot])

  // 번호가 같거나 후보가 하나면 바로 추적
  const search = (event) => {
    event.preventDefault()
    const keyword = lotNumber.trim()
    run(async () => {
      const lots = await searchLots(keyword)
      setCandidates(lots)
      const lot = lots.find((item) => item.lotNumber === keyword) ?? (lots.length === 1 ? lots[0] : null)
      setTrace(null)
      setPending(null)
      if (lot) setTrace(await traceLot(lot.lotId))
      else if (lots.length === 0) setFailure({ at: 'trace', text: '일치하는 LOT가 없습니다.' })
    })
  }

  // 목록에서 고른 LOT의 바로 추적
  const pick = (lot) => {
    setLotNumber(lot.lotNumber)
    showTrace(lot.lotId)
  }

  const register = async (event) => {
    event.preventDefault()
    if (!(await confirmDialog(`${trace.lotNumber}을(를) 리콜로 등록할까요? 등록하면 이 LOT는 출고할 수 없습니다.`, { danger: true }))) return
    run(async () => {
      const result = await registerRecall(trace.lotId, reason.trim())
      setPending(result.pendingOrders)
      setReason('')
      toast('리콜로 등록했습니다.')
      setRecalls(await loadRecalls())
    }, 'register')
  }

  const release = async (recall, at) => {
    if (!await confirmDialog(`${recall.lotNumber ?? `LOT ${recall.lotId}`} 리콜을 해제할까요?`)) return
    run(async () => {
      await releaseRecall(recall.id)
      setPending(null)
      toast('리콜을 해제했습니다.')
      setRecalls(await loadRecalls())
    }, at)
  }

  const failureAt = (at) => <ErrorText>{failure?.at === at && failure.text}</ErrorText>

  const recalled = trace && recalls?.find((recall) => recall.lotId === trace.lotId)

  return (
    <div className="ol">
      <div className="ob-head">
        <div>
          <h1>LOT 리콜·추적</h1>
        </div>
      </div>

      <ErrorText>{error}</ErrorText>

      <div className="rc-columns">
        <section className="ob-section ob-block">
          <h2>리콜 중인 LOT</h2>
          {failureAt('list')}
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
                    {isAdmin && <th />}
                  </tr>
                </thead>
                <tbody>
                  {recalls.map((recall) => (
                    <tr key={recall.id}>
                      <td>
                        {recall.lotNumber ? (
                          <button type="button" className="rc-lot" disabled={busy} onClick={() => pick(recall)}>
                            {recall.lotNumber}
                          </button>
                        ) : (
                          `LOT ${recall.lotId}`
                        )}
                      </td>
                      <td className="rc-reason">
                        {recall.reason}
                        <small className="ob-muted">{formatDateTime(recall.createdAt)}</small>
                      </td>
                      {isAdmin && (
                        <td>
                          <button type="button" className="ob-btn" disabled={busy} onClick={() => release(recall, 'list')}>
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

        <section className="ob-section ob-block">
          <h2>출고처 추적</h2>
          <form className="ob-filter" onSubmit={search}>
            <label>
              LOT 번호
              <input value={lotNumber} placeholder="번호 일부만 입력해도 됩니다" onChange={(e) => setLotNumber(e.target.value)} />
            </label>
            <button type="submit" className="ob-btn ob-btn-primary" disabled={busy || !lotNumber.trim()}>
              추적
            </button>
          </form>
          {failureAt('trace')}

          {candidates.length > 0 && (
            <ul className="rc-candidates" aria-label="LOT 후보">
              {candidates.map((lot) => (
                <li key={lot.lotId}>
                  <button type="button" aria-pressed={trace?.lotId === lot.lotId} disabled={busy} onClick={() => pick(lot)}>
                    <b>{lot.lotNumber}</b>
                    <span>{lot.productName}</span>
                    <small>{lot.shippedCount ? `출고 ${lot.shippedCount}건` : '출고 없음'}</small>
                  </button>
                </li>
              ))}
            </ul>
          )}

          {recalled && (
            <div className="ob-notice rc-banner" role="status">
              <span>
                {trace.lotNumber}은(는) 리콜 중입니다. ({recalled.reason})
              </span>
              {isAdmin && (
                <button type="button" className="ob-btn ob-btn-danger" disabled={busy} onClick={() => release(recalled, 'trace')}>
                  리콜 해제
                </button>
              )}
            </div>
          )}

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
          {failureAt('register')}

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
      </div>
    </div>
  )
}

export default RecallPage
