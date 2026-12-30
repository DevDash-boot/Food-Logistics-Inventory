import { useEffect, useLayoutEffect, useRef, useState } from 'react'
import * as api from '../../api/returns.js'
import { errorMessage } from '../../api/client.js'
import { fetchOrders, fetchShipment, fetchProducts } from '../../api/outbound.js'
import { fetchLot } from '../../api/inventory.js'
import { locations } from '../../api/warehouse.js'
import { useAuth } from '../../auth/useAuth.js'
import { hasRole, ADMIN } from '../../auth/roles.js'
import { useRead, useAction, allPages, dateTime, types } from '../inventory/model.js'
import { Dialog, Field, Notice, Paged, Result, Table } from '../inventory/Shared.jsx'
import { DqIcon, MetricCard, StatusPill } from '../subscription/DashboardHeader.jsx'
import '../subscription/dq.css'
import SpotPicker from '../../components/SpotPicker.jsx'
import { confirmDialog } from '../../components/feedback.js'

const statuses = { REQUESTED: '접수', INSPECTING: '검수·처리 중', RESTOCKED: '재입고 완료', QUARANTINED: '격리 완료', DISPOSED: '폐기 완료', REJECTED: '반품 거부' }
const results = { RESTOCKABLE: '재판매 가능', QUARANTINE: '품질 보류·격리', DISPOSE: '폐기', REJECT: '반품 거부' }
const shippedOrders = () => allPages(fetchOrders, { status: 'SHIPPED', size: 100 })
const listReturns = (page, status) => api.fetchReturns({ page, size: 20, sort: 'id,desc', status })
const number = value => Number(value)

// 목록의 페이지·상태 필터와 무관하게 전체 반품 상태를 집계한다.
async function loadReturnOverview() {
  const rows = await allPages(api.fetchReturns, { size: 100, sort: 'id,desc' })
  const counts = { total: rows.length, requested: 0, inspecting: 0, finished: 0 }
  for (const row of rows) {
    if (row.status === 'REQUESTED') counts.requested++
    else if (row.status === 'INSPECTING') counts.inspecting++
    else if (['RESTOCKED', 'QUARANTINED', 'DISPOSED', 'REJECTED'].includes(row.status)) counts.finished++
  }
  return counts
}

// 실제 출고 LOT와 기존 반품을 기준으로 상품별 접수 가능 수량을 계산한다.
async function returnAvailability(outboundId) {
  const [shipment, previous, products] = await Promise.all([
    fetchShipment(outboundId),
    allPages(api.fetchReturns, { outboundOrderId: outboundId, size: 100 }),
    fetchProducts(),
  ])
  const lines = shipment.lines.filter(line => line.quantity > 0)
  const lots = await Promise.all([...new Set(lines.map(line => line.lotNumber))].map(fetchLot))
  const productBySku = new Map(products.map(product => [product.sku, product.id]))
  const productByLot = new Map(lots.map(lot => [lot.lotNumber, productBySku.get(lot.sku)]))
  const quantities = new Map()
  for (const line of lines) {
    const productId = productByLot.get(line.lotNumber)
    if (productId == null) throw new Error('출고 LOT의 상품 정보를 확인할 수 없습니다.')
    const item = quantities.get(productId) ?? { shipped: 0, returned: 0 }
    item.shipped += line.quantity
    quantities.set(productId, item)
  }
  for (const order of previous.filter(row => row.status !== 'REJECTED')) {
    for (const line of order.lines) {
      const item = quantities.get(line.productId)
      if (item) item.returned += line.quantity
    }
  }
  return quantities
}

const activeLocations = async () => (await allPages(locations, { size: 100, sort: 'code', status: 'ACTIVE' }))
  .filter(location => location.remainingCapacity > 0)

// 격리분은 가득 찼거나 비활성인 위치에도 존재
const allLocations = () => allPages(locations, { size: 100, sort: 'code' })

// 조회 조건이 바뀌어도 이전 목록을 새 응답이 올 때까지 유지한다.
function useReturnList(page, status) {
  const [version, setVersion] = useState(0)
  const [result, setResult] = useState(null)
  const key = JSON.stringify([page, status, version])
  useEffect(() => {
    let current = true
    listReturns(page, status).then(data => {
      if (current) setResult({ key, data })
    }).catch(error => {
      if (current) setResult(previous => ({ key, data: previous?.data, error: errorMessage(error) }))
    })
    return () => { current = false }
  }, [page, status, key])
  return {
    data: result?.data,
    error: result?.key === key ? result.error : undefined,
    loading: result?.key !== key,
    refresh: () => setVersion(v => v + 1),
  }
}

