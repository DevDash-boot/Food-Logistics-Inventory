export const statuses = {
  REQUESTED: { label: '입고 요청', tone: 'info' },
  INSPECTING: { label: '검수 중', tone: 'warn' },
  PASSED: { label: '합격', tone: 'ok' },
  PARTIAL_PASSED: { label: '부분 합격', tone: 'warn' },
  FAILED: { label: '불합격', tone: 'error' },
  PUTAWAY_PENDING: { label: '적치 대기', tone: 'info' },
  COMPLETED: { label: '입고 완료', tone: 'ok' },
  CANCELLED: { label: '취소', tone: 'idle' },
}

export const storage = { AMBIENT: '상온', CHILLED: '냉장 0~10℃', FROZEN: '냉동 -18℃ 이하' }

export function localNow(date = new Date()) {
  return new Date(date.getTime() - date.getTimezoneOffset() * 60000).toISOString().slice(0, 16)
}

export function orderChanges(order, supplierId, expectedDate, lines) {
  const body = {}
  if (supplierId !== order.supplierId) body.supplierId = supplierId
  if (expectedDate !== order.expectedDate) body.expectedDate = expectedDate
  const original = new Map(order.lineDetailRes.map((line) => [line.inboundLineId, line]))
  const updateLines = []
  const addLines = []
  for (const { inboundLineId, productId, expectedQuantity } of lines) {
    if (!inboundLineId) addLines.push({ productId, expectedQuantity })
    else {
      if (original.get(inboundLineId).expectedQuantity !== expectedQuantity) {
        updateLines.push({ inboundLineId, expectedQuantity })
      }
      original.delete(inboundLineId)
    }
  }
  if (addLines.length) body.addLines = addLines
  if (updateLines.length) body.updateLines = updateLines
  if (original.size) body.deleteLineIds = [...original.keys()]
  return body
}

export function rejection(lot, type, now) {
  const temp = lot.temperature
  const expired = lot.expirationDate && lot.expirationDate.slice(0, 10) < now.slice(0, 10)
  const outside = temp !== '' && (
    (type === 'CHILLED' && (temp < 0 || temp > 10)) || (type === 'FROZEN' && temp > -18)
  )
  return [expired && '소비기한 만료', outside && '온도불량'].filter(Boolean).join(', ')
}

// 필수 입력과 숫자 범위는 폼에서 검사하고, 품목별 LOT 조합과 판정은 전송 직전에 확인한다.
export function inspectionBody(lines, types, now = localNow()) {
  if (lines.every((line) => line.missing)) {
    throw new Error('도착한 품목이 없습니다. 상세 화면에서 검수 시작을 취소하세요.')
  }
  const inspectionLines = lines.map(({ inboundLineId, productId, productName, lots, missing, missingReason }) => {
    if (missing) {
      const reason = missingReason?.trim()
      if (!reason) throw new Error(productName + ' · 미도착 사유를 입력하세요.')
      if (reason.length > 1000) throw new Error(productName + ' · 미도착 사유는 1,000자 이내로 입력하세요.')
      return { inboundLineId, lots: [], missingReason: reason }
    }
    const dates = new Set()
    const records = lots.map((lot, index) => {
      const { manufactureDate, expirationDate, temperature } = lot
      const prefix = productName + ' LOT ' + (index + 1) + ' · '
      const key = manufactureDate.slice(0, 10) + '/' + expirationDate.slice(0, 10)
      if (dates.has(key)) throw new Error(prefix + '제조일과 소비기한이 같은 LOT는 합쳐 주세요.')
      dates.add(key)
      if (manufactureDate > now || expirationDate < manufactureDate) {
        throw new Error(prefix + '제조일시와 소비기한을 확인하세요.')
      }
      const receivedQuantity = Number(lot.receivedQuantity)
      const failQuantity = Number(lot.failQuantity)
      const passQuantity = receivedQuantity - failQuantity
      if (passQuantity < 0) throw new Error(prefix + '불합격 수량이 실입고 수량보다 많습니다.')
      const cause = rejection(lot, types[productId], now)
      if (cause && passQuantity) throw new Error(prefix + cause + ' 상품은 전량 불합격으로 입력하세요.')
      const reason = failQuantity ? lot.reason.trim() || null : null
      if (failQuantity && !reason && !cause) throw new Error(prefix + '불합격 사유를 입력하세요.')
      return {
        receivedQuantity, passQuantity, failQuantity, reason,
        temperature: temperature === '' ? null : Number(temperature),
        manufactureDate: manufactureDate + ':00', expirationDate: expirationDate + ':00',
      }
    })
    return { inboundLineId, lots: records }
  })
  return { inspectionLines }
}
