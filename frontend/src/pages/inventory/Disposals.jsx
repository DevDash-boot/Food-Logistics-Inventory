// 만료 재고 폐기: 관리자가 승인하거나 반려하고, 재고 담당이 실제로 폐기한 수량을 입력한다
import { useState } from 'react'
import { useSearchParams } from 'react-router'
import * as api from '../../api/inventory.js'
import { confirmDialog } from '../../components/feedback.js'
import { DISPOSAL_STATUS, actionsFor, remainingOf } from './disposal.js'
import { dateTime, useAccess, useAction, useRead } from './model.js'
import { Dialog, Field, Heading, Notice, Paged, Result, Select } from './Shared.jsx'

const options = Object.entries(DISPOSAL_STATUS).map(([key, [label]]) => [key, label])
// 자동 요청은 매일 새벽 만료 재고를 찾아 만들어 요청한 사람이 없다
const requester = r => r.source === 'SCHEDULED' ? '자동 요청' : r.requestedByName ?? '—'

function Status({ status }) {
  const [label, tone] = DISPOSAL_STATUS[status] ?? [status, 'idle']
  return <span className="badge" data-tone={tone}>{label}</span>
}

function Reject({ row, close, done }) {
  const action = useAction()
  function submit(e) {
    e.preventDefault()
    const reason = new FormData(e.target).get('reason').trim()
    action.run(() => api.rejectDisposal(row.id, reason), () => done('폐기 요청을 반려했습니다.'))
  }
  return <Dialog title={'폐기 요청 반려 #' + row.id} close={close} busy={action.busy}>
    <p>{row.productName} · {row.lotNumber} · {row.requestedQuantity}개</p>
    <p>반려하면 재고 수량은 바뀌지 않습니다.</p>
    <form onSubmit={submit}>
      <Field label="반려 사유" name="reason" maxLength={1000} pattern=".*\S.*" />
      <Notice error={action.error} />
      <div className="iv-end"><button className="primary">반려</button></div>
    </form>
  </Dialog>
}

function Process({ row, close, done }) {
  const action = useAction()
  const remaining = remainingOf(row)
  async function submit(e) {
    e.preventDefault()
    const quantity = Number(new FormData(e.target).get('quantity'))
    if (!await confirmDialog(row.productName + ' ' + quantity + '개를 폐기 처리할까요? 처리한 수량은 되돌릴 수 없습니다.', { danger: true })) return
    action.run(() => api.processDisposal(row.id, quantity), () => done(quantity + '개를 폐기 처리했습니다.'))
  }
  return <Dialog title={'폐기 처리 #' + row.id} close={close} busy={action.busy}>
    <p>{row.productName} · {row.lotNumber} · {row.warehouseName} {row.locationCode}</p>
    <p>승인 {row.requestedQuantity}개 · 폐기 {row.disposedQuantity}개 · 남은 수량 {remaining}개</p>
    <form onSubmit={submit}>
      <Field label="실제로 폐기한 수량" name="quantity" type="number" min="1" max={remaining} defaultValue={remaining} />
      <Notice error={action.error} />
      <div className="iv-end"><button className="primary">폐기 처리</button></div>
    </form>
  </Dialog>
}

function Detail({ id, close, changed }) {
  const access = useAccess()
  const read = useRead(api.disposal, id)
  const action = useAction()
  const [open, setOpen] = useState(null)
  const [message, setMessage] = useState('')
  function done(text) {
    setOpen(null); setMessage(text); read.refresh(); changed()
  }
  async function approve(row) {
    if (!await confirmDialog(row.productName + ' ' + row.requestedQuantity + '개의 폐기를 승인할까요? 승인한 수량은 격리 재고로 옮겨집니다.')) return
    action.run(() => api.approveDisposal(id), () => done('폐기를 승인했습니다. 실제로 버린 뒤 폐기 처리를 입력하세요.'), read.refresh)
  }
  if (open) {
    const Form = open.type === 'reject' ? Reject : Process
    return <Form row={open.row} close={() => { setOpen(null); read.refresh() }} done={done} />
  }
  return <Dialog title={'폐기 요청 상세 #' + id} close={close} busy={action.busy}>
    <Notice error={action.error} message={message} />
    <Result read={read}>{row => {
      const actions = actionsFor(row, access)
      return <>
        <strong>{row.productName} · {row.lotNumber} <Status status={row.status} /></strong>
        <p>{row.warehouseName} · {row.locationCode} · 유통기한 {row.expirationDate}</p>
        <p>요청 {row.requestedQuantity}개 · 폐기 {row.disposedQuantity}개 · 남은 수량 {remainingOf(row)}개</p>
        <p>요청 사유 · {row.reason}</p>
        <p className="iv-note">요청 · {dateTime(row.requestedAt)} · {requester(row)}</p>
        {row.decidedAt && <p className="iv-note">{row.status === 'REJECTED' ? '반려' : '승인'} · {dateTime(row.decidedAt)} · {row.decidedByName}</p>}
        {row.rejectionReason && <p>반려 사유 · {row.rejectionReason}</p>}
        {row.completedAt && <p className="iv-note">폐기 완료 · {dateTime(row.completedAt)}</p>}
        {row.status === 'PENDING_APPROVAL' && !access.admin && <p>관리자가 승인하면 폐기 처리할 수 있습니다.</p>}
        <div className="iv-end">
          {actions.includes('reject') && <button className="danger" onClick={() => setOpen({ type: 'reject', row })}>반려</button>}
          {actions.includes('approve') && <button className="primary" onClick={() => approve(row)}>승인</button>}
          {actions.includes('process') && <button className="primary" onClick={() => setOpen({ type: 'process', row })}>폐기 처리</button>}
        </div>
      </>
    }}</Result>
  </Dialog>
}

export default function Disposals() {
  // 대시보드에서 상태를 골라 들어온다
  const [params, setParams] = useSearchParams()
  const status = Object.hasOwn(DISPOSAL_STATUS, params.get('status') ?? '') ? params.get('status') : ''
  const page = Math.max(0, Math.trunc(Number(params.get('page'))) || 0)
  const read = useRead(api.disposals, { status, page })
  const [selected, setSelected] = useState(null)
  const change = next => setParams(Object.fromEntries(Object.entries({ status, ...next }).filter(([, value]) => value)))
  return <div className="inv iv">
    <Heading title="만료 재고 폐기" hint="요청 번호를 눌러 승인·반려하거나 폐기한 수량을 입력하세요. 만료 재고는 매일 새벽 2시에 자동으로 요청됩니다." />
    <div className="iv-bar inv-panel">
      <Select label="처리 상태" empty="전체" options={options} value={status} onChange={e => change({ status: e.target.value })} />
    </div>
    <Paged read={read} setPage={next => change({ page: next })}
      headers={['요청 번호', '상품 / LOT', '창고 / 위치', '유통기한', '요청 수량', '폐기 수량', '상태', '요청자']}
      render={r => [<><button className="link" onClick={() => setSelected(r.id)}>#{r.id}</button><small>{dateTime(r.requestedAt)}</small></>,
        <>{r.productName}<small>{r.lotNumber}</small></>, <>{r.warehouseName}<small>{r.locationCode}</small></>, r.expirationDate,
        r.requestedQuantity, r.disposedQuantity, <Status status={r.status} />, requester(r)]} />
    {selected && <Detail id={selected} close={() => setSelected(null)} changed={read.refresh} />}
  </div>
}
