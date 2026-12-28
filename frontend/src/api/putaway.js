import { get, post } from './client.js'

const tasks = '/api/putaway-tasks'

export const fetchTasks = (query) => get(tasks, query)
export const fetchTask = (id) => get(tasks + '/' + id)
export const startTask = (id) => post(tasks + '/' + id + '/start')
export const holdTask = (id, holdReason) => post(tasks + '/' + id + '/hold', { holdReason })
export const completeTask = (id, body) => post(tasks + '/' + id + '/complete', body)

async function allPages(path, query) {
  const items = []
  let page = 0
  while (true) {
    const result = await get(path, { ...query, page })
    items.push(...result.content)
    page += 1
    if (page >= result.totalPages) return items
  }
}

export async function fetchDestinations(storageType) {
  // 위치 검색의 ACTIVE 조건은 창고 자체의 활성 여부를 보장하지 않는다.
  const [warehouses, locations] = await Promise.all([
    allPages('/api/warehouses'),
    allPages('/api/storage-locations', { storageType, status: 'ACTIVE', size: 100 }),
  ])
  const active = new Set(warehouses.filter((w) => w.status === 'ACTIVE').map((w) => w.id))
  return locations.filter((location) => active.has(location.warehouseId) &&
    location.status === 'ACTIVE' && location.storageType === storageType && location.remainingCapacity > 0)
}
