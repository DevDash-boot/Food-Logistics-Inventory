// 위치 코드를 지게차가 갈 자리로 바꾼다. 랙 칸과 단은 화면에서 정한 자리이며 실제 좌표가 아니다
import { BAY, BAYS_PER_ROW, COLD_ROOMS, LANES, RACK_GROUPS, RACK_ROWS } from './hubLayout.js'

// 랙 앞면 쪽 통로. A, B, C 랙 순서
const RACK_LANES = [-13, LANES.middle, LANES.front]
// 랙 오른쪽 끝과 냉동·냉장 창고 사이 통로
const EAST = 17.25

// 냉동·냉장 창고 문 앞
function doorOf(room) {
  const x = room.x0 - 1.6
  const z = (room.z0 + room.z1) / 2
  return { x, y: 0.32, z, path: [[EAST, LANES.front], [EAST, z], [x, z]] }
}

// 적치 위치가 정해지기 전에 보여 줄 예정 구역. 상온은 랙 사이 통로
export function zoneFor(storageType) {
  const room = COLD_ROOMS.find((item) => item.key === storageType?.toLowerCase())
  if (room) {
    return { label: `${room.label} 앞 (위치 미정)`, ...doorOf(room) }
  }
  if (storageType !== 'AMBIENT') {
    return null
  }
  return { label: '상온 랙 통로 (위치 미정)', x: 0, z: LANES.middle, path: [[LANES.side, LANES.front], [LANES.side, LANES.middle], [0, LANES.middle]] }
}

// 냉동·냉장 창고 안에서 작업자가 서는 자리. 뒤쪽 선반 8칸, 옆 선반 5칸에 위치 코드 순서로 놓는다
export function coldSpot(code, cold = {}) {
  const room = COLD_ROOMS.find((item) => item.key === cold[code])
  if (!room) {
    return null
  }
  const codes = Object.keys(cold).filter((key) => cold[key] === room.key).sort((a, b) => a.localeCompare(b, 'ko', { numeric: true }))
  const index = codes.indexOf(code) % 13
  const middle = (room.z0 + room.z1) / 2
  if (index < 8) {
    const x = room.x0 + 2 + index * 1.1
    return { x, z: room.z0 + 2.3, face: Math.PI, aisle: [x, middle] }
  }
  const x = room.x1 - 2.3
  const z = middle - 1 + (index - 8) * 1.2
  return { x, z, face: Math.PI / 2, aisle: [x - 1.2, z] }
}

// 상온 랙 앞 통로에서 작업자가 서는 자리. 화면에 칸이 없는 위치는 null
export function rackSpot(code, cells = []) {
  const spot = spotFor(code, { cells })
  return spot.kind === 'rack' ? { x: spot.x, z: spot.lane, face: Math.PI } : null
}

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
    return { id: `cold:${code}`, kind: 'cold', ...doorOf(room) }
  }
  return { id: `aisle:${code}`, kind: 'aisle', x: EAST, y: 0.32, z: LANES.front, path: [[EAST, LANES.front]] }
}
