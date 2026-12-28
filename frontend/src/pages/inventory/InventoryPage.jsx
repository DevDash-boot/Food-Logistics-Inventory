import { useEffect, useRef, useState } from 'react'
import { useSearchParams } from 'react-router'
import { errorMessage } from '../../api/client.js'
import { fetchInventory, fetchLot } from '../../api/inventory.js'
import './inventory.css'

const filters = [
  ['', '전체'], ['EXPIRING', '유통기한 임박'], ['EXPIRED', '만료'], ['QUARANTINED', '격리'],
]
const quantities = [
  ['availableQuantity', '가용', 'ok'],
  ['allocatedQuantity', '할당', 'info'],
  ['quarantinedQuantity', '격리', 'warn'],
  ['totalQuantity', '합계', undefined],
]
const number = (value) => value.toLocaleString('ko-KR')
const seoulDate = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul' })

function StockTable({ rows, onSelect, total }) {
  const today = seoulDate.format(new Date())
  return (
    <div className="inv-table-wrap">
      <table className="inv-table" aria-label={onSelect ? '상품·LOT별 재고' : 'LOT 보관 위치별 재고'}>
        <thead>
          <tr>
            {onSelect && <><th>상품명 / SKU</th><th>LOT 번호</th><th>유통기한</th></>}
            <th>창고 / 위치</th>
            {quantities.map(([key, label]) => <th className="inv-num" key={key}>{label}</th>)}
          </tr>
        </thead>
        <tbody>
          {rows.map(row => (
            <tr key={row.id ?? row.inventoryBalanceId}>
              {onSelect && <>
                <td data-label="상품명 / SKU"><strong>{row.productName}</strong><small>{row.sku}</small></td>
                <td data-label="LOT 번호">
                  <button className="inv-link" onClick={() => onSelect(row.lotNumber)}>{row.lotNumber}</button>
                </td>
                <td data-label="유통기한">
                  {row.expirationDate ?? '미등록'}
                  {row.expirationDate && row.expirationDate <= today && (
                    <small><span className="badge" data-tone={row.expirationDate < today ? 'error' : 'warn'}>
                      {row.expirationDate < today ? '만료' : '오늘 만료'}
                    </span></small>
                  )}
                </td>
              </>}
              <td data-label="창고 / 위치">{row.warehouseName}<small>{row.locationCode}</small></td>
              {quantities.map(([key, label]) => (
                <td key={key} className="inv-num" data-label={label}>{number(row[key])}</td>
              ))}
            </tr>
          ))}
        </tbody>
        {total && <tfoot><tr>
          <th>LOT 전체</th>
          {quantities.map(([key, label]) => (
            <td key={key} className="inv-num" data-label={label}>{number(total[key])}</td>
          ))}
        </tr></tfoot>}
      </table>
    </div>
  )
}

function LotDialog({ lotNumber, onClose }) {
  const ref = useRef(null)
  const [lot, setLot] = useState(null)
  const [error, setError] = useState('')
  useEffect(() => {
    const dialog = ref.current
    dialog.showModal()
    let active = true
    fetchLot(lotNumber).then(data => {
      if (active) setLot(data)
    }).catch(err => {
      if (active) setError(err.status === 409
        ? '이 LOT 번호를 사용하는 상품이 여러 개라 상세 정보를 구분할 수 없습니다.'
        : errorMessage(err))
    })
    return () => {
      active = false
      dialog.close()
    }
  }, [lotNumber])

  return (
    <dialog className="inv-dialog" ref={ref} onCancel={onClose} aria-labelledby="lot-title">
      <div className="inv-head">
        <h2 id="lot-title">LOT 상세 · {lotNumber}</h2>
        <button className="inv-btn" onClick={onClose}>닫기</button>
      </div>
      {error ? <p role="alert">{error}</p> : !lot ? <p role="status">LOT 조회 중…</p> : <>
        <strong>{lot.productName} · {lot.sku}</strong>
        <p>제조일 {lot.manufacturedDate ?? '미등록'} · 유통기한 {lot.expirationDate ?? '미등록'}</p>
        <StockTable rows={lot.locations} total={lot} />
      </>}
    </dialog>
  )
}

