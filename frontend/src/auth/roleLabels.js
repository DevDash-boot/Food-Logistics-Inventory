// 서버의 권한 코드(RoleCode)를 화면에 보여 줄 이름으로 바꾼다.
export const ROLE_LABELS = {
  ORG_ADMIN: '조직 관리자',
  INBOUND_STAFF: '입고관리 직원',
  INVENTORY_STAFF: '재고관리 직원',
  OUTBOUND_STAFF: '출고관리 직원',
  QUALITY_STAFF: '품질관리 직원',
}

// 조직 관리자는 직함까지 붙여 부른다
export const honorific = (user) =>
  (user.roleCodes ?? []).includes('ORG_ADMIN') ? `${user.name} 관리자님` : `${user.name}님`
