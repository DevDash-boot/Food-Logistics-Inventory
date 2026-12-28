// [기능] 지금 화면에 없는 입력란을 지시하면 그 입력란이 있는 화면을 찾는다

// 화면별 경로와 입력란 이름. 입력란이 있는 업무 화면을 만들면 여기에 한 줄 추가한다
// TODO 입력란이 생긴 다른 파트 화면 등록
const SCREENS = [
  { path: '/outbound/new', title: '출고 요청 등록', fields: ['출고일'] },
  // 화면에 바로 보이는 입력란만, 흔한 말은 제외
  { path: '/inbound', title: '입고 요청', fields: ['거래처 번호', '정렬 기준'] },
  { path: '/inventory', title: '재고 현황', fields: ['재고 검색', '재고 정렬'] },
  { path: '/inventory/movements', title: '재고 이동', fields: ['이동 상태', '요청 시작일', '요청 종료일'] },
  { path: '/inventory/products', title: '상품 관리', fields: ['대분류'] },
  { path: '/inventory/locations', title: '보관 위치', fields: ['보관 유형', '사용 상태'] },
  // 게시판 입력란 구분용 화면 이름
  { path: '/board/handovers/new', title: '인수인계 쓰기', fields: ['인수인계 제목', '인수인계 내용'] },
  { path: '/board/notices/new', title: '공지 쓰기', fields: ['공지 제목', '공지 내용'] },
  ...(import.meta.env.DEV
    ? [
        {
          path: '/assistant-demo',
          title: 'AI 도우미 연습',
          fields: ['수량', '단가', '납기일', '보관 방식', '메모'],
        },
      ]
    : []),
]

const normalize = (text) => text.replace(/\s/g, '')

// 지시에 나온 입력란 이름으로 이동할 화면을 고른다. 지금 화면이거나 없으면 null
// 지금 화면의 입력란 이름에 들어 있는 말은 제외
export function findScreen(message, currentPath, currentLabels = []) {
  const text = normalize(message)
  const here = currentLabels.map(normalize)
  const isElsewhere = (name) => text.includes(name) && !here.some((label) => label.includes(name))
  return (
    SCREENS.find(
      (screen) =>
        screen.path !== currentPath && screen.fields.some((name) => isElsewhere(normalize(name))),
    ) ?? null
  )
}
