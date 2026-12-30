// 창고와 보관 위치 조회. 메인 화면이 쓴다.
import { del, get, patch, post } from './client.js'

export const warehouses = query => get('/api/warehouses', typeof query === 'object' ? query : { page: query })
export const saveWarehouse = (id, body) => id ? patch('/api/warehouses/' + id, body) : post('/api/warehouses', body)
export const deleteWarehouse = id => del('/api/warehouses/' + id)
export const locations = query => get('/api/storage-locations', query)
export function saveLocation(warehouseId, id, body) {
  return id ? patch('/api/storage-locations/' + id + '?warehouseId=' + warehouseId, body)
    : post('/api/warehouses/' + warehouseId + '/locations', body)
}
export const deleteLocation = (warehouseId, id) => del('/api/storage-locations/' + id + '?warehouseId=' + warehouseId)

// 서버의 목록 크기 상한
const MAX_SIZE = 100

export const fetchWarehouses = () => get('/api/warehouses', { page: 0 })

// 창고의 전체 보관 위치 조회
export async function fetchLocations(warehouseId) {
  const load = (page) => get(`/api/warehouses/${warehouseId}/locations`, { page, size: MAX_SIZE, sort: 'code' })
  const first = await load(0)
  const rest = await Promise.all(Array.from({ length: first.totalPages - 1 }, (_, index) => load(index + 1)))
  return { content: [first, ...rest].flatMap((result) => result.content) }
}
