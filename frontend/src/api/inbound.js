import { get } from './client.js'

export const fetchInboundOrders = (query) => get('/api/inbound-orders', query)
