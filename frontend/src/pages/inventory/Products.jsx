import { useState } from 'react'
import * as api from '../../api/inventory.js'
import { groups, pair, states, types, useAccess, useAction, useRead } from './model.js'
import { Badge, Dialog, Field, Heading, Notice, Paged, Result, Select, Table } from './Shared.jsx'
import { confirmDialog } from '../../components/feedback.js'

function CategoryManager({ changed, close }) {
  const [group, setGroup] = useState('DAIRY')
  const read = useRead(api.categories, group)
  const action = useAction()
  const [edit, setEdit] = useState({})
  function done() {
    setEdit({})
    read.refresh()
    changed()
  }
  function submit(e) {
    e.preventDefault()
    const name = e.target.elements.categoryName.value.trim()
    if (name) action.run(() => api.saveCategory(edit.id, edit.id ? { name } : { name, categoryGroup: group }), done)
  }
  return <Dialog title="카테고리 관리" close={close} busy={action.busy}>
    <Select label="대분류" options={groups} value={group} onChange={e => {
      setGroup(e.target.value); setEdit({}); action.clear()
    }} />
    <form className="iv-bar" key={group + edit.id} onSubmit={submit}>
      <Field label={edit.id ? '상세 카테고리 수정' : '상세 카테고리 등록'} name="categoryName"
        defaultValue={edit.name} pattern=".*\S.*" maxLength={100} />
      <button className="primary">{edit.id ? '저장' : '추가'}</button>
      {edit.id && <button type="button" onClick={() => setEdit({})}>취소</button>}
    </form>
    <Notice error={action.error} />
    <Result read={read}>{rows => <Table headers={['상세 카테고리', '관리']} rows={rows} render={r => [
      r.name, <div className="iv-actions"><button onClick={() => setEdit(r)}>수정</button>
        <button className="danger" onClick={async () => {
          if (await confirmDialog(r.name + ' 카테고리를 삭제할까요? 연결된 상품이 있으면 삭제할 수 없습니다.', { danger: true }))
            action.run(() => api.deleteCategory(r.id), done)
        }}>삭제</button></div>,
    ]} />}</Result>
  </Dialog>
}

function ProductForm({ item, save, remove }) {
  const [group, setGroup] = useState(item.categoryGroup ?? 'UNCATEGORIZED')
  const cats = useRead(api.categories, group)
  const { write } = useAccess()
  const editing = !!item.id
  function submit(e) {
    e.preventDefault()
    const f = Object.fromEntries(new FormData(e.target))
    const body = {
      name: f.name.trim(), categoryGroup: group, categoryId: Number(f.categoryId) || null,
      imminentDays: Number(f.near), minShippableDays: Number(f.min),
      ...(editing ? { status: f.status } : { sku: f.sku.trim(), storageType: f.storageType }),
    }
    save(body)
  }
  return <form onSubmit={submit}>
    <fieldset disabled={!write}>
      <h3>기본 정보</h3>
      <div className="iv-grid">
        <Field label="상품명" name="name" maxLength={100} defaultValue={item.name} pattern=".*\S.*" />
        <Field label="SKU" name="sku" maxLength={50} disabled={editing} defaultValue={item.sku} pattern=".*\S.*" />
        <Select label="보관 유형" name="storageType" options={types} disabled={editing} defaultValue={item.storageType} />
        <Select label="사용 상태" name="status" disabled={!editing} options={states} defaultValue={item.status ?? 'INACTIVE'} />
        <Select label="대분류" options={groups} value={group} onChange={e => setGroup(e.target.value)} />
        <Result read={cats}>{data => <Select key={group} label="상세 카테고리" name="categoryId" empty="선택 안 함"
          options={pair(data)} defaultValue={group === item.categoryGroup ? item.categoryId ?? '' : ''} />}</Result>
      </div>
      <p>{editing ? 'SKU와 보관 유형은 등록 후 변경할 수 없습니다.' : '신규 상품은 미사용으로 등록됩니다. 수정에서 사용 상태를 변경하세요.'}</p>
      <h3>유통기한 정책</h3>
      <div className="iv-grid">
        <Field label="임박 기준 (일)" type="number" min="0" max="2147483647" name="near" defaultValue={item.imminentDays ?? 7} />
        <Field label="출고 최소 잔여일 (일)" type="number" min="0" max="2147483647" name="min" defaultValue={item.minShippableDays ?? 1} />
      </div>
    </fieldset>
    {write && <div className="iv-end">
      {editing && <button className="danger" type="button" onClick={remove}>상품 삭제</button>}
      <button className="primary" disabled={!cats.data}>{editing ? '저장' : '등록'}</button>
    </div>}
  </form>
}

