// 사용자가 확인한 처리 전 잔량을 그대로 보내 중복 처리와 동시 변경을 서버가 판별하게 한다.
export function returnRequest({ qualityHoldId, remainingQuantity }, quantity, reason) {
  const returnQuantity = Number(quantity)
  if (!Number.isInteger(returnQuantity) || returnQuantity < 1 || returnQuantity > remainingQuantity) {
    throw new Error('반송 수량은 1개 이상 격리 잔량 이하의 정수로 입력하세요.')
  }
  if (!reason.trim() || reason.length > 1000) throw new Error('반송 사유를 1~1,000자로 입력하세요.')
  return { qualityHoldId, remainingQuantity, returnQuantity, reason: reason.trim() }
}
