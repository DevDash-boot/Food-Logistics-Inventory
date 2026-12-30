import { useEffect, useState } from 'react'
import * as api from '../../api/inventory.js'
import { dateTime, phases, useAccess, useAction, useRead } from './model.js'
import { Badge, Dialog, Field, Heading, Notice, Paged, Select } from './Shared.jsx'
import { LocationRows, LocationSelect, WarehouseSelect } from './Locations.jsx'
import MoveForm from './MoveForm.jsx'
import { confirmDialog } from '../../components/feedback.js'

const reasons = { MANUAL_CANCEL: '사용자 취소', INSUFFICIENT_STOCK: '가용 재고 부족', INSUFFICIENT_CAPACITY: '도착지 공간 부족' }

// 시작과 완료를 이어서 처리한다. 완료에 실패하면 진행 중 상태로 남아 완료 버튼으로 다시 시도한다
async function startAndComplete(id) {
  await api.startMovement(id)
  return api.completeMovement(id)
}

function Source({ close, done }) {
  const [warehouse, setWarehouse] = useState('')
  const [location, setLocation] = useState('')
  const [row, setRow] = useState(null)
  if (row) return <MoveForm row={row} close={() => setRow(null)} done={done} />
  return <Dialog title="이동할 재고 선택" close={close}>
    <div className="iv-grid">
      <WarehouseSelect activeOnly value={warehouse} change={id => { setWarehouse(id); setLocation('') }} />
      <LocationSelect warehouseId={warehouse} value={location} change={setLocation} />
    </div>
    {location && <LocationRows key={location} locationId={location} actionLabel="대상"
      action={r => <button disabled={!r.availableQuantity} onClick={() => setRow(r)}>선택</button>} />}
  </Dialog>
}

export default function Movements() {
  const [query, setQuery] = useState({ page: 0 })
  const [creating, setCreating] = useState(false)
  const [detail, setDetail] = useState(null)
  const [message, setMessage] = useState('')
  const read = useRead(api.movements, query)
  const action = useAction()
  const { request, write } = useAccess()
  // 메인 화면의 작업자가 완료하는 등 밖에서 바뀌면 목록을 다시 읽는다
  const { refresh } = read
  useEffect(() => {
    if (!window.BroadcastChannel) return
    const channel = new BroadcastChannel(api.MOVEMENT_CHANNEL)
    channel.onmessage = () => refresh()
    return () => channel.close()
  }, [refresh])
  async function transition(row, fn, verb) {
    if (!await confirmDialog('#' + row.id + ' · ' + row.productName + ' ' + row.quantity + '개 이동을 ' + verb + '할까요?')) return
    setMessage('')
    action.run(() => fn(row.id), data => {
      setMessage('#' + data.id + ' 이동 ' + phases[data.status])
      read.refresh()
    }, () => {
      // 완료 요청이 409여도 서버에서 자동 취소를 커밋할 수 있다.
      read.refresh()
      setMessage('최신 이력을 다시 조회했습니다. 취소 여부와 사유를 확인하세요.')
    })
  }
  return <div className="inv iv">
    <Heading title="재고 이동" hint="같은 창고 안에서 재고를 옮깁니다. 이동 번호를 누르면 처리 이력을 볼 수 있습니다.">
      {request && <button className="primary" onClick={() => setCreating(true)}>＋ 이동 요청</button>}
    </Heading>
    <form id="movement-filters" className="iv-bar inv-panel" onSubmit={e => {
      e.preventDefault(); setQuery({ ...Object.fromEntries(new FormData(e.target)), page: 0 })
    }}>
      <Select label="이동 상태" options={phases} name="status" empty="전체" />
      <Field label="LOT 번호" name="lotNumber" required={false} />
      <Field label="요청 시작일" type="date" name="requestedFrom" required={false} />
      <Field label="요청 종료일" type="date" name="requestedTo" required={false} />
      <button className="primary">조회</button>
      <button type="reset" onClick={() => setQuery({ page: 0 })}>초기화</button>
    </form>
    <Notice error={action.error} /><Notice message={message} />
    <fieldset disabled={action.busy}>
      <Paged read={read} setPage={page => setQuery({ ...query, page })}
        headers={['이동 번호', '상품 / LOT', '창고 / 경로', '수량', '상태', '작업']}
        render={r => [<><button className="link" onClick={() => setDetail(r)}>#{r.id}</button><small>{dateTime(r.requestedAt)}</small></>,
          <>{r.productName}<small>{r.lotNumber}</small></>, <>{r.warehouseName}<small>{r.fromLocationCode} → {r.toLocationCode}</small></>,
          r.quantity, <><Badge status={r.status} /><small>{reasons[r.cancelReason]}</small></>,
          write && ['REQUESTED','IN_PROGRESS'].includes(r.status) ? <div className="iv-actions">
            {r.status === 'REQUESTED' ? <>
              <button className="primary" onClick={() => transition(r, startAndComplete, '바로 완료')}>바로 완료</button>
              <button onClick={() => transition(r, api.startMovement, '시작')}>시작</button>
            </> : <button className="primary" onClick={() => transition(r, api.completeMovement, '완료')}>완료</button>}
            <button onClick={() => transition(r, api.cancelMovement, '취소')}>취소</button>
          </div> : '—']} />
    </fieldset>
    {creating && <Source close={() => setCreating(false)} done={r => {
      setCreating(false); action.clear(); setMessage('이동 #' + r.id + ' 요청을 등록했습니다.')
      setQuery({ page: 0 }); read.refresh()
      document.getElementById('movement-filters')?.reset()
    }} />}
    {detail && <Dialog title={'이동 이력 #' + detail.id} close={() => setDetail(null)}>
      <strong>{detail.productName} · {detail.lotNumber} · {detail.quantity}개</strong>
      <p>{detail.warehouseName} · {detail.fromLocationCode} → {detail.toLocationCode}</p>
      <p>요청 사유 · {detail.reason}</p>
      {Object.entries({ requested: '요청', started: '시작', completed: '완료', cancelled: '취소' }).map(([key, label]) =>
        detail[key + 'At'] && <p className="iv-note" key={key}>{label} · {dateTime(detail[key + 'At'])} · {detail[key + 'ByName'] ?? '자동 처리'}</p>)}
      {detail.cancelReason && <p>취소 사유 · {reasons[detail.cancelReason]}</p>}
    </Dialog>}
  </div>
}
