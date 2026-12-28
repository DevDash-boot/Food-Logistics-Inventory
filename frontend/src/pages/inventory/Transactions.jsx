import { useState } from 'react'
import { transactions } from '../../api/inventory.js'
import { dateTime, signed, useRead } from './model.js'
import { Heading, Paged } from './Shared.jsx'

const labels = { RECEIPT: '입고', PUTAWAY: '적치', ALLOCATION: '할당', RELEASE: '할당 해제', SHIPMENT: '출고',
  RETURN: '반품', QUARANTINE: '격리', SUPPLIER_RETURN: '거래처 반송', ADJUSTMENT: '재고 조정',
  DISPOSAL: '폐기', MOVE_OUT: '이동 출발', MOVE_IN: '이동 도착' }

export default function Transactions() {
  const [page, setPage] = useState(0)
  const read = useRead(transactions, page)
  return <div className="inv iv">
    <Heading title="재고 거래 이력" hint="가용·할당·격리 수량의 변동을 최신순으로 확인합니다." />
    <Paged read={read} setPage={setPage} headers={['처리 일시', '유형 / 참조', '상품 / LOT', '창고 / 위치', '가용', '할당', '격리', '처리자']}
      render={r => [dateTime(r.createdAt), <>{labels[r.type] ?? r.type}<small>{r.referenceType} #{r.referenceId}</small></>,
        <>{r.productName}<small>{r.sku} · {r.lotNumber}</small></>, <>{r.warehouseName}<small>{r.locationCode}</small></>,
        signed(r.availableDelta), signed(r.allocatedDelta), signed(r.quarantinedDelta), r.createdByName]} />
  </div>
}
