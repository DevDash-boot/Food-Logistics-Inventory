import { ErrorText, Loading } from '../../components/PageState.jsx'
import { Link } from 'react-router'
import { useState } from 'react'
import { errorMessage } from '../../api/client.js'
import { fetchProduct, inspectOrder } from '../../api/inbound.js'
import { inspectionBody, localNow, rejection, storage } from './receiving.js'
import { useResource } from './useResource.js'
import { confirmDialog } from '../../components/feedback.js'

const emptyLot = () => ({
  receivedQuantity: '', failQuantity: '0', temperature: '', manufactureDate: '', expirationDate: '', reason: '',
})

async function loadTypes(order) {
  const ids = new Set(order.lineDetailRes.map((line) => line.productId))
  const products = await Promise.all([...ids].map(fetchProduct))
  return Object.fromEntries(products.map((p) => [p.id, p.storageType]))
}

export default function InspectionForm({ order, onClose, onSaved }) {
  const { data: types, error, reload } = useResource(loadTypes, order)
  const [lines, setLines] = useState(() => order.lineDetailRes.map((line) => ({
    ...line, lots: [emptyLot()], missing: false, missingReason: '',
  })))
  const [failure, setFailure] = useState('')
  const [busy, setBusy] = useState(false)

  const missingCount = lines.filter((line) => line.missing).length
  const allMissing = missingCount === lines.length

  function changeLine(index, changes) {
    setLines((current) => current.map((line, i) => i === index ? { ...line, ...changes } : line))
    setFailure('')
  }

  function changeLots(index, lots) {
    changeLine(index, { lots })
  }

  async function submit(event) {
    event.preventDefault()
    if (busy) return
    try {
      const body = inspectionBody(lines, types)
      const summary = missingCount ? `미도착 ${missingCount}개 품목은 실입고 0개로 기록됩니다.\n` : ''
      if (!await confirmDialog(summary + '검수를 저장하면 수량을 수정할 수 없습니다. 불합격분은 자동 격리됩니다. 저장할까요?')) return
      setBusy(true)
      await inspectOrder(order.inboundOrderId, body)
      onSaved('검수를 저장했습니다. 품목별 판정을 확인하세요.')
    } catch (e) {
      setFailure(errorMessage(e))
      setBusy(false)
    }
  }

  return (
    <div className="inbound">
      <div className="inbound-toolbar">
        <h1>입고 검수 #{order.inboundOrderId} <span className="badge" data-tone="warn">검수 중</span></h1>
        <button disabled={busy} onClick={onClose}>상세로 돌아가기</button>
      </div>
      <p>{order.supplierName} · 제조일이나 소비기한이 다르면 LOT를 추가하세요.</p>
      <p>한 개도 오지 않은 품목만 미도착으로 선택하세요. 일부만 왔다면 실입고 수량을 입력하세요.</p>
      <p>검수 결과를 저장하기 전에 나가면 입력한 값은 사라집니다.{' '}
        <Link to="/inbound/inspection?status=INSPECTING">검수 중 목록</Link>
      </p>
      {error ? <ErrorText onRetry={reload}>{error}</ErrorText>
        : !types ? <Loading />
        : <form className="receiving-form" onSubmit={submit}>
          {lines.map(({ inboundLineId, productName, productId, expectedQuantity, lots, missing, missingReason }, i) => {
            const received = missing ? 0 : lots.reduce((sum, lot) => sum + Number(lot.receivedQuantity), 0)
            const diff = received - expectedQuantity
            return (
              <fieldset key={inboundLineId} disabled={busy} aria-label={productName}>
                <div className="inbound-toolbar">
                  <h2>{productName} · {storage[types[productId]]}</h2>
                  <div className="receiving-actions">
                    <label className="receiving-missing">
                      <input type="checkbox" checked={missing}
                        onChange={(event) => changeLine(i, { missing: event.target.checked })} />
                      미도착
                    </label>
                    {!missing && <button type="button" onClick={() => changeLots(i, [...lots, emptyLot()])}>+ LOT 추가</button>}
                  </div>
                </div>
                <p>예정 {expectedQuantity}개 · 실입고 {received}개
                  {!missing && diff !== 0 && <strong className="receiving-diff"> · {Math.abs(diff)}개 {diff > 0 ? '초과' : '부족'}</strong>}
                </p>
                {missing ? <label className="receiving-lot">미도착 사유 (필수)
                  <input required maxLength={1000} value={missingReason} placeholder="예시) 거래처 배송 누락"
                    onChange={(event) => changeLine(i, { missingReason: event.target.value })} />
                </label> : lots.map((lot, j) => (
                  <LotFields key={j} lot={lot} number={j + 1} type={types[productId]}
                    remove={lots.length > 1 ? () => changeLots(i, lots.filter((_, k) => k !== j)) : null}
                    change={(field, value) => changeLots(i, lots.map((item, k) => k === j ? { ...item, [field]: value } : item))} />
                ))}
              </fieldset>
            )
          })}
          <ErrorText>{allMissing ? '도착한 품목이 없습니다. 상세 화면에서 검수 시작을 취소하세요.' : failure}</ErrorText>
          <div className="inbound-toolbar">
            <span role="status">전체 {lines.length}품목 중 미도착 {missingCount}건 · 불합격 수량은 자동 격리됩니다.</span>
            <button type="submit" disabled={busy || allMissing}>{busy ? '저장 중…' : '검수 저장'}</button>
          </div>
        </form>}
    </div>
  )
}

function LotFields({ lot, number, type, change, remove }) {
  const now = localNow()
  const cause = rejection(lot, type, now)
  const pass = lot.receivedQuantity - lot.failQuantity
  const field = (key) => ({ value: lot[key], onChange: (event) => change(key, event.target.value) })
  return (
    <section className="receiving-lot" aria-label={'LOT ' + number}>
      <div className="inbound-toolbar">
        <strong>LOT {number}</strong>
        {remove && <button type="button" onClick={remove}>LOT 삭제</button>}
      </div>
      <div className="receiving-grid">
        <label>제조일시<input type="datetime-local" required max={now} {...field('manufactureDate')} /></label>
        <label>소비기한<input type="datetime-local" required min={lot.manufactureDate} {...field('expirationDate')} /></label>
        <label>측정 온도 (℃){type === 'AMBIENT' && ' · 선택'}
          <input type="number" step="0.01" min="-99.99" max="99.99" required={type !== 'AMBIENT'} {...field('temperature')} />
        </label>
        <label>실입고 수량<input type="number" min="1" max="2147483647" required {...field('receivedQuantity')} /></label>
        <label>불합격 수량<input type="number" min="0" max={lot.receivedQuantity} required {...field('failQuantity')} /></label>
        <label>합격 수량<output>{lot.receivedQuantity && pass >= 0 ? pass + '개' : '—'}</output></label>
      </div>
      {cause && <p className="form-error" role="status">{cause} · 전량 불합격으로 입력하세요.</p>}
      {Number(lot.failQuantity) > 0 && <label>불합격 사유{cause && ' · 미입력 시 자동 기록'}
        <input maxLength={1000} required={!cause} placeholder={cause || '예시) 포장 파손'} {...field('reason')} />
      </label>}
    </section>
  )
}
