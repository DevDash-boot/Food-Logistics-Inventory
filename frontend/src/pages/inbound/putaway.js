export const taskStates = {
  PENDING: { label: '적치 대기', tone: 'idle' },
  IN_PROGRESS: { label: '진행 중', tone: 'info' },
  ON_HOLD: { label: '보류', tone: 'warn' },
  COMPLETED: { label: '완료', tone: 'ok' },
  CANCELLED: { label: '취소', tone: 'idle' },
}

export const timeLabel = (value) => value?.slice(0, 16).replace('T', ' ') ?? '—'
export const units = (value) => value.toLocaleString('ko-KR') + '개'

export function completionRequest(task, location, input) {
  if (task.status !== 'IN_PROGRESS') throw new Error('진행 중인 작업만 적치할 수 있습니다.')
  if (!location || location.status !== 'ACTIVE' || location.storageType !== task.storageType) {
    throw new Error('보관 유형이 일치하는 활성 위치를 선택하세요.')
  }
  const quantity = Number(input)
  const max = Math.min(task.remainingQuantity, location.remainingCapacity)
  if (!Number.isInteger(quantity) || quantity < 1 || quantity > max) {
    throw new Error('적치 수량은 작업 잔량과 위치 여유 공간 내에서 양의 정수로 입력하세요.')
  }
  // 부분 적치 또는 동시 요청을 구분할 수 있도록 조회 시점의 잔량을 전송한다.
  return { storageLocationId: location.id, quantity, remainingQuantity: task.remainingQuantity }
}
