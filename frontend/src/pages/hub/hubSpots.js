// 위치 코드를 지게차가 갈 자리로 바꾼다. 랙 칸과 단은 화면에서 정한 자리이며 실제 좌표가 아니다
import { BAY, BAYS_PER_ROW, COLD_ROOMS, LANES, RACK_GROUPS, RACK_ROWS } from './hubLayout.js'

// 랙 앞면 쪽 통로. A, B, C 랙 순서
const RACK_LANES = [-13, LANES.middle, LANES.front]
// 랙 오른쪽 끝과 냉동·냉장 창고 사이 통로
const EAST = 17.25

// path는 앞 통로에서 그 자리까지의 길
export function spotFor(code, { cells = [], cold = {} } = {}) {
  const seed = [...code].reduce((sum, char) => sum + char.charCodeAt(0), 0)
  const cell = cells.find((item) => item.shelf?.code === code)
  if (cell) {
    const group = RACK_GROUPS.findIndex((item) => item.code === cell.rack.code)
    const x = (cell.bay - (BAYS_PER_ROW - 1) / 2) * BAY.w + (seed % 2 ? 0.65 : -0.65)
    const lane = RACK_LANES[group]
    const path = lane === LANES.front ? [[x, lane]] : [[LANES.side, LANES.front], [LANES.side, lane], [x, lane]]
    return { id: `rack:${code}`, kind: 'rack', x, y: BAY.levels[seed % 3] + 0.07, z: RACK_ROWS[group * 2 + 1].z, lane, path }
  }
  const room = COLD_ROOMS.find((item) => item.key === cold[code])
  if (room) {
    const z = (room.z0 + room.z1) / 2
    return { id: `cold:${code}`, kind: 'cold', x: room.x0 - 1.6, y: 0.32, z, path: [[EAST, LANES.front], [EAST, z], [room.x0 - 1.6, z]] }
  }
  return { id: `aisle:${code}`, kind: 'aisle', x: EAST, y: 0.32, z: LANES.front, path: [[EAST, LANES.front]] }
}
