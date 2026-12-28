import { useEffect, useState } from 'react'
import { Link, useParams } from 'react-router'
import { errorMessage } from '../../api/client.js'
import * as api from '../../api/outbound.js'
import { useAuth } from '../../auth/useAuth.js'
import { Empty, ErrorText, Loading } from '../../components/PageState.jsx'
import { formatDateTime } from './status.js'
import './outbound.css'

async function load(id) {
  const order = await api.fetchOrder(id)
  if (order.status !== 'SHIPPED') {
    return { order }
  }
  const [shipment, task, allocations, products, customers] = await Promise.all([
    api.fetchShipment(id),
    api.fetchPickingTask(id),
    api.fetchAllocations(id),
    // SKU 표시용, 실패해도 인쇄 가능
    api.fetchProducts().catch(() => []),
    api.fetchAllCustomers(),
  ])
  // 확정 결과에는 상품이 없어 할당과 요청 상품을 따라가 찾는다
  const productOf = (line) => {
    const allocation = allocations.find((item) => item.id === line.allocationId)
    const ordered = order.lines.find((item) => item.id === allocation?.outboundLineId)
    // 삭제한 상품도 이름이 남는 출고 요청 라인 기준
    return { name: ordered?.productName, sku: products.find((product) => product.id === ordered?.productId)?.sku }
  }
  const lines = (task?.lines ?? [])
    .filter((line) => line.quantity > 0)
    .map((line) => ({ ...line, product: productOf(line) }))
  return { order, shipment, lines, customer: customers.find((item) => item.id === order.customerId) }
}

// 출고처에 전달하는 출고 명세서. 확정한 출고만 인쇄한다
function OutboundStatementPage() {
  const { id } = useParams()
  const { user } = useAuth()
  const [data, setData] = useState(null)
  const [error, setError] = useState('')

  useEffect(() => {
    let ignore = false
    load(id)
      .then((loaded) => !ignore && setData(loaded))
      .catch((e) => !ignore && setError(errorMessage(e)))
    return () => {
      ignore = true
    }
  }, [id])

  const back = (
    <Link to={`/outbound/orders/${id}`} className="ob-btn">
      출고 상세로
    </Link>
  )

  if (!data) {
    return error ? <ErrorText>{error}</ErrorText> : <Loading />
  }
  if (!data.shipment) {
    return (
      <div className="ol">
        <Empty>출고를 확정한 뒤에 명세서를 인쇄할 수 있습니다.</Empty>
        <div className="ob-form-actions">{back}</div>
      </div>
    )
  }

  const { order, shipment, lines, customer } = data
  const total = shipment.lines.reduce((sum, line) => sum + line.quantity, 0)

  return (
    <div className="ol">
      <div className="ob-form-actions st-tools">
        {back}
        <button type="button" className="ob-btn ob-btn-primary" onClick={() => window.print()}>
          인쇄
        </button>
      </div>

      <article className="st-paper">
        <h1>출고 명세서</h1>
        <dl className="st-info">
          <div>
            <dt>출고 번호</dt>
            <dd>#{order.id}</dd>
          </div>
          <div>
            <dt>출고 시각</dt>
            <dd>{formatDateTime(shipment.shippedAt)}</dd>
          </div>
          <div>
            <dt>보내는 곳</dt>
            <dd>{user.organizationName}</dd>
          </div>
          <div>
            <dt>확정 담당자</dt>
            <dd>{shipment.confirmedByName ?? '-'}</dd>
          </div>
          <div>
            <dt>받는 곳</dt>
            <dd>{order.customerName}</dd>
          </div>
          <div>
            <dt>주소</dt>
            <dd>{customer?.address || '등록된 주소 없음'}</dd>
          </div>
        </dl>

        <table className="st-table">
          <thead>
            <tr>
              <th>상품</th>
              <th>LOT</th>
              <th>유통기한</th>
              <th className="ob-num">수량</th>
            </tr>
          </thead>
          <tbody>
            {lines.map((line) => (
              <tr key={line.id}>
                <td>
                  {line.product.name ?? '-'}
                  {line.product.sku && <small>{line.product.sku}</small>}
                </td>
                <td>{line.lotNumber ?? `LOT ${line.inventoryLotId}`}</td>
                <td>{line.expirationDate ?? '-'}</td>
                <td className="ob-num">{line.quantity.toLocaleString('ko-KR')}</td>
              </tr>
            ))}
          </tbody>
          <tfoot>
            <tr>
              <th colSpan={3}>합계</th>
              <td className="ob-num">{total.toLocaleString('ko-KR')}</td>
            </tr>
          </tfoot>
        </table>

        <div className="st-sign">
          <p>
            인계자 <span>(서명)</span>
          </p>
          <p>
            인수자 <span>(서명)</span>
          </p>
        </div>
      </article>
    </div>
  )
}

export default OutboundStatementPage
