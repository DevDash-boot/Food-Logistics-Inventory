// 최근 입고와 출고 요청 다섯 건씩
import { Link } from 'react-router'
import { statuses as inboundStatuses } from '../inbound/receiving.js'
import { STATUS_LABELS, STATUS_TONES } from '../outbound/status.js'

function RecentTable({ title, to, head, rows, emptyText }) {
  return (
    <section className="cd-panel">
      <div className="cd-panel-head">
        <h2>{title}</h2>
        <Link to={to}>전체 보기</Link>
      </div>
      {rows?.length ? (
        <div className="cd-recent">
          <table>
            <thead>
              <tr>
                {head.map((name) => (
                  <th key={name}>{name}</th>
                ))}
              </tr>
            </thead>
            <tbody>
              {rows.map((row) => (
                <tr key={row.id}>
                  <td>
                    <Link to={row.to}>#{row.id}</Link>
                  </td>
                  <td className="cd-recent-name">{row.name}</td>
                  <td>{row.date ?? '-'}</td>
                  <td>
                    <span className="badge" data-tone={row.tone}>
                      {row.status}
                    </span>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : (
        <p className="cd-empty">{emptyText}</p>
      )}
    </section>
  )
}

function RecentWork({ inbound, outbound, emptyText }) {
  return (
    <div className="cd-grid">
      <RecentTable
        title="최근 입고 요청"
        to="/inbound"
        head={['번호', '거래처', '입고 예정일', '상태']}
        emptyText={emptyText(inbound, '최근 입고', '등록된 입고 요청이 없습니다.')}
        rows={inbound?.content.map((order) => ({
          id: order.inboundOrderId,
          to: `/inbound/${order.inboundOrderId}`,
          name: order.supplierName,
          date: order.expectedDate,
          status: inboundStatuses[order.status]?.label ?? order.status,
          tone: inboundStatuses[order.status]?.tone,
        }))}
      />
      <RecentTable
        title="최근 출고 요청"
        to="/outbound"
        head={['번호', '출고처', '출고일', '상태']}
        emptyText={emptyText(outbound, '최근 출고', '등록된 출고 요청이 없습니다.')}
        rows={outbound?.content.map((order) => ({
          id: order.id,
          to: `/outbound/orders/${order.id}`,
          name: order.customerName,
          date: order.requestedDate?.slice(0, 10),
          status: STATUS_LABELS[order.status] ?? order.status,
          tone: STATUS_TONES[order.status],
        }))}
      />
    </div>
  )
}

export default RecentWork
