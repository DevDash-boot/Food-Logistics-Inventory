import { get, patch, post } from './client.js'

export const fetchPlans = () => get('/api/subscription-plans')
export const fetchCurrent = () => get('/api/subscriptions/current')
export const subscribe = (planId, billingKey) => post('/api/subscriptions', { planId, billingKey })
export const cancel = (id) => post(`/api/subscriptions/${id}/cancel`)
export const resume = (id) => post(`/api/subscriptions/${id}/resume`)
export const changeBillingKey = (id, billingKey) => patch(`/api/subscriptions/${id}/billing-key`, { billingKey })
export const fetchPayments = (query) => get('/api/payments', query)
export const refund = (id, reason) => post(`/api/payments/${id}/refund`, { reason })

// 포트원 공식 브라우저 SDK는 결제창을 열 때만 불러온다.
let sdkPromise
function loadSdk() {
  if (window.PortOne) return Promise.resolve(window.PortOne)
  sdkPromise ??= new Promise((resolve, reject) => {
    const script = document.createElement('script')
    script.src = 'https://cdn.portone.io/v2/browser-sdk.js'
    script.onload = () => window.PortOne ? resolve(window.PortOne) : reject(new Error('포트원 SDK를 불러오지 못했습니다.'))
    script.onerror = () => reject(new Error('포트원 SDK를 불러오지 못했습니다.'))
    document.head.appendChild(script)
  }).catch(error => { sdkPromise = undefined; throw error })
  return sdkPromise
}

export async function issueBillingKey(plan) {
  const storeId = import.meta.env.VITE_PORTONE_STORE_ID
  const channelKey = import.meta.env.VITE_PORTONE_TEST_CHANNEL_KEY
  if (!storeId || !channelKey) throw new Error('포트원 테스트 채널 설정이 필요합니다.')
  const sdk = await loadSdk()
  const result = await sdk.requestIssueBillingKey({
    storeId, channelKey, billingKeyMethod: 'EASY_PAY', issueId: `issue-${crypto.randomUUID()}`,
    issueName: plan.name, displayAmount: Number(plan.monthlyPrice), currency: 'KRW',
  })
  if (!result || result.code || !result.billingKey) {
    throw new Error(result?.message ?? '빌링키 발급이 완료되지 않았습니다.')
  }
  return result.billingKey
}
