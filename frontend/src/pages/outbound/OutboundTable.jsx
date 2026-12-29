import { Link, useNavigate } from 'react-router'
import { ErrorText } from '../../components/PageState.jsx'
import { STATUS_LABELS, STATUS_TONES, formatDateTime } from './status.js'

const quantityOf = (order) => order.lines.reduce((sum, line) => sum + line.requestedQuantity, 0)
const to = (order) => `/outbound/orders/${order.id}`

// 출고 목록 표. selected를 주면 고르는 칸, onAllocate를 주면 요청됨 옆 할당 버튼이 생긴다
function OutboundTable({ orders, selected, onSelect, onAllocate, busy, rowError }) {
  const navigate = useNavigate()

  const allSelected = selected && orders.every((order) => selected.includes(order.id))

  return (
    <div className="ob-table-wrap">
      <table className="ob-table ob-table-cards">
        <thead>
          <tr>
            {selected && (
              <th className="ob-check">
                <label>
                  <input
                    type="checkbox"
                    aria-label="이 쪽 전체 선택"
                    checked={allSelected}
                    onChange={() => onSelect(orders.map((order) => order.id), !allSelected)}
                  />
                </label>
              </th>
            )}
            <th>출고 번호</th>
            <th>출고처</th>
            <th>출고일</th>
            <th className="ob-num">상품 수</th>
            <th className="ob-num">총 수량</th>
            <th>상태</th>
            {onAllocate && <th>할당</th>}
          </tr>
        </thead>
        <tbody>
          {orders.map((order) => (
            <tr
              key={order.id}
              className="ob-row-link"
              onClick={(e) => {
                // 번호 링크는 스스로 이동하고, 글자를 드래그해 선택한 경우는 이동하지 않는다.
                if (e.target.closest('a, input, button, .ob-check') || window.getSelection()?.toString()) return
                navigate(to(order))
              }}
            >
              {selected && (
                <td className="ob-check" data-label="선택">
                  <label>
                    <input
                      type="checkbox"
                      aria-label={`출고 #${order.id} 선택`}
                      checked={selected.includes(order.id)}
                      onChange={(e) => onSelect([order.id], e.target.checked)}
                    />
                  </label>
                </td>
              )}
              <td data-label="출고 번호">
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
              {onAllocate && (
                <td data-label="할당">
                  {order.status === 'REQUESTED' && (
                    <button
                      type="button"
                      className="ob-btn ob-row-action"
                      aria-label={`출고 #${order.id} 할당`}
                      disabled={busy}
                      onClick={() => onAllocate(order.id)}
                    >
                      할당
                    </button>
                  )}
                  {rowError?.id === order.id && <ErrorText>{rowError.text}</ErrorText>}
                </td>
              )}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

export default OutboundTable
