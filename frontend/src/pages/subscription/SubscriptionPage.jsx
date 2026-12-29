import { useState } from 'react'
import * as api from '../../api/subscription.js'
import { useAuth } from '../../auth/useAuth.js'
import { hasRole, ADMIN } from '../../auth/roles.js'
import { useRead, useAction, dateTime } from '../inventory/model.js'
import { Dialog, Notice, Paged, Result } from '../inventory/Shared.jsx'
import DashboardHeader, { DqIcon, StatusPill } from './DashboardHeader.jsx'
import './dq.css'

const states = { PENDING: '결제 대기', ACTIVE: '이용 중', PAST_DUE: '갱신 실패·유예', CANCEL_SCHEDULED: '해지 예정', CANCELLED: '해지 완료', READY: '결제 대기', PAID: '결제 완료', FAILED: '결제 실패', REFUND_PENDING: '환불 확인 중', PARTIAL_REFUNDED: '부분 환불', REFUNDED: '환불 완료' }
const money = (amount, currency = 'KRW') => new Intl.NumberFormat('ko-KR', { style: 'currency', currency, maximumFractionDigits: 0 }).format(amount)
const paymentPage = page => api.fetchPayments({ page, size: 20, sort: 'id,desc' })
async function currentSubscription() {
  try { return { subscription: await api.fetchCurrent() } }
  catch (error) {
    if (error.status === 404) return { subscription: null }
    throw error
  }
}

function Refund({ payment, close, done, failed }) {
  const action = useAction()
  function submit(e) {
    e.preventDefault()
    const reason = new FormData(e.target).get('reason').trim()
    if (confirm(`${money(payment.amount)} 전액을 환불할까요?`)) action.run(() => api.refund(payment.id, reason), done, failed)
  }
  return <Dialog title={`결제 #${payment.id} 환불`} close={close} busy={action.busy}>
    <form className="dq-form" onSubmit={submit}>
      <p>결제 금액 {money(payment.amount)} · 환불 가능 여부는 서버에서 확인합니다.</p>
      <label>환불 사유<textarea name="reason" required maxLength={255} /></label>
      <Notice error={action.error} /><button className="danger">전액 환불 요청</button>
    </form>
  </Dialog>
}

