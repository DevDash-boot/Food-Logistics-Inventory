// 만료 재고 폐기 요청의 상태와 할 수 있는 일. 기준은 서버의 InventoryDisposalRequest와 SecurityConfig다
// 상태마다 [이름, 배지 색]
export const DISPOSAL_STATUS = {
  PENDING_APPROVAL: ['승인 대기', 'warn'],
  APPROVED: ['승인됨', 'info'],
  IN_PROGRESS: ['폐기 중', 'info'],
  COMPLETED: ['폐기 완료', 'ok'],
  REJECTED: ['반려', 'error'],
}

// 승인한 뒤 나누어 폐기할 수 있어 남은 수량을 따로 센다
export const remainingOf = (row) => row.requestedQuantity - row.disposedQuantity

export function actionsFor({ status }, { admin, write }) {
  if (status === 'PENDING_APPROVAL') {
    return admin ? ['approve', 'reject'] : []
  }
  return write && ['APPROVED', 'IN_PROGRESS'].includes(status) ? ['process'] : []
}
