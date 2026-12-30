import { get, patch, post } from './client.js'

export const fetchInboundOrders = (query) => get('/api/inbound-orders', query)
export const fetchOrder = (id) => get(`/api/inbound-orders/${id}`)
export const createOrder = (body) => post('/api/inbound-orders', body)
export const updateOrder = (id, body) => patch(`/api/inbound-orders/${id}`, body)
export const cancelOrder = (id) => post(`/api/inbound-orders/${id}/cancel`)
export const startInspection = (id) => post(`/api/inbound-orders/${id}/inspection/start`)
export const cancelInspection = (id) => post(`/api/inbound-orders/${id}/inspection/cancel`)
export const inspectOrder = (id, body) => post(`/api/inbound-orders/${id}/inspection`, body)
export const confirmOrder = (id) => post(`/api/inbound-orders/${id}/confirm`)
export const fetchProduct = (id) => get(`/api/products/${id}`)
export const fetchHolds = (query) => get('/api/inbound-orders/quality-holds', query)
export const fetchSupplierReturns = (query) => get('/api/inbound-orders/return-to-supplier', query)
export const returnToSupplier = (orderId, body) => post(`/api/inbound-orders/${orderId}/return-to-supplier`, body)

async function activeOptions(path) {
  const options = []
  let page = 0
  while (true) {
    const data = await get(path, { page })
    options.push(...data.content.filter((item) => item.status === 'ACTIVE'))
    page += 1
    if (page >= data.totalPages) return options
  }
}

export async function fetchOptions() {
  const [suppliers, products] = await Promise.all([
    activeOptions('/api/suppliers'),
    activeOptions('/api/products'),
  ])
  const collator = new Intl.Collator('ko', { numeric: true })
  products.sort((a, b) => collator.compare(a.name, b.name) || collator.compare(a.sku, b.sku))
  return [suppliers, products]
}
