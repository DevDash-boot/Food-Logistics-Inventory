import { useEffect, useState } from 'react'
import * as api from '../../api/outbound.js'
import { ErrorText } from './PageState.jsx'
import { PRIORITY_LABELS } from './status.js'

// 출고 요청 변경. 할당 뒤에는 우선순위만 바꿀 수 있고, 달라진 값만 서버에 보낸다
function OutboundEditForm({ order, priorityOnly, productName, busy, serverError, onSave, onClose }) {
  const [customers, setCustomers] = useState([])
  const [error, setError] = useState('')
  const [requestedDate, setRequestedDate] = useState(order.requestedDate.slice(0, 16))
  const [customerId, setCustomerId] = useState(order.customerId)
  const [priority, setPriority] = useState(order.priority)
  const [quantities, setQuantities] = useState(() => Object.fromEntries(order.lines.map((line) => [line.id, line.requestedQuantity])))

  useEffect(() => {
    if (priorityOnly) {
      return undefined
    }
    let ignore = false
    api
      .fetchCustomers()
      .then((list) => !ignore && setCustomers(list))
      .catch((e) => !ignore && setError(`출고처 목록을 불러오지 못했습니다. ${e.message}`))
    return () => {
      ignore = true
    }
  }, [priorityOnly])

  function handleSubmit(event) {
    event.preventDefault()
    const steps = []
    if (!priorityOnly) {
      const info = {}
      if (requestedDate !== order.requestedDate.slice(0, 16)) info.requestedDate = requestedDate
      if (Number(customerId) !== order.customerId) info.customerId = Number(customerId)
      if (Object.keys(info).length > 0) steps.push(() => api.updateOrder(order.id, info))
      order.lines
        .filter((line) => Number(quantities[line.id]) !== line.requestedQuantity)
        .forEach((line) => steps.push(() => api.changeLineQuantity(order.id, line.id, Number(quantities[line.id]))))
    }
    if (priority !== order.priority) steps.push(() => api.changePriority(order.id, priority))
    if (steps.length === 0) {
      setError('바뀐 내용이 없습니다.')
      return
    }
    setError('')
    onSave(async () => {
      for (const step of steps) {
        await step()
      }
    })
  }

  // 사용 중지된 출고처는 목록에 없어 지금 값을 따로 넣는다
  const options = customers.some((customer) => customer.id === order.customerId)
    ? customers
    : [{ id: order.customerId, name: order.customerName }, ...customers]

  return (
    <form className="ob-card ob-section ob-edit" onSubmit={handleSubmit}>
      <h2>출고 요청 변경</h2>
      {priorityOnly && <p className="ob-muted">할당한 뒤에는 우선순위만 바꿀 수 있습니다. 다른 값은 할당을 해제한 뒤 바꿔 주세요.</p>}
      <div className="ob-edit-grid">
        {!priorityOnly && (
          <>
            <div className="ob-field">
              <label htmlFor="edit-customer">출고처</label>
              <select id="edit-customer" className="ob-input" value={customerId} onChange={(e) => setCustomerId(e.target.value)}>
                {options.map((customer) => (
                  <option key={customer.id} value={customer.id}>
                    {customer.name}
                  </option>
                ))}
              </select>
            </div>
            <div className="ob-field">
              <label htmlFor="edit-date">출고일</label>
              <input
                id="edit-date"
                className="ob-input"
                type="datetime-local"
                value={requestedDate}
                onChange={(e) => setRequestedDate(e.target.value)}
                required
              />
            </div>
          </>
        )}
        <div className="ob-field">
          <label htmlFor="edit-priority">우선순위</label>
          <select id="edit-priority" className="ob-input" value={priority} onChange={(e) => setPriority(e.target.value)}>
            {Object.entries(PRIORITY_LABELS).map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </select>
        </div>
        {!priorityOnly &&
          order.lines.map((line) => (
            <div key={line.id} className="ob-field">
              <label htmlFor={`edit-line-${line.id}`}>{productName(line.productId)} 수량</label>
              <input
                id={`edit-line-${line.id}`}
                className="ob-input"
                type="number"
                min="1"
                value={quantities[line.id]}
                onChange={(e) => setQuantities({ ...quantities, [line.id]: e.target.value })}
                required
              />
            </div>
          ))}
      </div>
      <ErrorText>{error || serverError}</ErrorText>
      <div className="ob-form-actions">
        <button type="button" className="ob-btn" disabled={busy} onClick={onClose}>
          닫기
        </button>
        <button type="submit" className="ob-btn ob-btn-primary" disabled={busy}>
          변경 저장
        </button>
      </div>
    </form>
  )
}

export default OutboundEditForm
