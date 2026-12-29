import { Empty, ErrorText, Loading } from '../../components/PageState.jsx'
import { useRef, useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { createOrder, fetchOptions, updateOrder } from '../../api/inbound.js'
import { errorMessage } from '../../api/client.js'
import { localNow, orderChanges, storage } from './receiving.js'
import { useResource } from './useResource.js'

const newLine = () => ({ productId: '', expectedQuantity: '' })

export default function OrderForm({ order, onClose, onSaved }) {
  const navigate = useNavigate()
  const { data, error, reload } = useResource(fetchOptions)
  const [lines, setLines] = useState(order?.lineDetailRes ?? [newLine()])
  const [busy, setBusy] = useState(false)
  const submitting = useRef(false)
  const confirmation = useRef(null)
  const [failure, setFailure] = useState('')
  const today = localNow().slice(0, 10)
  const [suppliers, products] = data ?? [[], []]

  function change(index, field, value) {
    setLines(lines.map((line, i) => i === index ? { ...line, [field]: value } : line))
  }

  async function submit(event) {
    event.preventDefault()
    if (submitting.current) return
    if (!order && !confirmation.current.open) {
      confirmation.current.showModal()
      return
    }
    confirmation.current?.close()
    const form = new FormData(event.currentTarget)
    const supplierId = Number(form.get('supplierId'))
    const expectedDate = form.get('expectedDate')
    const items = lines.map(({ inboundLineId, productId, expectedQuantity }) => ({
      inboundLineId, productId: Number(productId), expectedQuantity: Number(expectedQuantity),
    }))
    // 버튼의 disabled가 렌더링되기 전에 발생하는 연속 제출도 막는다.
    submitting.current = true
    setBusy(true)
    setFailure('')
    try {
      if (order) {
        const body = orderChanges(order, supplierId, expectedDate, items)
        if (!Object.keys(body).length) throw new Error('변경한 내용이 없습니다.')
        await updateOrder(order.inboundOrderId, body)
        onSaved('입고 요청을 수정했습니다.')
      } else {
        const result = await createOrder({ supplierId, expectedDate, inboundLines: items })
        navigate('/inbound/' + result.inboundOrderId, { replace: true })
      }
    } catch (e) {
      submitting.current = false
      setFailure(errorMessage(e))
      setBusy(false)
    }
  }

  return (
    <div className="inbound">
      {!order && <Link to="/inbound">← 입고 목록</Link>}
      <div className="inbound-toolbar">
        <h1>{order ? '입고 요청 수정' : '입고 요청 등록'}</h1>
        {order && <button disabled={busy} onClick={onClose}>돌아가기</button>}
      </div>
      {error ? <ErrorText onRetry={reload}>{error}</ErrorText>
        : !data ? <Loading />
        : !order && (!suppliers.length || !products.length) ?
          <Empty>등록하려면 활성 거래처와 활성 상품이 필요합니다.</Empty>
        : <form className="receiving-form" onSubmit={submit}>
          <fieldset disabled={busy}>
            <div className="receiving-grid">
              <label>거래처
                <select required name="supplierId" defaultValue={order?.supplierId ?? ''}>
                  <option value="">거래처 선택</option>
                  {order && !suppliers.some((s) => s.id === order.supplierId) &&
                    <option value={order.supplierId}>{order.supplierName} (기존)</option>}
                  {suppliers.map((s) => <option key={s.id} value={s.id}>{s.name} · {s.code}</option>)}
                </select>
              </label>
              <label>입고 예정일
                <input type="date" name="expectedDate" required defaultValue={order?.expectedDate ?? today}
                  min={order?.expectedDate < today ? undefined : today} />
              </label>
            </div>
            <div className="inbound-toolbar">
              <h2>입고 품목 · {lines.length}건</h2>
              <button type="button" disabled={!products.length} onClick={() => setLines([...lines, newLine()])}>+ 품목 추가</button>
            </div>
            {order && <p>상품을 교체하려면 기존 품목을 삭제하고 새 품목을 추가하세요.</p>}
            {lines.map((line, i) => (
              <div className="receiving-line" key={line.inboundLineId ?? 'new-' + i}>
                <label>상품 {i + 1}
                  {line.inboundLineId ? <strong>{line.productName}</strong> :
                    <select required value={line.productId} onChange={(e) => change(i, 'productId', e.target.value)}>
                      <option value="">상품 선택</option>
                      {products.map((p) => <option key={p.id} value={p.id}>{p.name} · {p.sku} · {storage[p.storageType]}</option>)}
                    </select>}
                </label>
                <label>예정 수량
                  <input type="number" required min="1" max="2147483647" value={line.expectedQuantity}
                    onChange={(e) => change(i, 'expectedQuantity', e.target.value)} />
                </label>
                <button type="button" disabled={lines.length === 1}
                  onClick={() => setLines(lines.filter((_, index) => index !== i))}>삭제</button>
              </div>
            ))}
          </fieldset>
          <ErrorText>{failure}</ErrorText>
          <div className="inbound-toolbar">
            <strong>총 예정 수량 {lines.reduce((sum, line) => sum + Number(line.expectedQuantity), 0)}개</strong>
            <button type="submit" disabled={busy}>{busy ? '저장 중…' : order ? '변경 저장' : '입고 요청 등록'}</button>
          </div>
          {!order && <dialog ref={confirmation} className="receiving-confirm"
            aria-labelledby="receiving-confirm-title" aria-describedby="receiving-confirm-message">
            <h2 id="receiving-confirm-title">입고 요청을 등록할까요?</h2>
            <p id="receiving-confirm-message">등록한 요청서는 삭제할 수 없습니다. 검수 전에는 내용을 수정하거나 요청을 취소할 수 있습니다.</p>
            <div className="inbound-toolbar">
              <button type="button" onClick={() => confirmation.current.close()}>돌아가기</button>
              <button type="submit">입고 요청 등록</button>
            </div>
          </dialog>}
        </form>}
    </div>
  )
}
