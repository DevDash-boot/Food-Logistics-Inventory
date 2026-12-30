import { useEffect, useRef } from 'react'
import { phases, states } from './model.js'
import './inventory.css'
import { toast } from '../../components/feedback.js'

export function Heading({ title, hint, children }) {
  return <div className="inv-head"><div><h1>{title}</h1><p>{hint}</p></div>
    <div className="iv-actions">{children}</div></div>
}

export function Dialog({ title, close, busy, children }) {
  const ref = useRef(null)
  useEffect(() => {
    const dialog = ref.current
    dialog.showModal()
    return () => dialog.close()
  }, [])
  return <dialog className="inv-dialog iv" ref={ref} aria-label={title}
    onCancel={e => { e.preventDefault(); if (!busy) close() }}>
    <div className="inv-head"><h2>{title}</h2><button type="button" disabled={busy} onClick={close}>닫기</button></div>
    <fieldset disabled={busy}>{children}</fieldset>
  </dialog>
}

export function Select({ label, options, empty, ...props }) {
  return <label>{label}<select {...props}>
    {empty && <option value="">{empty}</option>}
    {/* 번호가 키인 객체는 순서가 바뀌므로 정렬한 목록은 배열로 받는다 */}
    {(Array.isArray(options) ? options : Object.entries(options)).map(([key, text]) => <option key={key} value={key}>{text}</option>)}
  </select></label>
}

export function Field({ label, ...props }) {
  return <label>{label}<input required {...props} /></label>
}

export function Badge({ status }) {
  const tone = { ACTIVE: 'ok', ADJUSTED: 'ok', IN_PROGRESS: 'info', COMPLETED: 'ok', REQUESTED: 'warn', CANCELLED: 'error', CLOSED: 'ok' }
  return <span className="badge" data-tone={tone[status] || 'idle'}>
    {states[status] ?? phases[status] ?? (status === 'ADJUSTED' ? '조정 완료' : status === 'CLOSED' ? '실사 마감' : status)}</span>
}

export function Result({ read, children }) {
  if (read.error) return <p role="alert">{read.error} <button onClick={read.refresh} type="button">다시 조회</button></p>
  if (!read.data) return <p role="status">조회 중…</p>
  return children(read.data)
}

export function Table({ headers, rows, render }) {
  if (!rows.length) return <p className="inv-empty" role="status">조회 결과가 없습니다.</p>
  return <div className="inv-table-wrap"><table className="inv-table">
    <thead><tr>{headers.map(h => <th key={h}>{h}</th>)}</tr></thead>
    <tbody>{rows.map(row => <tr key={row.id ?? row.stocktakeLineId ?? row.inventoryBalanceId}>
      {render(row).map((cell, i) => <td key={headers[i]} data-label={headers[i]}>{cell}</td>)}
    </tr>)}</tbody>
  </table></div>
}

export function Paged({ read, setPage, ...props }) {
  return <Result read={read}>{data => <>
    <div className="inv-summary"><strong>조회 결과 {data.totalElements.toLocaleString()}건</strong>
      <button type="button" onClick={read.refresh}>새로고침</button></div>
    <Table {...props} rows={data.content} />
    {(data.totalPages > 1 || data.page > 0) && <div className="inv-pager">
      <button type="button" disabled={!data.page} onClick={() => setPage(data.page - 1)}>이전</button>
      {data.page + 1} / {data.totalPages}
      <button type="button" disabled={data.page + 1 >= data.totalPages} onClick={() => setPage(data.page + 1)}>다음</button>
    </div>}
  </>}</Result>
}

// 성공 문구는 토스트, 오류는 화면에 표시
export function Notice({ error, message }) {
  useEffect(() => {
    toast(message)
  }, [message])
  return error ? <p role="alert">{error}</p> : null
}