// 필터 결과가 짧아져도 기존 목록 영역을 유지해 스크롤이 튀지 않게 한다.
function StableResults({ read, children }) {
  const content = useRef(null)
  const [minHeight, setMinHeight] = useState(0)
  useLayoutEffect(() => {
    const observer = new ResizeObserver(entries => {
      const height = Math.ceil(entries[0].contentRect.height)
      setMinHeight(previous => Math.max(previous, height))
    })
    observer.observe(content.current)
    return () => observer.disconnect()
  }, [])
  return <div className="dq-stable-results" style={{ minHeight }} aria-busy={read.loading}>
    <div ref={content} className="dq-results-content" inert={Boolean(read.loading && read.data)}>{children}</div>
    {read.loading && read.data && <span className="dq-updating" role="status">목록 갱신 중…</span>}
  </div>
}

function Create({ close, done }) {
  const orders = useRead(shippedOrders)
  const [orderId, setOrderId] = useState('')
  const [quantities, setQuantities] = useState({})
  const action = useAction()
  const order = orders.data?.find(row => String(row.id) === orderId)
  const availability = useRead(orderId ? returnAvailability : null, orderId)
  function submit(e) {
    e.preventDefault()
    const lines = Object.entries(quantities).filter(([, qty]) => number(qty) > 0)
      .map(([productId, quantity]) => ({ productId: number(productId), quantity: number(quantity) }))
    if (!lines.length) return
    action.run(() => api.createReturn({ outboundOrderId: number(orderId), reason: new FormData(e.target).get('reason').trim(), lines }), done)
  }
  return <Dialog title="반품 접수" close={close} busy={action.busy}>
    <Result read={orders}>{rows => <form className="dq-form" onSubmit={submit}>
      <label>원출고<select required value={orderId} onChange={e => { setOrderId(e.target.value); setQuantities({}) }}>
        <option value="">출고 완료 건 선택</option>
        {rows.map(r => <option key={r.id} value={r.id}>#{r.id} · {r.customerName}</option>)}
      </select></label>
      {!rows.length && <p>출고 완료된 요청이 없습니다.</p>}
      {order && <Result read={availability}>{byProduct => <div className="dq-return-quantities">
        {order.lines.map(line => {
          const item = byProduct.get(line.productId) ?? { shipped: 0, returned: 0 }
          const remaining = Math.max(0, item.shipped - item.returned)
          return <label key={line.productId}>{line.productName} (상품 #{line.productId})
            <small>실제 출고 {item.shipped}개 · 기존 반품 {item.returned}개 · 접수 가능 {remaining}개</small>
            <input type="number" min="0" max={remaining} disabled={!remaining} value={quantities[line.productId] ?? 0}
              onChange={e => setQuantities({ ...quantities, [line.productId]: e.target.value })} />
          </label>
        })}
      </div>}</Result>}
      <label>반품 사유<textarea name="reason" required maxLength={255} /></label>
      <Notice error={action.error} />
      <button className="primary" disabled={!availability.data || !Object.values(quantities).some(v => number(v) > 0)}>접수</button>
    </form>}</Result>
  </Dialog>
}

function Inspection({ id, close, done }) {
  const action = useAction()
  function submit(e) {
    e.preventDefault()
    const f = new FormData(e.target)
    action.run(() => api.inspectReturn(id, { result: f.get('result'), note: f.get('note') }), done)
  }
  return <Dialog title="검수 판정" close={close} busy={action.busy}>
    <form className="dq-form" onSubmit={submit}>
      <label>판정<select name="result">{Object.entries(results).map(([v, label]) => <option key={v} value={v}>{label}</option>)}</select></label>
      <label>검수 메모<textarea name="note" maxLength={255} /></label>
      <Notice error={action.error} /><button className="primary">판정 저장</button>
    </form>
  </Dialog>
}

function Processing({ row, type, close, done }) {
  const shipment = useRead(fetchShipment, row.outboundOrderId)
  const storage = useRead(type === 'dispose' ? null : type === 'dispose-quarantine' ? allLocations : activeLocations)
  const action = useAction()
  const keys = useRef(new Map())
  const [lotId, setLotId] = useState('')
  const lotNumber = shipment.data?.lines.find(l => String(l.inventoryLotId) === lotId)?.lotNumber
  const lot = useRead(lotNumber ? fetchLot : null, lotNumber)
  const products = useRead(fetchProducts)
  // 조회에 실패하면 전체 위치를 그대로 표시
  const storageType = type === 'dispose-quarantine' ? undefined
    : products.data?.find(p => p.sku === lot.data?.sku)?.storageType
  const holds = location => lot.data?.locations.some(l =>
    l.warehouseName === location.warehouseName && l.locationCode === location.code) ?? false
  const choices = rows => rows.filter(r => !storageType || r.storageType === storageType)
    .sort((a, b) => holds(b) - holds(a))
  const title = { restock: '재입고', quarantine: '품질 보류·격리', dispose: '폐기', 'dispose-quarantine': '격리분 폐기' }[type]
  async function submit(e) {
    e.preventDefault()
    const f = new FormData(e.target)
    const body = { quantity: number(f.get('quantity')) }
    if (type !== 'dispose') {
      body.inventoryLotId = number(f.get('lot'))
      body.storageLocationId = number(f.get('location'))
    }
    if (type !== 'restock') body.reason = f.get('reason').trim()
    const signature = JSON.stringify(body)
    if (!keys.current.has(signature)) keys.current.set(signature, crypto.randomUUID())
    const line = shipment.data?.lines.find(l => l.inventoryLotId === body.inventoryLotId)
    const spot = storage.data?.find(l => l.id === body.storageLocationId)
    const summary = [line?.lotNumber, spot?.code, body.quantity + '개'].filter(Boolean).join(' · ')
    if (await confirmDialog(summary + '를 ' + title + ' 처리할까요?')) {
      action.run(() => api.processReturn(row.id, type, body, keys.current.get(signature)), done)
    }
  }
  return <Dialog title={`${title} 처리`} close={close} busy={action.busy}>
    <form className="dq-form" onSubmit={submit}>
      {type !== 'dispose' && <>
        <Result read={shipment}>{data => <label>원출고 LOT<select required name="lot" value={lotId} onChange={e => setLotId(e.target.value)}>
          <option value="">LOT 선택</option>{data.lines.filter(l => l.quantity > 0).map(l =>
            <option key={l.inventoryLotId + '-' + l.inventoryBalanceId} value={l.inventoryLotId}>
              {l.lotNumber} · #{l.inventoryLotId} · 출고 {l.quantity}개</option>)}
        </select></label>}</Result>
        <Result read={storage}>{rows => <SpotPicker label="보관 위치" spots={choices(rows).map(location => ({
          id: location.id, code: location.code,
          details: [location.warehouseName + ' · ' + types[location.storageType], '잔여 ' + location.remainingCapacity],
          badge: holds(location) && '이 LOT 보관 중',
        }))} />}</Result>
      </>}
      <Field label="처리 수량" name="quantity" type="number" min="1" />
      {type !== 'restock' && <label>처리 사유<textarea name="reason" required maxLength={255} /></label>}
      <Notice error={action.error} />
      <p>응답이 끊겼다면 상세를 새로 조회한 뒤 같은 내용으로 재시도하세요.</p>
      <button className={type.startsWith('dispose') ? 'danger' : 'primary'}>{title} 처리</button>
    </form>
  </Dialog>
}

function ReturnSteps({ row }) {
  const stage = row.status === 'REQUESTED' ? 1 : row.status === 'INSPECTING' ? 2 : 3
  const labels = ['반품 접수', '품질 검수', row.status === 'REJECTED' ? '반품 거부' : '후속 처리']
  return <ol className="dq-return-steps" aria-label="반품 처리 단계">
    {labels.map((label, index) => <li key={label} data-state={index < stage ? 'done' : index === stage ? 'current' : 'waiting'}
      aria-current={index === stage ? 'step' : undefined}>
      <span aria-hidden="true">{index < stage ? '✓' : index + 1}</span>{label}
    </li>)}
  </ol>
}

function Detail({ id, close, changed }) {
  const read = useRead(api.fetchReturn, id)
  const products = useRead(fetchProducts)
  const productOf = productId => products.data?.find(p => p.id === productId)
  const { user } = useAuth()
  const quality = hasRole(user, ['QUALITY_STAFF', ...ADMIN])
  const admin = hasRole(user, ADMIN)
  const [mode, setMode] = useState('')
  const [message, setMessage] = useState('')
  function done() {
    const labels = { inspection: '검수 판정', restock: '재입고', quarantine: '격리', dispose: '폐기', 'dispose-quarantine': '격리분 폐기' }
    setMessage(`${labels[mode] ?? '반품'} 처리 요청이 반영되었습니다.`)
    setMode(''); read.refresh(); changed()
  }
  return <>
    <Dialog title={`반품 상세 #${id}`} close={close}>
      {message && <div className="dq-return-result" role="status"><span aria-hidden="true">✓</span>
        <div><strong>{message}</strong><small>상세 상태에서 처리 결과를 확인하세요.</small></div></div>}
      <Result read={read}>{row => <>
        <ReturnSteps row={row} />
        <p><StatusPill value={row.status}>{statuses[row.status] ?? row.status}</StatusPill> · 원출고 #{row.outboundOrderId}</p>
        <p>반품 사유 · {row.reason}</p>
        <Table headers={['상품 / SKU', '보관 유형', '수량']} rows={row.lines.map(l => ({ ...l, id: l.productId }))}
          render={l => {
            const product = productOf(l.productId)
            return [product ? <>{product.name}<small>{product.sku}</small></> : `상품 #${l.productId}`,
              types[product?.storageType] ?? '—', l.quantity]
          }} />
        {row.inspection && <p>검수 · {results[row.inspection.result]} · {dateTime(row.inspection.inspectedAt)} · {row.inspection.note}</p>}
        <div className="dq-actions">
          {quality && row.status === 'REQUESTED' && <button onClick={() => setMode('inspection')}>검수 판정</button>}
          {quality && row.status === 'INSPECTING' && <>
            {row.inspection?.result === 'RESTOCKABLE' && <button onClick={() => setMode('restock')}>재입고</button>}
            {row.inspection?.result === 'QUARANTINE' && <button onClick={() => setMode('quarantine')}>격리</button>}
            {admin && row.inspection?.result === 'DISPOSE' && <button onClick={() => setMode('dispose')}>폐기</button>}
          </>}
          {admin && row.inspection?.result === 'QUARANTINE' && ['INSPECTING', 'QUARANTINED'].includes(row.status)
            && <button onClick={() => setMode('dispose-quarantine')}>격리분 폐기</button>}
          <button onClick={read.refresh}>새로고침</button>
        </div>
      </>}</Result>
    </Dialog>
    {mode === 'inspection' && <Inspection id={id} close={() => setMode('')} done={done} />}
    {mode && mode !== 'inspection' && read.data && <Processing row={read.data} type={mode} close={() => setMode('')} done={done} />}
  </>
}

export default function ReturnQualityPage() {
  const [page, setPage] = useState(0)
  const [status, setStatus] = useState('')
  const [selected, setSelected] = useState(null)
  const read = useReturnList(page, status)
  const overview = useRead(loadReturnOverview)
  const counts = overview.data
  function refreshReturns() { read.refresh(); overview.refresh() }
  return <div className="inv iv dq-page dq-return-page">
    <section className="dq-overview" aria-label="전체 반품 현황">
      <div className="dq-overview-heading">
        <div>
          <h1 className="dq-return-heading">반품·품질</h1>
          <p className="dq-return-description">반품 접수 목록에서 상세 보기를 눌러 검수하고 재입고·격리·폐기를 처리할 수 있습니다.</p>
        </div>
        <div className="dq-return-overview-actions">
          <button type="button" className="primary" onClick={() => setSelected('new')}>＋ 반품 접수</button>
        </div>
      </div>
      {overview.error && <p role="alert">{overview.error} <button type="button" onClick={overview.refresh}>다시 조회</button></p>}
      <div className="dq-metric-grid">
        <MetricCard icon="box" tone="blue" label="전체 반품" value={counts?.total ?? '—'} caption="전체 상태 합계" />
        <MetricCard icon="clock" tone="amber" label="접수 대기" value={counts?.requested ?? '—'} caption="검수 전" />
        <MetricCard icon="inspect" tone="violet" label="검수·처리 중" value={counts?.inspecting ?? '—'} caption="판정 및 후속 처리" />
        <MetricCard icon="check" tone="green" label="처리 종료" value={counts?.finished ?? '—'} caption="종료 상태 합계" />
      </div>
    </section>
    <section className="dq-section">
      <div className="dq-section-title"><span className="dq-section-icon"><DqIcon name="receipt" /></span>
        <div><span className="dq-kicker">RETURN REGISTER</span><h2>반품 접수 목록</h2></div>
      </div>
      <div className="dq-tabs" aria-label="반품 상태 필터">{Object.entries({ '': '전체', ...statuses }).map(([v, label]) =>
        <button key={v} aria-pressed={status === v} onClick={() => { setStatus(v); setPage(0) }}>{label}</button>)}</div>
      <StableResults read={read}>
        <Paged read={read} setPage={setPage} headers={['반품 번호', '원출고', '사유', '상태', '상세']}
          render={r => [`#${r.id}`, `#${r.outboundOrderId}`, r.reason,
            <StatusPill value={r.status}>{statuses[r.status] ?? r.status}</StatusPill>,
            <button type="button" className="dq-detail-button" onClick={() => setSelected(r.id)} aria-label={`반품 #${r.id} 상세 보기`}>상세 보기 <span aria-hidden="true">→</span></button>]} />
      </StableResults>
    </section>
    {selected === 'new' ? <Create close={() => setSelected(null)} done={r => { setPage(0); setStatus(''); refreshReturns(); setSelected(r.id) }} />
      : selected && <Detail id={selected} close={() => setSelected(null)} changed={refreshReturns} />}
  </div>
}
