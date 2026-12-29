// 틀에서 쓰는 선 아이콘 모양
const PATHS = {
  dashboard: 'M4 4h7v7H4V4Zm9 0h7v4h-7V4ZM4 13h7v7H4v-7Zm9-3h7v10h-7V10Z',
  inbound: 'M4 4h16v16H4V4Zm0 11h4l1.5 2h5l1.5-2h4M12 7v6m-2.5-2.5L12 13l2.5-2.5',
  outbound: 'M4 4h16v16H4V4Zm0 11h4l1.5 2h5l1.5-2h4M12 13V7m-2.5 2.5L12 7l2.5 2.5',
  inventory: 'M3 5h18v4H3V5Zm1.5 4v10h15V9M10 13h4',
  returns: 'M9 7 4.5 11.5 9 16M5 11.5h9.5a4.5 4.5 0 0 1 0 9H12',
  board: 'M4 10v4h3l7 4V6l-7 4H4Zm13.5-1a4 4 0 0 1 0 6M8 14l1.5 5',
  billing: 'M3 6h18v12H3V6Zm0 4h18M7 15h4',
  users: 'M9 11a3.5 3.5 0 1 0 0-7 3.5 3.5 0 0 0 0 7Zm-6 9c0-3.5 2.5-6 6-6s6 2.5 6 6M16 4.5a3.5 3.5 0 0 1 0 6.5M17.5 14.5c2.2.8 3.5 2.8 3.5 5.5',
  menu: 'M4 7h16M4 12h16M4 17h16',
  user: 'M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8Zm-7 8c0-3.6 3.1-6 7-6s7 2.4 7 6',
  close: 'M6 6l12 12M18 6 6 18',
}

function Icon({ name }) {
  return (
    <svg className="icon" viewBox="0 0 24 24" aria-hidden="true">
      <path d={PATHS[name]} />
    </svg>
  )
}

export default Icon
