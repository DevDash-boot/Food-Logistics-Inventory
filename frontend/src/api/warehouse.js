// 창고와 보관 위치 조회. 메인 화면이 쓴다.
import { get } from './client.js'

export const fetchWarehouses = () => get('/api/warehouses', { page: 0 })

export const fetchLocations = (warehouseId) =>
  get(`/api/warehouses/${warehouseId}/locations`, { size: 200, sort: 'code' })
