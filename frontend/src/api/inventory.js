import { del, get, patch, post } from './client.js'

export const products = query => get('/api/products', query)
export const product = id => get('/api/products/' + id)
export const saveProduct = (id, body) => id ? patch('/api/products/' + id, body) : post('/api/products', body)
export const deleteProduct = id => del('/api/products/' + id)
export const categories = categoryGroup => get('/api/product-categories', { categoryGroup })
export const saveCategory = (id, body) => id ? patch('/api/product-categories/' + id, body) : post('/api/product-categories', body)
export const deleteCategory = id => del('/api/product-categories/' + id)
export const suppliers = query => get('/api/suppliers', query)
export const saveSupplier = (id, body) => id ? patch('/api/suppliers/' + id, body) : post('/api/suppliers', body)
export const deleteSupplier = id => del('/api/suppliers/' + id)

export const locationStock = (id, query) => get('/api/inventory/locations/' + id, query)
export const transactions = page => get('/api/inventory/transactions', { page })
// 이동이 바뀌면 같은 브라우저의 다른 창에 알려 바로 다시 읽게 한다
export const MOVEMENT_CHANNEL = 'inventory-movement-changed'

function tell(name) {
  if (globalThis.BroadcastChannel) {
    const channel = new BroadcastChannel(name)
    channel.postMessage('refresh')
    channel.close()
  }
}

async function announce(request) {
  const data = await request
  tell(MOVEMENT_CHANNEL)
  if (data?.status === 'COMPLETED') {
    tell('inventory-movement-completed')
  }
  return data
}

export const movements = query => get('/api/inventory/movements', query)
export const createMovement = body => announce(post('/api/inventory/movements', body))
export const startMovement = id => announce(post('/api/inventory/movements/' + id + '/start'))
export const cancelMovement = id => announce(post('/api/inventory/movements/' + id + '/cancel'))
export const completeMovement = id => announce(post('/api/inventory/movements/' + id + '/complete'))

export const stocktakes = page => get('/api/stocktakes', { page })
export const stocktake = id => get('/api/stocktakes/' + id)
export const createStocktake = body => post('/api/stocktakes', body)
export const completeStocktake = (id, lines) => post('/api/stocktakes/' + id + '/complete', { lines })
export const cancelStocktake = id => post('/api/stocktakes/' + id + '/cancel')
export const closeStocktake = id => post('/api/stocktakes/' + id + '/close')
export const adjust = body => post('/api/inventory/adjustments', body)

export const disposals = query => get('/api/inventory/disposal-requests', { sort: 'requestedAt,desc', ...query })
export const disposal = id => get('/api/inventory/disposal-requests/' + id)
export const approveDisposal = id => post('/api/inventory/disposal-requests/' + id + '/approve')
export const rejectDisposal = (id, reason) => post('/api/inventory/disposal-requests/' + id + '/reject', { reason })
export const processDisposal = (id, quantity) => post('/api/inventory/disposal-requests/' + id + '/process', { quantity })

export const fetchLot = (lotNumber) => get('/api/inventory/lots/' + encodeURIComponent(lotNumber))

// 목록 API에 검색이 없어 100건씩 최대 네 쪽을 함께 조회한다.
export async function fetchInventory(filter, signal) {
  const load = (page) => filter === 'EXPIRING'
    ? get('/api/inventory/expiring', { page, size: 100 })
    : get('/api/inventory', { page, size: 100, status: filter || undefined })

  const first = await load(0)
  const rows = [...first.content]
  for (let start = 1; start < first.totalPages; start += 4) {
    signal.throwIfAborted()
    const batch = Array.from({ length: Math.min(4, first.totalPages - start) }, (_, i) => load(start + i))
    for (const page of await Promise.all(batch)) rows.push(...page.content)
  }
  if (rows.length !== first.totalElements || new Set(rows.map(row => row.id)).size !== rows.length) {
    throw new Error('조회 중 재고 목록이 변경되었습니다. 다시 조회해 주세요.')
  }
  // 화면의 한 쪽 건수
  return { rows, size: 20 }
}
