import { useState } from 'react'
import * as api from '../../api/inventory.js'
import { dateTime, signed, useAccess, useAction, useRead } from './model.js'
import { Badge, Dialog, Field, Heading, Notice, Paged, Result, Select, Table } from './Shared.jsx'
import { LocationRows, LocationSelect, WarehouseSelect } from './Locations.jsx'
import { confirmDialog } from '../../components/feedback.js'

const reasons = { LOSS: '분실', DAMAGE: '파손', COUNT_ERROR: '수량 착오', RECEIVING_ERROR: '입고 오류', SHIPPING_ERROR: '출고 오류', OTHER: '기타' }

function Register({ close, done }) {
  const [warehouse, setWarehouse] = useState('')
  const [location, setLocation] = useState('')
  const [rows, setRows] = useState([])
  const action = useAction()
  const remove = id => setRows(rows.filter(r => r.inventoryBalanceId !== id))
  function submit() {
    action.run(() => api.createStocktake({
      warehouseId: Number(warehouse), inventoryBalanceIds: rows.map(r => r.inventoryBalanceId),
    }), done)
  }
  return <Dialog title="실사 등록" close={close} busy={action.busy}>
    <div className="iv-grid">
      <WarehouseSelect activeOnly value={warehouse} change={async id => {
        if (rows.length && !await confirmDialog('창고를 바꾸면 선택한 재고가 초기화됩니다. 계속할까요?')) return
        setWarehouse(id); setLocation(''); setRows([])
      }} />
      <LocationSelect warehouseId={warehouse} value={location} change={setLocation} />
    </div>
    {location && <LocationRows key={location} locationId={location} actionLabel="실사 대상" action={r => {
      const selected = rows.some(item => item.inventoryBalanceId === r.inventoryBalanceId)
      return <button aria-pressed={selected} onClick={() => selected ? remove(r.inventoryBalanceId) : setRows([...rows, r])}>
        {selected ? '선택 해제' : '선택'}</button>
    }} />}
    <h3>선택한 재고 {rows.length}건</h3>
    <div className="iv-actions">{rows.map(r => <button key={r.inventoryBalanceId} onClick={() => remove(r.inventoryBalanceId)}>
      {r.locationCode} · {r.productName} · {r.lotNumber} ×</button>)}</div>
    <Notice error={action.error} />
    <div className="iv-end"><button className="primary" disabled={!rows.length} onClick={submit}>실사 등록</button></div>
  </Dialog>
}

function Approval({ row, id, close, done }) {
  const [requestId] = useState(() => crypto.randomUUID())
  const action = useAction()
  const remaining = row.remainingQuantity
  async function submit(e) {
    e.preventDefault()
    const f = Object.fromEntries(new FormData(e.target))
    const quantityDelta = Math.sign(remaining) * Number(f.amount)
    if (!await confirmDialog('가용 재고와 위치 사용량에 ' + signed(quantityDelta) + '개를 반영할까요?')) return
    action.run(() => api.adjust({ stocktakeId: id, stocktakeLineId: row.stocktakeLineId, quantityDelta,
      reasonType: f.reasonType, reason: f.reason.trim(), requestId }), done)
  }
  return <Dialog title="재고 조정 승인" close={close} busy={action.busy}>
    <p>{row.productName} · {row.lotNumber} · {row.locationCode}</p>
    <p>전산 {row.systemQuantity}개 · 실측 {row.countedQuantity}개 · 남은 조정량 {signed(remaining)}개</p>
    <form onSubmit={submit}>
      <div className="iv-grid">
        <Field label={remaining < 0 ? '차감할 수량' : '증가할 수량'} name="amount" type="number" min="1"
          max={Math.abs(remaining)} defaultValue={Math.abs(remaining)} />
        <Select label="조정 사유" required empty="사유 선택" options={reasons} name="reasonType" />
      </div>
      <Field label="상세 사유" name="reason" maxLength={255} pattern=".*\S.*" />
      <Notice error={action.error} />
      <div className="iv-end"><button className="primary">승인 및 반영</button></div>
    </form>
  </Dialog>
}

