// 화면에서 쓰는 권한 묶음. 기준은 서버의 SecurityConfig이고 화면은 못 쓰는 항목을 미리 감추기만 한다
export const ADMIN = ['ORG_ADMIN']
export const INBOUND_WORKERS = ['INBOUND_STAFF', 'ORG_ADMIN']
export const PUTAWAY_WORKERS = [...INBOUND_WORKERS, 'INVENTORY_STAFF']
export const OUTBOUND_WORKERS = ['OUTBOUND_STAFF', 'ORG_ADMIN']

// roles를 주지 않으면 로그인한 누구나 쓸 수 있다
export const hasRole = (user, roles) => !roles || (user?.roleCodes ?? []).some((code) => roles.includes(code))
