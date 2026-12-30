import { useState } from 'react'
import { useSearchParams } from 'react-router'
import * as wh from '../../api/warehouse.js'
import { locationStock } from '../../api/inventory.js'
import { allPages, states, types, useAccess, useAction, useRead } from './model.js'
import { Badge, Dialog, Field, Heading, Notice, Paged, Result, Select } from './Shared.jsx'
import MoveForm from './MoveForm.jsx'
import { byTypeAndCode } from './locationOrder.js'
import { confirmDialog } from '../../components/feedback.js'

const warehousePage = ({ page }) => wh.warehouses(page)

export function WarehouseSelect({ value, change, activeOnly = false }) {
  const read = useRead(allPagesForWarehouses)
  return <Result read={read}>{rows =>
    <Select label="창고" required empty={activeOnly ? '창고 선택' : '전체 창고'} value={value}
      options={Object.fromEntries(rows.filter(r => !activeOnly || r.status === 'ACTIVE').map(r => [r.id, r.name + ' · ' + r.code]))}
      onChange={e => change(e.target.value)} />
  }</Result>
}

const allPagesForWarehouses = () => allPages(warehousePage)
const activeLocations = async warehouseId => (await wh.fetchLocations(warehouseId)).content.filter(r => r.active)

export function LocationSelect({ warehouseId, value, change }) {
  const read = useRead(warehouseId ? activeLocations : null, warehouseId)
  if (!warehouseId) return null
  return <Result read={read}>{rows =>
    <Select label="보관 위치" required value={value} empty="위치 선택"
      options={[...rows].sort(byTypeAndCode).map(r => [r.id, r.code + ' · ' + types[r.storageType]])}
      onChange={e => change(e.target.value)} />
  }</Result>
}

export function LocationRows({ locationId, actionLabel, action }) {
  const [query, setQuery] = useState({ page: 0 })
  const read = useRead(locationStock, locationId, query)
  return <>
    <form className="iv-bar" onSubmit={e => {
      e.preventDefault()
      setQuery({ page: 0, ...Object.fromEntries(new FormData(e.target)) })
    }}>
      <Field label="LOT 번호" name="lotNumber" required={false} />
      <Field label="유통기한 시작" name="expirationFrom" type="date" required={false} />
      <Field label="유통기한 종료" name="expirationTo" type="date" required={false} />
      <button>조회</button>
    </form>
    <Paged read={read} setPage={page => setQuery({ ...query, page })}
      headers={['상품 / SKU', 'LOT / 유통기한', '가용', '할당', '격리', '합계', ...(action ? [actionLabel] : [])]}
      render={r => [<>{r.productName}<small>{r.sku}</small></>, <>{r.lotNumber}<small>{r.expirationDate}</small></>,
        r.availableQuantity, r.allocatedQuantity, r.quarantinedQuantity, r.totalQuantity, ...(action ? [action(r)] : [])]} />
  </>
}

export default function Locations() {
  const [params] = useSearchParams()
  const [query, setQuery] = useState({ page: 0, warehouseId: params.get('warehouseId') || '', storageType: '', status: '' })
  const change = fields => setQuery({ ...query, page: 0, ...fields })
  const read = useRead(wh.locations, query)
  const { write, request } = useAccess()
  const [edit, setEdit] = useState(null)
  const [stock, setStock] = useState(null)
  const [move, setMove] = useState(null)
  const [message, setMessage] = useState('')
  const action = useAction()
  function open(row) { action.clear(); setMessage(''); setEdit(row) }
  function done(msg) { setEdit(null); setMessage(msg); change({}); read.refresh() }
  function submit(e) {
    e.preventDefault()
    const f = Object.fromEntries(new FormData(e.target))
    if (!edit.warehouseId) return
    const code = f.code.trim()
    const body = edit.id ? { code, active: f.status === 'ACTIVE' } : { code, storageType: f.storageType, capacity: Number(f.capacity) }
    action.run(() => wh.saveLocation(edit.warehouseId, edit.id, body), () => done('위치를 저장했습니다.'))
  }
  async function remove() {
    if (await confirmDialog(edit.code + ' 위치를 삭제할까요? 재고가 남아 있으면 삭제할 수 없습니다.', { danger: true }))
      action.run(() => wh.deleteLocation(edit.warehouseId, edit.id), () => done('위치를 삭제했습니다.'))
  }
  return <div className="inv iv">
    <Heading title="보관 위치" hint="위치 코드를 누르면 보관 중인 LOT별 수량을 볼 수 있습니다.">
      {write && <button className="primary" onClick={() => open({ warehouseId: '' })}>＋ 위치 등록</button>}
    </Heading>
    <div className="iv-bar inv-panel">
      <WarehouseSelect value={query.warehouseId} change={warehouseId => change({ warehouseId })} />
      <Select label="보관 유형" empty="전체" options={types} value={query.storageType} onChange={e => change({ storageType: e.target.value })} />
      <Select label="사용 상태" empty="전체" options={states} value={query.status} onChange={e => change({ status: e.target.value })} />
    </div>
    <Notice message={message} />
    <Paged read={read} setPage={page => change({ page })} headers={['창고', '위치 코드', '보관', '사용량 / 용량', '남은 공간', '상태', ...(write ? ['관리'] : [])]}
      render={r => [r.warehouseName, <button className="link" onClick={() => setStock(r)}>{r.code}</button>,
        types[r.storageType], <>{r.usedCapacity} / {r.capacity}<progress max={r.capacity} value={r.usedCapacity} /></>,
        r.remainingCapacity, <Badge status={r.status} />, ...(write ? [<button onClick={() => open(r)}>수정</button>] : [])]} />
    {edit && <Dialog title={edit.id ? '보관 위치 수정' : '보관 위치 등록'} close={() => setEdit(null)} busy={action.busy}>
      <form onSubmit={submit}>
        <div className="iv-grid">
          {edit.id ? <Field label="창고" disabled value={edit.warehouseName} /> :
            <WarehouseSelect activeOnly value={edit.warehouseId} change={warehouseId => setEdit({ warehouseId })} />}
          <Field label="위치 코드" name="code" maxLength={50} pattern=".*\S.*" defaultValue={edit.code} />
          <Select label="보관 유형" name="storageType" disabled={!!edit.id} options={types} defaultValue={edit.storageType} />
          <Field label="최대 용량" name="capacity" disabled={!!edit.id} defaultValue={edit.capacity} type="number" min="1" max="2147483647" />
          {edit.id && <Select label="사용 상태" name="status" options={states} defaultValue={edit.status} />}
        </div>
        <Notice error={action.error} />
        <div className="iv-end">{edit.id && <button type="button" className="danger" onClick={remove}>위치 삭제</button>}
          <button className="primary" disabled={!edit.warehouseId}>{edit.id ? '저장' : '등록'}</button></div>
      </form>
    </Dialog>}
    {stock && !move && <Dialog title={stock.warehouseName + ' · ' + stock.code} close={() => setStock(null)}>
      <LocationRows locationId={stock.id} actionLabel="이동" action={request && stock.status === 'ACTIVE'
        ? r => <button disabled={!r.availableQuantity} onClick={() => setMove(r)}>이동</button> : null} />
    </Dialog>}
    {move && <MoveForm row={move} close={() => setMove(null)} done={data => {
      setStock(null); setMove(null); done('이동 #' + data.id + ' 요청 완료. 재고 이동 메뉴에서 진행하세요.')
    }} />}
  </div>
}
