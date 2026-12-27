import { Link, useNavigate } from 'react-router'
import { STATUS_LABELS, STATUS_TONES, formatDateTime } from './status.js'

const quantityOf = (order) => order.lines.reduce((sum, line) => sum + line.requestedQuantity, 0)
const to = (order) => `/outbound/orders/${order.id}`

// 출고 목록 표
function OutboundTable({ orders }) {
  const navigate = useNavigate()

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
                {order.priority === 'HIGH' && (
                  <span className="badge ob-urgent" data-tone="error">
                    긴급
                  </span>
                )}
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
                <span className="badge" data-tone={STATUS_TONES[order.status]}>
                  {STATUS_LABELS[order.status]}
                </span>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

export default OutboundTable
