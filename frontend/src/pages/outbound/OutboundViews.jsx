import { Link, useNavigate } from 'react-router'
import { STATUS_LABELS, formatDateTime } from './status.js'
import './outbound-views.css'

// 진행 트랙에 보이는 단계. 재고 대기는 첫 단계에서 멈춘 것으로 본다.
const STEPS = ['REQUESTED', 'ALLOCATED', 'PICKING', 'INSPECTING', 'SHIPPED']
const stepOf = (status) => (status === 'WAITING_STOCK' ? 0 : STEPS.indexOf(status))
const quantityOf = (order) => order.lines.reduce((sum, line) => sum + line.requestedQuantity, 0)
const to = (order) => `/outbound/orders/${order.id}`

function Pill({ status }) {
  return (
    <span className="ov-pill" data-status={status}>
      {STATUS_LABELS[status]}
    </span>
  )
}

// 출고 목록. 시안마다 주문을 놓는 방식이 다르다. statuses는 칸반의 열 순서다.
function OutboundViews({ design, orders, statuses }) {
  const navigate = useNavigate()

  if (design === 'kanban') {
    const columns = statuses.filter(Boolean)
    return (
      <div className="ov-kanban">
        {columns.map((status) => {
          const cards = orders.filter((order) => order.status === status)
          return (
            <section key={status} className="ov-col" data-status={status} aria-label={STATUS_LABELS[status]}>
              <h2>
                {STATUS_LABELS[status]}
                <b>{cards.length}</b>
              </h2>
              {cards.length === 0 ? (
                <p>비어 있음</p>
              ) : (
                cards.map((order) => (
                  <Link key={order.id} to={to(order)} className="ov-card">
                    <b>#{order.id}</b>
                    <span>{order.customerName}</span>
                    <small>
                      {formatDateTime(order.requestedDate)} 상품 {order.lines.length}종 총 {quantityOf(order)}개
                    </small>
                  </Link>
                ))
              )}
            </section>
          )
        })}
      </div>
    )
  }

  if (design === 'waybill') {
    return (
      <ul className="ov-waybills">
        {orders.map((order) => (
          <li key={order.id} data-status={order.status}>
            <Link to={to(order)}>
              <span className="ov-wb-top">
                <small>운송장 번호</small>
                <b>{String(order.id).padStart(6, '0')}</b>
              </span>
              <span className="ov-wb-to">
                <small>받는 곳</small>
                {order.customerName}
              </span>
              <span className="ov-wb-cut" aria-hidden="true" />
              <span className="ov-wb-row">
                <span>
                  <small>출고일</small>
                  {formatDateTime(order.requestedDate)}
                </span>
                <span>
                  <small>상품</small>
                  {order.lines.length}종
                </span>
                <span>
                  <small>총 수량</small>
                  {quantityOf(order)}개
                </span>
              </span>
              <span className="ov-barcode" aria-hidden="true" />
              <Pill status={order.status} />
            </Link>
          </li>
        ))}
      </ul>
    )
  }

  if (design === 'track') {
    return (
      <ol className="ov-tracks">
        {orders.map((order) => {
          const step = stepOf(order.status)
          return (
            <li key={order.id} data-status={order.status}>
              <Link to={to(order)} className="ov-tr-id">
                <b>#{order.id}</b>
                <span>{order.customerName}</span>
              </Link>
              <ul className="ov-steps" aria-label={`진행 단계: ${STATUS_LABELS[order.status]}`}>
                {STEPS.map((code, index) => (
                  <li key={code} data-done={index <= step} data-current={index === step}>
                    <i />
                    <span>{STATUS_LABELS[code]}</span>
                  </li>
                ))}
              </ul>
              <span className="ov-tr-meta">
                <b>{quantityOf(order)}개</b>
                <small>{formatDateTime(order.requestedDate)}</small>
                {(order.status === 'WAITING_STOCK' || order.status === 'CANCELLED') && <Pill status={order.status} />}
              </span>
            </li>
          )
        })}
      </ol>
    )
  }


  if (['mono', 'inventory', 'arcade', 'glacier', 'kraft', 'flap'].includes(design)) {
    return (
      <ul className={`ov-new-list ov-new-${design}`}>
        {orders.map((order, index) => (
          <li key={order.id} data-status={order.status}>
            <Link to={to(order)}>
              <span className="ov-new-no">{String(index + 1).padStart(2, '0')} / #{order.id}</span>
              <strong className="ov-new-customer">{order.customerName}</strong>
              <span className="ov-new-meta">
                <span>{formatDateTime(order.requestedDate)}</span>
                <span>{order.lines.length}종 · 총 {quantityOf(order)}개</span>
                <b>{STATUS_LABELS[order.status]}</b>
              </span>
              <span className="ov-new-arrow" aria-hidden="true">↗</span>
            </Link>
          </li>
        ))}
      </ul>
    )
  }

  if (design === 'control') {
    const max = Math.max(1, ...orders.map(quantityOf))
    return (
      <ul className="ov-control">
        {orders.map((order) => (
          <li key={order.id} data-status={order.status}>
            <Link to={to(order)}>
              <b className="ov-ct-id">#{order.id}</b>
              <span className="ov-ct-name">{order.customerName}</span>
              <span className="ov-ct-bar" style={{ '--w': `${(quantityOf(order) / max) * 100}%` }}>
                <i />
                <em>{quantityOf(order)}</em>
              </span>
              <small>{formatDateTime(order.requestedDate)}</small>
              <Pill status={order.status} />
            </Link>
          </li>
        ))}
      </ul>
    )
  }

  return (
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
          {orders.map((order) => (
            <tr
              key={order.id}
              className="ob-row-link"
              onClick={(e) => {
                // 번호 링크는 스스로 이동하고, 글자를 드래그해 선택한 경우는 이동하지 않는다.
                if (e.target.closest('a') || window.getSelection()?.toString()) return
                navigate(to(order))
              }}
            >
              <td data-label="번호">
                <Link to={to(order)}>#{order.id}</Link>
              </td>
              <td data-label="출고처">{order.customerName}</td>
              <td data-label="출고일">{formatDateTime(order.requestedDate)}</td>
              <td className="ob-num" data-label="상품 수">
                {order.lines.length}
              </td>
              <td className="ob-num" data-label="총 수량">
                {quantityOf(order)}
              </td>
              <td data-label="상태">
                <span className="ob-badge">{STATUS_LABELS[order.status]}</span>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

export default OutboundViews
