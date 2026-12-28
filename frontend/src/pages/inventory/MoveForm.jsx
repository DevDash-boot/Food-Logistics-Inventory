import { useState } from 'react'
import { locations } from '../../api/warehouse.js'
import { createMovement } from '../../api/inventory.js'
import { allPages, today, types, useAction, useRead } from './model.js'
import { Dialog, Field, Notice, Result, Select } from './Shared.jsx'

const destinations = (warehouseId, storageType) => allPages(locations, { warehouseId, storageType, status: 'ACTIVE' })

export default function MoveForm({ row, close, done }) {
  const read = useRead(destinations, row.warehouseId, row.storageType)
  const [destination, setDestination] = useState('')
  const action = useAction()
  const expired = row.expirationDate && row.expirationDate < today()
  function submit(e) {
    e.preventDefault()
    const f = new FormData(e.target)
    action.run(() => createMovement({
      inventoryLotId: row.inventoryLotId, fromLocationId: row.locationId, toLocationId: Number(destination),
      quantity: Number(f.get('quantity')), reason: f.get('reason').trim(),
    }), done)
  }
  return <Dialog title="재고 이동 요청" busy={action.busy} close={close}>
    <strong>{row.productName} · {row.lotNumber}</strong>
    <p>{row.warehouseName} / {row.locationCode} · {types[row.storageType]} · 가용 {row.availableQuantity}개</p>
    {expired ? <p role="alert">유통기한이 지난 LOT는 이동할 수 없습니다.</p> :
      <Result read={read}>{rows => {
        const options = rows.filter(r => r.id !== row.locationId && r.remainingCapacity > 0)
        if (!options.length) return <p>같은 창고에 보관 유형이 맞고 공간이 남은 활성 위치가 없습니다.</p>
        const target = options.find(r => r.id === Number(destination))
        return <form onSubmit={submit}>
          <div className="iv-grid">
            <Select label="도착 위치" empty="위치 선택" required value={destination}
              options={Object.fromEntries(options.map(r => [r.id, r.code + ' · 잔여 ' + r.remainingCapacity]))}
              onChange={e => setDestination(e.target.value)} />
            <Field label="이동 수량" name="quantity" type="number" min="1" max={Math.min(row.availableQuantity, target?.remainingCapacity ?? Infinity)} />
          </div>
          <Field label="이동 사유" name="reason" maxLength={255} pattern=".*\S.*" />
          <p>요청 시 재고와 공간은 예약되지 않습니다. 이동 완료 시 실제 수량이 변경됩니다.</p>
          <Notice error={action.error} />
          <div className="iv-end"><button className="primary">이동 요청</button></div>
        </form>
      }}</Result>}
  </Dialog>
}