export default function Products() {
  const { write } = useAccess()
  const [filters, setFilters] = useState({ page: 0, sort: 'ID', categoryGroup: '', categoryId: '' })
  const [edit, setEdit] = useState(null)
  const [manage, setManage] = useState(false)
  const [message, setMessage] = useState('')
  const read = useRead(api.products, filters)
  const cats = useRead(filters.categoryGroup ? api.categories : null, filters.categoryGroup)
  const detail = useRead(edit?.id ? api.product : null, edit?.id)
  const action = useAction()
  const change = patch => setFilters({ ...filters, page: 0, ...patch })
  function done(text) {
    setEdit(null); setMessage(text); change({ categoryId: '', categoryGroup: '' }); read.refresh()
  }
  function open(item) { action.clear(); setMessage(''); setEdit(item) }
  return <div className="inv iv">
    <Heading title="상품 관리" hint="상품명을 눌러 기본 정보와 유통기한 정책을 확인하세요.">
      {write && <><button onClick={() => setManage(true)}>카테고리 관리</button>
        <button className="primary" onClick={() => open({})}>＋ 상품 등록</button></>}
    </Heading>
    <div className="inv-panel iv-bar">
      <Select label="대분류" value={filters.categoryGroup} empty="전체" options={groups}
        onChange={e => change({ categoryGroup: e.target.value, categoryId: '' })} />
      <Select label="상세 카테고리" disabled={!cats.data} value={filters.categoryId} options={pair(cats.data ?? [])}
        empty="전체" onChange={e => change({ categoryId: e.target.value })} />
      <Select label="정렬" options={{ ID: '최근순', SKU: 'SKU순', NAME: '상품명순' }} value={filters.sort}
        onChange={e => change({ sort: e.target.value })} />
    </div>
    <Notice error={cats.error} message={message} />
    <Paged read={read} setPage={page => change({ page })}
      headers={['상품명 / SKU', '카테고리', '보관', '임박 기준', '최소 잔여일', '상태']}
      render={r => [<><button className="link" onClick={() => open(r)}>{r.name}</button><small>{r.sku}</small></>,
        <>{groups[r.categoryGroup]}<small>{r.categoryName}</small></>, types[r.storageType],
        r.imminentDays + '일', r.minShippableDays + '일', <Badge status={r.status} />]} />
    {manage && <CategoryManager close={() => setManage(false)} changed={() => { change({ categoryId: '' }); read.refresh(); cats.refresh() }} />}
    {edit && <Dialog busy={action.busy} close={() => setEdit(null)} title={!edit.id ? '상품 등록' : write ? '상품 수정' : '상품 상세'}>
      <Result read={edit.id ? detail : { data: {} }}>{item => <ProductForm item={item}
        save={body => action.run(() => api.saveProduct(edit.id, body), () => done('상품을 저장했습니다.'))}
        remove={async () => {
          if (await confirmDialog(item.name + ' 상품을 삭제할까요? 재고가 남아 있으면 삭제할 수 없습니다.', { danger: true }))
            action.run(() => api.deleteProduct(item.id), () => done('상품을 삭제했습니다.'))
        }} />}</Result>
      <Notice error={action.error} />
    </Dialog>}
  </div>
}
