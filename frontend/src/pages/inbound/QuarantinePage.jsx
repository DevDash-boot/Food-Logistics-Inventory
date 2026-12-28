import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router'
import { errorMessage } from '../../api/client.js'
import { fetchHolds, fetchSupplierReturns, returnToSupplier } from '../../api/inbound.js'
import { hasRole, INBOUND_WORKERS } from '../../auth/roles.js'
import { useAuth } from '../../auth/useAuth.js'
import { useResource } from './useResource.js'
import { returnRequest } from './supplierReturn.js'
import './inbound.css'
import './quarantine.css'

const dateTime = (value) => value?.slice(0, 16).replace('T', ' ')
const count = (quantity) => quantity.toLocaleString('ko-KR') + '개'

export default function QuarantinePage({ history = false }) {
  const { user } = useAuth()
  const [query, setQuery] = useState({ page: 0, size: 10, sort: history ? 'processedAt,desc' : 'createdAt,desc' })
  const { data, error, reload } = useResource(history ? fetchSupplierReturns : fetchHolds, query)
  const [selected, setSelected] = useState(null)
  const [notice, setNotice] = useState('')
  const [warning, setWarning] = useState('')
  const canReturn = !history && hasRole(user, INBOUND_WORKERS)
  const title = history ? '반송 이력' : '격리 재고'
  const timeField = history ? 'processedAt' : 'createdAt'

  function changePage(page, sort = query.sort) {
    setQuery({ ...query, page, sort })
    reload()
  }

  function finish(result, message) {
    setSelected(null)
    setWarning(message)
    setNotice(result ? selected.productName + ' ' + count(result.returnQuantity) +
      ' 반송 완료 · 격리 잔량 ' + count(result.remainingQuantity) : '')
    // 마지막 한 건을 전량 반송하면 이전 페이지로 이동한다.
    if (result?.remainingQuantity === 0 && data.content.length === 1 && query.page > 0) {
      changePage(query.page - 1)
    } else reload()
  }

  return (
    <div className="inbound quarantine">
      <div className="inbound-toolbar">
        <h1>{title}</h1>
        <Link to={history ? '/inbound/quality-holds' : '/inbound/return-to-supplier'}>
          {history ? '격리 재고 보기' : '반송 이력 보기'} →
        </Link>
      </div>
      <p>{history ? '거래처에 반송한 수량과 처리자를 확정 건별로 확인합니다.'
        : '입고 검수에서 불합격한 상품 중 격리 잔량이 있는 LOT입니다. 출고 가능 재고에서 제외됩니다.'}</p>
      {notice && <p role="status" className="receiving-card">{notice}</p>}
      {warning && <p role="alert" className="form-error">{warning} <Link to="/inbound/return-to-supplier">반송 이력 확인</Link></p>}
      <div className="inbound-toolbar">
        <strong aria-live="polite">{data && '총 ' + data.totalElements.toLocaleString('ko-KR') + '건'}</strong>
        <div className="receiving-actions">
          <select aria-label="정렬 기준" value={query.sort} onChange={(e) => changePage(0, e.target.value)}>
            <option value={timeField + ',desc'}>최신순</option>
            <option value={timeField + ',asc'}>오래된순</option>
            {history ? <option value="returnQuantity,desc">반송 수량 많은순</option>
              : <option value="remainingQuantity,desc">격리 잔량 많은순</option>}
          </select>
          <button onClick={reload}>새로고침</button>
        </div>
      </div>
      {error ? <div className="inbound-message" role="alert">{error} <button onClick={reload}>다시 시도</button></div>
        : !data ? <div className="inbound-message" role="status">{title}를 불러오는 중입니다.</div>
        : !data.content.length ? <div className="inbound-message" role="status">
          {query.page > 0 ? <button onClick={() => changePage(0)}>첫 페이지로 돌아가기</button>
            : history ? '반송 이력이 없습니다.' : '격리 중인 불합격 상품이 없습니다.'}
        </div>
        : <>
          <table aria-label={title}>
            <thead>
              <tr>
                <th>입고 / 거래처</th><th>상품 / LOT</th>
                <th>{history ? '반송 사유' : '불합격 사유'}</th>
                <th>{history ? '반송 수량' : '잔량 / 격리 수량'}</th>
                <th>{history ? '처리자 / 반송 일시' : '검수자 / 격리 일시'}</th>
                {canReturn && <th>처리</th>}
              </tr>
            </thead>
            <tbody>
              {data.content.map((row) => (
                <tr key={history ? row.returnToSupplierId : row.qualityHoldId}>
                  <td data-label="입고 / 거래처"><div>
                    <Link to={'/inbound/' + row.orderId}>입고 #{row.orderId}</Link>
                    <small>{row.supplierName}</small>
                  </div></td>
                  <td data-label="상품 / LOT"><div>
                    <strong>{row.productName}</strong>
                    <small>{row.lotNumber} · 격리 #{row.qualityHoldId}</small>
                  </div></td>
                  <td data-label={history ? '반송 사유' : '불합격 사유'}>{row.reason}</td>
                  <td data-label={history ? '반송 수량' : '잔량 / 격리 수량'}>
                    {history ? <div>{count(row.returnQuantity)}<small>반송 #{row.returnToSupplierId}</small></div>
                      : <div><strong>{count(row.remainingQuantity)}</strong> / {count(row.quantity)}
                        <small>{row.remainingQuantity < row.quantity ? '부분 반송' : '격리 중'}</small></div>}
                  </td>
                  <td data-label={history ? '반송 처리' : '격리 처리'}><div>
                    {history ? row.processorName : row.handledByStaffName}
                    <small>{dateTime(history ? row.processedAt : row.createdAt)}</small>
                  </div></td>
                  {canReturn && <td data-label="처리">
                    <button className="inbound-primary" onClick={() => setSelected(row)}>반송</button>
                  </td>}
                </tr>
              ))}
            </tbody>
          </table>
          {data.totalPages > 1 && <nav className="inbound-pages" aria-label={title + ' 페이지'}>
            <button disabled={!query.page} onClick={() => changePage(query.page - 1)}>이전</button>
            {query.page + 1} / {data.totalPages}
            <button disabled={query.page + 1 >= data.totalPages} onClick={() => changePage(query.page + 1)}>다음</button>
          </nav>}
        </>}
      {selected && <ReturnDialog hold={selected} onClose={() => setSelected(null)} onFinish={finish} />}
    </div>
  )
}