function InventoryList({ filter, query, page, change }) {
  const [result, setResult] = useState(null)
  const [error, setError] = useState('')
  const [lot, setLot] = useState(null)
  useEffect(() => {
    const controller = new AbortController()
    const { signal } = controller
    fetchInventory(filter, signal).then(data => {
      if (!signal.aborted) setResult(data)
    }).catch(err => {
      if (!signal.aborted) setError(errorMessage(err))
    })
    return () => controller.abort()
  }, [filter])

  if (error) return <p role="alert">{error}</p>
  if (!result) return <p role="status">재고 조회 중…</p>
  const term = query.toLowerCase()
  const rows = term ? result.rows.filter(row =>
    [row.productName, row.sku, row.lotNumber, row.warehouseName, row.locationCode]
      .some(value => value?.toLowerCase().includes(term))) : result.rows
  if (!rows.length) return <p className="inv-empty" role="status">조회 조건에 맞는 재고가 없습니다.</p>

  const pages = Math.ceil(rows.length / result.size)
  const current = Math.min(page, pages - 1)
  const start = current * result.size
  return (
    <>
      <div className="inv-summary" role="status">
        <strong>조회 결과 {number(rows.length)}건</strong>
        <span>전체 검색 결과 기준 · 만료 수량도 각 재고 상태에 포함</span>
      </div>
      <section className="kpis" aria-label="조회 결과 수량">
        {quantities.map(([key, label, tone]) => (
          <div className="kpi" data-tone={tone} key={key}>
            <small>{label === '합계' ? '총 재고' : label + ' 재고'}</small>
            <strong>{number(rows.reduce((sum, item) => sum + item[key], 0))}개</strong>
          </div>
        ))}
      </section>
      <StockTable rows={rows.slice(start, start + result.size)} onSelect={setLot} />
      {pages > 1 && <nav className="inv-pager" aria-label="재고 페이지">
        <button className="inv-btn" disabled={!current} onClick={() => change({ page: current - 1 })}>이전</button>
        {current + 1} / {pages}
        <button className="inv-btn" disabled={current + 1 >= pages} onClick={() => change({ page: current + 1 })}>다음</button>
      </nav>}
      {lot && <LotDialog lotNumber={lot} onClose={() => setLot(null)} />}
    </>
  )
}

export default function InventoryPage() {
  const [params, setParams] = useSearchParams()
  const [revision, setRevision] = useState(0)
  const filter = filters.find(([key]) => key === params.get('status'))?.[0] ?? ''
  const query = params.get('q')?.trim() ?? ''
  const page = Number(params.get('page'))
  function change({ status = filter, q = query, page = 0 }) {
    const next = new URLSearchParams()
    if (status) next.set('status', status)
    if (q) next.set('q', q)
    if (page) next.set('page', page)
    setParams(next)
  }
  return (
    <div className="inv">
      <div className="inv-head">
        <div>
          <h1>재고 현황</h1>
          <p>LOT 번호를 누르면 해당 LOT의 모든 보관 위치와 수량을 확인할 수 있습니다.</p>
        </div>
        <button className="inv-btn" onClick={() => setRevision(value => value + 1)}>새로고침</button>
      </div>
      <div className="inv-panel">
        <div className="inv-filters" role="group" aria-label="재고 구분">
          {filters.map(([key, label]) => (
            <button key={key} className="inv-btn" aria-pressed={filter === key}
              onClick={() => change({ status: key })}>{label}</button>
          ))}
        </div>
        <form key={params.toString()} role="search" onSubmit={event => {
          event.preventDefault()
          change({ q: event.currentTarget.elements.keyword.value.trim() })
        }}>
          <input type="search" name="keyword" aria-label="재고 검색" placeholder="상품명, SKU, LOT 번호, 창고명, 위치 코드" defaultValue={query} />
          <button className="inv-btn inv-primary">검색</button>
          <button type="reset" className="inv-btn" onClick={() => change({ status: '', q: '' })}>초기화</button>
        </form>
      </div>
      <InventoryList key={filter + revision} filter={filter} query={query}
        page={Number.isSafeInteger(page) && page > 0 ? page : 0} change={change} />
    </div>
  )
}