export default function SubscriptionPage() {
  const { user } = useAuth()
  const admin = hasRole(user, ADMIN)
  const current = useRead(currentSubscription)
  const plans = useRead(api.fetchPlans)
  const [page, setPage] = useState(0)
  const payments = useRead(admin ? paymentPage : null, page)
  const action = useAction()
  const [refund, setRefund] = useState(null)
  const [message, setMessage] = useState('')
  function refresh(text) { setMessage(text); current.refresh(); payments.refresh() }
  function subscribe(plan) {
    if (!confirm(`${plan.name} 월 ${money(plan.monthlyPrice, plan.currency)} 테스트 결제를 진행할까요?`)) return
    action.run(async () => api.subscribe(plan.id, await api.issueBillingKey(plan)), () => refresh('구독 신청 결과를 반영했습니다.'))
  }
  function change(sub, operation) {
    const label = operation === 'cancel' ? '해지 예약' : '해지 철회'
    if (confirm(`${label}할까요?`)) action.run(() => api[operation](sub.id), () => refresh(`${label}했습니다.`))
  }
  // 결과를 받지 못한 환불의 재확인. 서버가 처음 요청의 사유로 이어서 처리
  function recheckRefund(payment) {
    if (confirm(`${money(payment.amount)} 환불 결과를 다시 확인할까요?`)) {
      action.run(() => api.refund(payment.id, '환불 결과 재확인'), result =>
        refresh(result.status === 'REFUNDED' ? '환불을 완료했습니다.' : '아직 처리 중입니다. 잠시 후 다시 확인하세요.'),
        payments.refresh)
    }
  }
  return <div className="inv iv dq-page">
    <DashboardHeader kind="billing" eyebrow="SUBSCRIPTION CENTER" title="WMS 구독·결제"
      description="조직의 구독 상태와 월 결제 내역을 한눈에 확인하세요." />
    <Notice error={action.error} message={message} />
    <div className="dq-billing-grid">
    <section className="dq-section dq-current">
      <div className="dq-section-title"><span className="dq-section-icon"><DqIcon name="card" /></span>
        <div><span className="dq-kicker">CURRENT PLAN</span><h2>현재 구독</h2></div></div>
      <Result read={current}>{({ subscription: sub }) => sub ? <>
        <div className="dq-plan-name"><strong>{sub.planName}</strong><StatusPill value={sub.status}>{states[sub.status] ?? sub.status}</StatusPill></div>
        <dl className="dq-metrics">
          <div><dt>이용 기간</dt><dd>{dateTime(sub.currentPeriodStart)} ~ {dateTime(sub.currentPeriodEnd)}</dd></div>
          <div><dt>다음 결제</dt><dd>{dateTime(sub.nextBillingAt)}</dd></div>
          <div><dt>결제수단</dt><dd>{sub.paymentMethodLabel ?? '결제수단 없음'}</dd></div>
        </dl>
        <div className="dq-actions">
          {admin && sub.status === 'ACTIVE' && <button disabled={action.busy} onClick={() => change(sub, 'cancel')}>해지 예약</button>}
          {admin && sub.status === 'CANCEL_SCHEDULED' && <button disabled={action.busy} onClick={() => change(sub, 'resume')}>해지 철회</button>}
        </div>
      </> : <p>현재 구독이 없습니다.</p>}</Result>
    </section>
    <section className="dq-section">
      <div className="dq-section-title"><span className="dq-section-icon"><DqIcon name="calendar" /></span>
        <div><span className="dq-kicker">AVAILABLE PLANS</span><h2>월 구독 플랜</h2></div></div>
      <Result read={plans}>{rows => rows.length ? <div className="dq-plans">{rows.map(plan => <article key={plan.id}>
        <span className="dq-plan-tag">월 구독</span><h3>{plan.name}</h3><p className="dq-price">{money(plan.monthlyPrice, plan.currency)} <small>/ 월</small></p>
        {admin && current.data && (!current.data.subscription || ['CANCELLED', 'PENDING'].includes(current.data.subscription.status)) &&
          <button className="primary" disabled={action.busy} onClick={() => subscribe(plan)}>테스트 결제·신청</button>}
      </article>)}</div> : <p>등록된 플랜이 없습니다.</p>}</Result>
      {admin && (!import.meta.env.VITE_PORTONE_STORE_ID || !import.meta.env.VITE_PORTONE_TEST_CHANNEL_KEY) &&
        <p>결제창 사용을 위해 프론트엔드에 포트원 테스트 채널 설정이 필요합니다.</p>}
    </section>
    </div>
    {admin && <section className="dq-section"><div className="dq-section-title"><span className="dq-section-icon"><DqIcon name="receipt" /></span>
      <div><span className="dq-kicker">PAYMENT HISTORY</span><h2>결제·환불 내역</h2></div></div>
      <Paged read={payments} setPage={setPage} headers={['결제 번호', '금액', '결제일', '상태', '처리']}
        render={p => [p.paymentId, money(p.amount), dateTime(p.paidAt), <StatusPill value={p.status}>{states[p.status] ?? p.status}</StatusPill>,
          p.status === 'PAID' ? <button onClick={() => setRefund(p)}>환불 요청</button>
            : p.status === 'REFUND_PENDING' ? <button disabled={action.busy} onClick={() => recheckRefund(p)}>환불 다시 확인</button> : '—']} />
    </section>}
    {refund && <Refund payment={refund} close={() => setRefund(null)} done={() => { setRefund(null); refresh('환불 결과를 반영했습니다.') }}
      failed={payments.refresh} />}
  </div>
}
