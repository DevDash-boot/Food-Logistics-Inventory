import { useState } from 'react'
import { Link } from 'react-router'
import * as wh from '../../api/warehouse.js'
import { suppliers, saveSupplier, deleteSupplier } from '../../api/inventory.js'
import { states, useAccess, useAction, useRead } from './model.js'
import { Badge, Dialog, Field, Heading, Notice, Paged, Select } from './Shared.jsx'
import { confirmDialog } from '../../components/feedback.js'

export default function Masters({ warehouse = false }) {
  const title = warehouse ? '창고' : '거래처'
  const limit = warehouse ? 255 : 100
  const { write } = useAccess()
  const [edit, setEdit] = useState(null)
  const [page, setPage] = useState(0)
  const [sort, setSort] = useState('ID')
  const [message, setMessage] = useState('')
  const read = useRead(warehouse ? wh.warehouses : suppliers, warehouse ? page : { page, sort })
  const action = useAction()
  function open(row) { setEdit(row); action.clear(); setMessage('') }
  function done(msg) { setEdit(null); setPage(0); read.refresh(); setMessage(msg) }
  function submit(e) {
    e.preventDefault()
    const data = Object.fromEntries(new FormData(e.target))
    const body = { name: data.name.trim(), ...(edit.id ? { status: data.status } : { code: data.code.trim() }) }
    action.run(() => (warehouse ? wh.saveWarehouse : saveSupplier)(edit.id, body), () => done('저장했습니다.'))
  }
  async function remove() {
    if (await confirmDialog(edit.name + ' 삭제를 진행할까요?' + (warehouse ? ' 먼저 창고 내 보관 위치를 모두 삭제해 주세요.' : ''), { danger: true }))
      action.run(() => (warehouse ? wh.deleteWarehouse : deleteSupplier)(edit.id), () => done('삭제했습니다.'))
  }
  return <div className="inv iv">
    <Heading title={title + ' 관리'} hint={warehouse ? '창고별 보관 위치와 남은 용량을 확인하세요.' : '입고에 사용하는 거래처와 사용 상태를 관리합니다.'}>
      {write && <button className="primary" onClick={() => open({})}>＋ {title} 등록</button>}
    </Heading>
    {!warehouse && <div className="iv-bar"><Select label="정렬" options={{ ID: '최근순', NAME: '이름순', CODE: '코드순' }}
      value={sort} onChange={e => { setPage(0); setSort(e.target.value) }} /></div>}
    <Notice message={message} />
    <Paged read={read} setPage={setPage} headers={[title + '명', '코드', '상태', ...(warehouse ? ['위치'] : [])]}
      render={r => [write ? <button className="link" onClick={() => open(r)}>{r.name}</button> : r.name,
        r.code, <Badge status={r.status} />, ...(warehouse ? [<Link to={'/inventory/locations?warehouseId=' + r.id}>보관 위치 보기</Link>] : [])]} />
    {edit && <Dialog title={title + (edit.id ? ' 수정' : ' 등록')} close={() => setEdit(null)} busy={action.busy}>
      <form onSubmit={submit}>
        <div className="iv-grid">
          <Field label={title + '명'} name="name" defaultValue={edit.name} maxLength={limit} pattern=".*\S.*" />
          <Field label="코드" name="code" disabled={!!edit.id} defaultValue={edit.code} maxLength={warehouse ? 255 : 50} pattern=".*\S.*" />
          {edit.id && <Select label="사용 상태" options={states} name="status" defaultValue={edit.status} />}
        </div>
        <Notice error={action.error} />
        <div className="iv-end">{edit.id && <button type="button" className="danger" onClick={remove}>삭제</button>}
          <button className="primary">{edit.id ? '저장' : '등록'}</button></div>
      </form>
    </Dialog>}
  </div>
}
