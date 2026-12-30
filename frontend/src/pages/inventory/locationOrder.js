// 보관 위치 목록 순서. 상온, 냉장, 냉동으로 묶고 그 안에서는 코드 번호순
const TYPE_ORDER = ['AMBIENT', 'CHILLED', 'FROZEN']

export const byTypeAndCode = (a, b) =>
  TYPE_ORDER.indexOf(a.storageType) - TYPE_ORDER.indexOf(b.storageType) || a.code.localeCompare(b.code, 'ko', { numeric: true })