function ReturnDialog({ hold, onClose, onFinish }) {
  const ref = useRef(null)
  const [quantity, setQuantity] = useState('')
  const [reason, setReason] = useState('')
  const [failure, setFailure] = useState('')
  const [busy, setBusy] = useState(false)
  const remaining = hold.remainingQuantity - Number(quantity)

  useEffect(() => {
    const dialog = ref.current
    dialog.showModal()
    return () => dialog.close()
  }, [])

  async function submit(event) {
    event.preventDefault()
    if (busy) return
    try {
      const request = returnRequest(hold, quantity, reason)
      if (!window.confirm(hold.supplierName + '에 ' + hold.productName + ' ' + count(request.returnQuantity) +
        '를 반송할까요? 확정 후 취소할 수 없습니다.')) return
      setBusy(true)
      const result = await returnToSupplier(hold.orderId, request)
      onFinish(result, '')
    } catch (e) {
      if (e.status === 409 || e.status === 404) {
        onFinish(null, '격리 상태 또는 잔량이 변경됐습니다. 최신 목록과 반송 이력을 확인하세요.')
      } else if (e.status === 0 || e.status >= 500) {
        onFinish(null, '반송 결과를 확인할 수 없습니다. 다시 반송하기 전에 이력을 확인하세요.')
      } else {
        setBusy(false)
        setFailure(errorMessage(e))
      }
    }
  }

  return (
    <dialog ref={ref} aria-labelledby="return-title" onCancel={(e) => {
      e.preventDefault()
      if (!busy) onClose()
    }}>
      <h2 id="return-title">거래처 반송 · 격리 #{hold.qualityHoldId}</h2>
      <p><strong>{hold.productName}</strong> · {hold.lotNumber}<small>{hold.supplierName} · 입고 #{hold.orderId}</small></p>
      <p>불합격 사유 · {hold.reason}</p>
      <form onSubmit={submit}>
        <label htmlFor="return-quantity">반송 수량 (최대 {count(hold.remainingQuantity)})</label>
        <div className="receiving-actions">
          <input id="return-quantity" type="number" required min="1" max={hold.remainingQuantity}
            disabled={busy} value={quantity} onChange={(e) => setQuantity(e.target.value)} />
          <button type="button" disabled={busy} onClick={() => setQuantity(String(hold.remainingQuantity))}>전량</button>
        </div>
        <label htmlFor="return-reason">반송 사유</label>
        <textarea id="return-reason" required maxLength={1000} rows={3} placeholder="예시) 온도 이탈로 거래처 회수"
          disabled={busy} value={reason} onChange={(e) => setReason(e.target.value)} />
        <strong aria-live="polite">반송 후 격리 잔량 · {Number.isInteger(remaining) && remaining >= 0 &&
          remaining < hold.remainingQuantity ? count(remaining) : '—'}</strong>
        {failure && <p className="form-error" role="alert">{failure}</p>}
        <div className="receiving-actions">
          <button type="button" disabled={busy} onClick={onClose}>취소</button>
          <button type="submit" disabled={busy}>{busy ? '처리 중…' : '반송 확정'}</button>
        </div>
      </form>
    </dialog>
  )
}
