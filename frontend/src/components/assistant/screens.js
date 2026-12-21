// [기능] 지금 화면에 없는 입력란을 지시하면 그 입력란이 있는 화면을 찾는다

// 화면별 경로와 입력란 이름. 입력란이 있는 업무 화면을 만들면 여기에 한 줄 추가한다
const SCREENS = [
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
export function findScreen(message, currentPath) {
  const text = normalize(message)
  return (
    SCREENS.find(
      (screen) =>
        screen.path !== currentPath && screen.fields.some((name) => text.includes(normalize(name))),
    ) ?? null
  )
}
