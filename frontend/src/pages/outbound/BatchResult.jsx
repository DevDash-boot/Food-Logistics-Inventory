import { Link } from 'react-router'

const OUTCOMES = {
  ALLOCATED: ['할당 완료', 'ok'],
  WAITING_STOCK: ['재고 대기', 'warn'],
  SKIPPED: ['건너뜀', undefined],
  FAILED: ['실패', 'error'],
}

// 일괄 할당 결과
function BatchResult({ batch, onClose }) {
  return (
    <section className="ob-section" aria-label="일괄 할당 결과">
      <h2>일괄 할당 결과</h2>
      <p role="status">
        요청 {batch.requested}건 · 할당 완료 {batch.allocated} · 재고 대기 {batch.waiting} · 건너뜀 {batch.skipped} · 실패{' '}
        {batch.failed}
      </p>
      <div className="ob-table-wrap">
        <table className="ob-table">
          <thead>
            <tr>
              <th>출고 요청</th>
              <th>결과</th>
              <th className="ob-num">할당 수량</th>
              <th>안내</th>
            </tr>
          </thead>
          <tbody>
            {batch.items.map((item) => (
              <tr key={item.outboundOrderId}>
                <td>
                  <Link to={`/outbound/orders/${item.outboundOrderId}`}>출고 #{item.outboundOrderId}</Link>
                </td>
                <td>
                  <span className="badge" data-tone={OUTCOMES[item.outcome]?.[1]}>
                    {OUTCOMES[item.outcome]?.[0] ?? item.outcome}
                  </span>
                </td>
                <td className="ob-num">{item.allocatedQuantity}</td>
                <td>{item.message}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <button type="button" className="ob-btn" onClick={onClose}>
        결과 닫기
      </button>
    </section>
  )
}

export default BatchResult
