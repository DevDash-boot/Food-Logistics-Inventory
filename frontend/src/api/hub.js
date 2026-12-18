// 메인 화면이 읽기만 하는 입고 목록. 입고 화면용 함수가 생기면 그쪽으로 옮긴다.
import { get } from './client.js'

export const fetchInboundOrders = () => get('/api/inbound-orders', { size: 20, sort: 'createdAt,desc' })
