import { useState } from 'react'
import { flushSync } from 'react-dom'
import * as api from '../../api/subscription.js'
import { useAuth } from '../../auth/useAuth.js'
import { hasRole, ADMIN } from '../../auth/roles.js'
import { useRead, useAction, dateTime } from '../inventory/model.js'
import { Dialog, Notice, Paged, Result } from '../inventory/Shared.jsx'
import DashboardHeader, { DqIcon, StatusPill } from './DashboardHeader.jsx'
import './dq.css'
import { confirmDialog } from '../../components/feedback.js'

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
  async function submit(e) {
    e.preventDefault()
    const reason = new FormData(e.target).get('reason').trim()
    if (await confirmDialog(`${money(payment.amount)} 전액을 환불할까요?`, { danger: true })) action.run(() => api.refund(payment.id, reason), done, failed)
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
  const [checkout, setCheckout] = useState(null)
  const [receipt, setReceipt] = useState(null)
  const paymentConfigured = Boolean(import.meta.env.VITE_PORTONE_STORE_ID && import.meta.env.VITE_PORTONE_TEST_CHANNEL_KEY)
  const canSubscribe = Boolean(current.data && (!current.data.subscription || ['CANCELLED', 'PENDING'].includes(current.data.subscription.status)))
  const currentPlan = current.data?.subscription
  function paymentLabel(plan) {
    if (['ACTIVE', 'CANCEL_SCHEDULED'].includes(currentPlan?.status)) {
      return currentPlan.planName === plan.name ? '구독 이용 중' : '사용 불가'
    }
    return '결제하기'
  }
  function refresh(text) { setMessage(text); current.refresh(); payments.refresh() }
  function subscribe(plan) {
    // 포트원 창이 표시되기 전에 확인 대화상자를 닫는다.
    flushSync(() => setCheckout(null))
    action.run(async () => api.subscribe(plan.id, await api.issueBillingKey(plan)), subscription => {
      setReceipt({ plan, subscription })
      if (subscription?.status === 'ACTIVE') {
        api.fetchPayments({ page: 0, size: 1, sort: 'id,desc' }).then(page => {
          const payment = page.content?.[0]
          if (payment?.status === 'PAID') setReceipt(previous =>
            previous?.subscription?.id === subscription.id ? { ...previous, payment } : previous)
        }).catch(() => { /* 결제 내역은 아래 목록에서 다시 조회할 수 있다. */ })
      }
      refresh('')
    })
  }
  async function change(sub, operation) {
    const label = operation === 'cancel' ? '해지 예약' : '해지 철회'
    if (await confirmDialog(`${label}할까요?`)) action.run(() => api[operation](sub.id), () => refresh(`${label}했습니다.`))
  }
  // 갱신 실패 상태의 결제수단 교체
  function changeCard(sub, plan) {
    action.run(async () => api.changeBillingKey(sub.id, await api.issueBillingKey(plan)),
      () => refresh('결제수단을 변경했습니다.'))
  }
  // 결과를 받지 못한 환불의 재확인. 서버가 처음 요청의 사유로 이어서 처리
  async function recheckRefund(payment) {
    if (await confirmDialog(`${money(payment.amount)} 환불 결과를 다시 확인할까요?`)) {
      action.run(() => api.refund(payment.id, '환불 결과 재확인'), result =>
        refresh(result.status === 'REFUNDED' ? '환불을 완료했습니다.' : '아직 처리 중입니다. 잠시 후 다시 확인하세요.'),
        payments.refresh)
    }
  }
  return <div className="inv iv dq-page">
    <DashboardHeader kind="billing" eyebrow="SUBSCRIPTION CENTER" title="WMS 구독·결제"
      description="조직의 구독 상태와 월 결제 내역을 한눈에 확인하세요." />
    <Notice error={action.error} message={message} />
    {receipt && <section className="dq-payment-receipt" role="status">
      <span className="dq-receipt-check" aria-hidden="true">✓</span>
      <div><span className="dq-kicker">SUBSCRIPTION UPDATE</span>
        <h2>{receipt.subscription?.status === 'ACTIVE' ? '결제 및 구독이 완료되었습니다' : '구독 신청 결과를 확인하세요'}</h2>
        <p>{receipt.plan.name} · {receipt.payment ? `결제 금액 ${money(receipt.payment.amount, receipt.plan.currency)}` : `월 요금 ${money(receipt.plan.monthlyPrice, receipt.plan.currency)}`}</p>
        {receipt.payment?.paidAt && <p>결제일 {dateTime(receipt.payment.paidAt)}</p>}
        {receipt.subscription?.currentPeriodStart && <p>이용 시작 {dateTime(receipt.subscription.currentPeriodStart)}</p>}
        <p>결제·환불 내역에서 결제 결과를 확인할 수 있습니다.</p></div>
      <button type="button" onClick={() => setReceipt(null)} aria-label="완료 안내 닫기">닫기</button>
    </section>}
    <div className="dq-billing-grid">
    <section className="dq-section dq-current">
      <div className="dq-section-title"><span className="dq-section-icon"><DqIcon name="card" /></span>
        <div><span className="dq-kicker">CURRENT PLAN</span><h2>현재 구독</h2></div></div>
      <Result read={current}>{({ subscription: sub }) => sub ? <>
        <div className="dq-plan-name"><strong>{sub.planName}</strong><StatusPill value={sub.status}>{states[sub.status] ?? sub.status}</StatusPill></div>
        <dl className="dq-metrics">
          <div><dt>이용 기간</dt><dd>{dateTime(sub.currentPeriodStart)} ~ {dateTime(sub.currentPeriodEnd)}</dd></div>
          <div><dt>다음 결제</dt><dd>{sub.status === 'CANCEL_SCHEDULED' ? '갱신 예정 없음' : dateTime(sub.nextBillingAt)}</dd></div>
          <div><dt>결제수단</dt><dd>{sub.paymentMethodLabel ?? '결제수단 없음'}</dd></div>
        </dl>
        {sub.status === 'CANCEL_SCHEDULED' && <div className="dq-cancel-notice" role="status">
          <strong>{dateTime(sub.currentPeriodEnd)}까지 이용할 수 있습니다.</strong>
          <span>이용 기간이 끝나면 구독이 종료되며 다음 결제는 진행되지 않습니다.</span>
        </div>}
        {sub.status === 'PAST_DUE' && <div className="dq-cancel-notice" role="status">
          <strong>갱신 결제가 지연되고 있습니다.</strong>
          <span>다음 재시도 예정 시각은 {dateTime(sub.nextBillingAt)}입니다.</span>
        </div>}
        <div className="dq-actions">
          {admin && sub.status === 'PAST_DUE' && <button disabled={action.busy || !paymentConfigured || !plans.data?.some(plan => plan.name === sub.planName)}
            onClick={() => changeCard(sub, plans.data.find(plan => plan.name === sub.planName))}>결제수단 변경</button>}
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
        {admin && <>
          <button className="dq-checkout-button" disabled={action.busy || !canSubscribe || !paymentConfigured} onClick={() => { action.clear(); setCheckout(plan) }}>
            <DqIcon name="card" /> {paymentLabel(plan)} {canSubscribe && <span aria-hidden="true">→</span>}
          </button>
          {current.data && !canSubscribe && <small>이미 구독 중이거나 해지 예약된 상태입니다.</small>}
        </>}
      </article>)}</div> : <p>등록된 플랜이 없습니다.</p>}</Result>
      {admin && !paymentConfigured &&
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
    {checkout && <Dialog title="구독 결제 확인" close={() => setCheckout(null)} busy={action.busy}>
      <div className="dq-checkout-summary">
        <span className="dq-plan-tag">포트원 테스트 결제</span>
        <h3>{checkout.name}</h3>
        <p>월 구독 요금 <strong>{money(checkout.monthlyPrice, checkout.currency)}</strong></p>
        <p className="dq-checkout-help">다음 단계에서 포트원 테스트 결제창으로 이동해 결제수단을 등록합니다.</p>
      </div>
      <Notice error={action.error} />
      <button type="button" className="dq-checkout-button" disabled={action.busy} onClick={() => subscribe(checkout)}>
        {action.busy ? '결제 처리 중…' : '결제창 열기'} <span aria-hidden="true">→</span>
      </button>
    </Dialog>}
    {refund && <Refund payment={refund} close={() => setRefund(null)} done={() => { setRefund(null); refresh('환불 결과를 반영했습니다.') }}
      failed={payments.refresh} />}
  </div>
}
