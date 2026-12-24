// 창고와 보관 위치 조회. 메인 화면이 쓴다.
import { get } from './client.js'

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
