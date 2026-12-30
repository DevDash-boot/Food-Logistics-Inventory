import { useState } from 'react'
import { locations } from '../../api/warehouse.js'
import { createMovement } from '../../api/inventory.js'
import { allPages, today, types, useAction, useRead } from './model.js'
import { byTypeAndCode } from './locationOrder.js'
import SpotPicker from '../../components/SpotPicker.jsx'
import { confirmDialog } from '../../components/feedback.js'
import { Dialog, Field, Notice, Result } from './Shared.jsx'

const destinations = (warehouseId, storageType) => allPages(locations, { warehouseId, storageType, status: 'ACTIVE' })

export default function MoveForm({ row, close, done }) {
  const read = useRead(destinations, row.warehouseId, row.storageType)
  const [destination, setDestination] = useState('')
  const action = useAction()
  const expired = row.expirationDate && row.expirationDate < today()
  async function submit(e) {
    e.preventDefault()
    const f = new FormData(e.target)
    const body = {
      inventoryLotId: row.inventoryLotId, fromLocationId: row.locationId, toLocationId: Number(destination),
      quantity: Number(f.get('quantity')), reason: f.get('reason').trim(),
    }
    const to = read.data.find(r => r.id === body.toLocationId)?.code
    const summary = row.productName + ' ' + body.quantity + '개, ' + row.locationCode + ' → ' + to
    if (await confirmDialog(summary + ' 이동을 요청할까요?')) action.run(() => createMovement(body), done)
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
          <SpotPicker label="도착 위치" value={destination} onChange={setDestination}
            spots={[...options].sort(byTypeAndCode).map(r => ({ id: r.id, code: r.code, details: ['잔여 ' + r.remainingCapacity] }))} />
          <div className="iv-grid">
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