function Detail({ id, close, changed }) {
  const { admin, write } = useAccess()
  const read = useRead(api.stocktake, id)
  const action = useAction()
  const [selected, setSelected] = useState(null)
  const [message, setMessage] = useState('')
  const [counts, setCounts] = useState({})
  function done(msg) {
    setSelected(null); action.clear(); read.refresh(); changed(); setMessage(msg)
  }
  async function complete(e, rows) {
    e.preventDefault()
    const lines = rows.map(r => ({ stocktakeLineId: r.stocktakeLineId, countedQuantity: Number(counts[r.stocktakeLineId]) }))
    if (await confirmDialog('실측 수량을 확정할까요? 재고는 차이 조정 승인 시 변경됩니다.'))
      action.run(() => api.completeStocktake(id, lines), () => done('실사 완료. 차이가 있는 항목은 관리자가 조정 승인할 수 있습니다.'))
  }
  async function cancel() {
    if (await confirmDialog('실사를 취소할까요? 취소한 실사는 다시 진행할 수 없습니다.', { danger: true }))
      action.run(() => api.cancelStocktake(id), () => done('실사를 취소했습니다.'))
  }
  async function closeWork() {
    if (await confirmDialog('남은 차이를 조정하지 않고 실사를 마감할까요? 마감한 실사는 다시 조정할 수 없습니다.', { danger: true }))
      action.run(() => api.closeStocktake(id), () => done('실사를 마감했습니다.'))
  }
  if (selected) return <Approval row={selected} id={id} close={() => setSelected(null)} done={() => done('재고 조정을 반영했습니다.')} />
  return <Dialog title={'실사 상세 #' + id} close={close} busy={action.busy}>
    <Notice error={action.error} message={message} />
    <Result read={read}>{data => {
      const counting = data.status === 'IN_PROGRESS' && write
      const completed = data.status === 'COMPLETED'
      const cancellable = counting || (completed && write && data.lines.every(r => !r.adjustedQuantity))
      const canApprove = completed && admin
      const closable = canApprove && data.lines.some(r => r.adjustedQuantity)
      return <>
        <strong>{data.warehouseName} <Badge status={data.status} /></strong>
        <p>시작 {dateTime(data.startedAt)} · 완료 {dateTime(data.completedAt)}</p>
        {counting && <p>실측한 총수량을 모두 입력하세요. 실물이 없으면 0을 입력합니다.</p>}
        <form onSubmit={e => complete(e, data.lines)}>
          <Table headers={['상품 / LOT', '위치', '전산', '실측', '차이', '누적 조정', '남은 차이', ...(canApprove ? ['승인'] : [])]}
            rows={data.lines} render={r => {
              const key = r.stocktakeLineId
              const count = counting ? counts[key] : r.countedQuantity
              return [<>{r.productName}<small>{r.lotNumber}</small></>, r.locationCode, r.systemQuantity,
                counting ? <input type="number" aria-label={r.locationCode + ' ' + r.lotNumber + ' 실측 수량'} required
                  min="0" max="2147483647" value={count ?? ''} onChange={e => setCounts({ ...counts, [key]: e.target.value })} /> : count ?? '—',
                count == null || count === '' ? '—' : signed(Number(count) - r.systemQuantity), signed(r.adjustedQuantity),
                r.remainingQuantity == null ? '—' : signed(r.remainingQuantity),
                ...(canApprove ? [r.remainingQuantity ? <button type="button" onClick={() => setSelected(r)}>조정</button> : '—'] : [])]
            }} />
          <div className="iv-end">
            {cancellable && <button className="danger" type="button" onClick={cancel}>실사 취소</button>}
            {closable && <button className="danger" type="button" onClick={closeWork}>실사 마감</button>}
            {counting && <button className="primary">실사 완료</button>}
          </div>
        </form>
      </>
    }}</Result>
  </Dialog>
}

export default function Stocktakes() {
  const [page, setPage] = useState(0)
  const read = useRead(api.stocktakes, page)
  const [selected, setSelected] = useState(null)
  const { write } = useAccess()
  return <div className="inv iv">
    <Heading title="재고 실사" hint="실사 번호를 눌러 실측 수량을 기록하고 전산 재고와의 차이를 확인하세요.">
      {write && <button className="primary" onClick={() => setSelected('new')}>＋ 실사 등록</button>}
    </Heading>
    <Paged read={read} setPage={setPage} headers={['실사 번호', '창고', '시작 일시', '완료 일시', '상태']}
      render={r => [<button className="link" onClick={() => setSelected(r.id)}>#{r.id}</button>, r.warehouseName,
        dateTime(r.startedAt), dateTime(r.completedAt), <Badge status={r.status} />]} />
    {selected === 'new' ? <Register close={() => setSelected(null)} done={r => { setPage(0); read.refresh(); setSelected(r.id) }} />
      : selected && <Detail id={selected} close={() => setSelected(null)} changed={read.refresh} />}
  </div>
}
