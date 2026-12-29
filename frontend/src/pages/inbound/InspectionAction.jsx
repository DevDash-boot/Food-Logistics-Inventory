import { useRef, useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { errorMessage } from '../../api/client.js'
import { startInspection } from '../../api/inbound.js'
import { ErrorText } from '../../components/PageState.jsx'
import { confirmDialog } from '../../components/feedback.js'

export default function InspectionAction({ order, reload, disabled = false }) {
  const navigate = useNavigate()
  const submitting = useRef(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const path = '/inbound/inspection/' + order.inboundOrderId

  if (order.status === 'INSPECTING') {
    return <Link className="inbound-primary" to={path}>검수 입력</Link>
  }
  if (order.status !== 'REQUESTED') return null

  async function start() {
    if (submitting.current || disabled) return
    if (!await confirmDialog(
      '입고 #' + order.inboundOrderId + ' · ' + order.supplierName +
      '\n상품이 실제로 도착했습니까? 검수를 시작하면 요청을 수정하거나 취소할 수 없습니다. 잘못 시작했다면 상세 화면에서 검수 시작을 취소하세요.',
    )) return
    submitting.current = true
    setBusy(true)
    setError('')
    try {
      await startInspection(order.inboundOrderId)
      navigate(path)
    } catch (e) {
      submitting.current = false
      setBusy(false)
      setError(errorMessage(e))
    }
  }

  return (
    <div>
      <button type="button" className="inbound-primary" disabled={busy || disabled} onClick={start}>
        {busy ? '시작 중…' : '검수 시작'}
      </button>
      <ErrorText onRetry={reload}>{error}</ErrorText>
    </div>
  )
}
