// 메인 화면 물류센터의 배치 값. 단위는 미터, x는 좌우, z는 앞뒤

export const HALL = { x0: -32, x1: 32, z0: -22, z1: 20 }
export const WALL_HEIGHT = 9.5

export const BAY = { w: 2.8, d: 1.1, levels: [0.35, 2.0, 3.65, 5.3], h: 6.4 }
export const BAYS_PER_ROW = 12
export const RACK_GROUPS = [
  { code: 'A', zc: -17 },
  { code: 'B', zc: -9 },
  { code: 'C', zc: -1 },
]

// 랙 한 줄. face는 물건을 넣고 빼는 앞면 방향
export const RACK_ROWS = RACK_GROUPS.flatMap((group) => [
  { code: group.code, z: group.zc - BAY.d / 2 - 0.1, face: -1 },
  { code: group.code, z: group.zc + BAY.d / 2 + 0.1, face: 1 },
])

export const RACK_RECTS = RACK_GROUPS.map((group) => ({
  code: group.code,
  x0: (-BAYS_PER_ROW * BAY.w) / 2,
  x1: (BAYS_PER_ROW * BAY.w) / 2,
  z0: group.zc - BAY.d - 0.1,
  z1: group.zc + BAY.d + 0.1,
}))

// 랙 구역 오른쪽의 냉동·냉장 창고
export const COLD_ROOMS = [
  { key: 'frozen', label: '냉동 창고', temp: '-18℃', x0: 19.5, x1: 31.5, z0: -21, z1: -10.5, floor: 0x9fdcff, wall: 0x8fd8ff, color: '#38bdf8' },
  { key: 'chilled', label: '냉장 창고', temp: '3℃', x0: 19.5, x1: 31.5, z0: -9.5, z1: 1, floor: 0xa8e8da, wall: 0x7fe3d0, color: '#2dd4bf' },
]

// 입고장은 앞쪽 왼편, 출고장은 앞쪽 오른편
export const DOCK_BAYS = [
  { id: 'T-101', kind: 'in', label: 'DOCK-IN 1', x: -29.6, stripe: 0x3b82f6, start: 10 },
  { id: 'T-102', kind: 'in', label: 'DOCK-IN 2', x: -17, stripe: 0x0ea5e9, start: 36 },
  { id: 'T-201', kind: 'out', label: 'DOCK-OUT 1', x: 10, stripe: 0xf97316, start: 14 },
  { id: 'T-202', kind: 'out', label: 'DOCK-OUT 2', x: 22, stripe: 0xef4444, start: 1 },
]

// 트럭 중심의 주차, 도착 대기, 화면 밖 위치. 짐칸 뒤끝은 중심에서 5.6m 뒤
export const TRUCK_Z = { park: 26.4, queue: 46, far: 74 }
export const TRUCK_REAR = 5.6

// 지게차 중심에서 포크 위 화물 중심까지의 거리
export const LOAD_REACH = 2.05
export const LOAD_SIZE = { w: 1.0, h: 0.92, d: 1.0 }

// 입고 레일. 도크마다 하나씩 안쪽으로 뻗고, 검수 게이트를 지난다
// 1번 레일은 상자로 나뉘어 상자 적재 구역까지, 2번 레일은 적치 지게차 앞까지 이어진다
export const BELT = { y: 1.0, half: 0.78, z1: 13.9, z0: 7.1, input: 13, gate: 10.6, gateHalf: 1.15, end: 7.9 }
export const INSPECT_DESK = { x: -23.3, z: 11.6 }

// 출고 검수대. 뒤쪽으로 넣으면 게이트를 지나 앞쪽으로 나온다
export const SCANNER = { z0: 8.6, z1: 13.1, y: 0.75, half: 0.7, gate: 10.85, gateHalf: 1.1, input: 9.2, output: 12.5 }

// 지게차가 다니는 통로
export const LANES = { front: 4.4, middle: -5, side: -20, dock: 17.1 }

export const AGV_STOPS = { pick: 14.1, dock: 19.2 }

// 바닥에 쌓아 둔 상자 더미
export const CLUTTER = [
  { x: 27, z: 12 },
  { x: 27, z: 16 },
  { x: 14.8, z: 17 },
]

// 지게차가 실제로 넣고 빼는 랙 칸. 적치는 왼쪽, 피킹은 오른쪽을 써서 길이 겹치지 않는다
const bayX = (bay) => (bay - (BAYS_PER_ROW - 1) / 2) * BAY.w
const makeSlots = (kind, rowIndex, bays, levels, lane) =>
  bays.flatMap((bay) =>
    levels.flatMap((level) =>
      [-0.65, 0.65].map((offset) => ({
        kind,
        code: RACK_ROWS[rowIndex].code,
        rowIndex,
        bay,
        level,
        side: offset < 0 ? 0 : 1,
        x: bayX(bay) + offset,
        y: BAY.levels[level] + 0.07,
        z: RACK_ROWS[rowIndex].z,
        face: RACK_ROWS[rowIndex].face,
        lane,
      })),
    ),
  )

export const PUTAWAY_SLOTS = [
  ...makeSlots('putaway', 5, [1, 3], [0, 1, 2], 'front'),
  ...makeSlots('putaway', 4, [2], [0, 1], 'middle'),
]
export const PICK_SLOTS = makeSlots('pick', 5, [8, 10], [0, 1, 2], 'front')

// 번호를 붙인 건물 기둥. 장비가 도는 자리를 피해 세운다
export const PILLARS = [
  { code: 'A', x: -10, z: 7.5 },
  { code: 'B', x: 4.5, z: 7.5 },
  { code: 'C', x: 16, z: 7.5 },
  { code: 'D', x: -18, z: -10 },
  { code: 'E', x: 18.1, z: -10 },
]
export const PILLAR_HALF = 0.42

// 도크 사이의 관제실과 바닥 저울
export const OFFICE = { x0: 1, x1: 7, z0: 15.2, z1: 19.4, h: 2.9 }
export const SCALE = { x: 16, z: 12.4, half: 0.65 }

// 상자 적재 구역. 레일로 온 상자를 로봇 팔이 선반에 쌓고, 이동 로봇이 선반째 옮기고, 작업자가 택배 벨트로 나른다
const SLOT_ROWS = [-7.1, -8.8, -10.5, -12.2, -13.9]
const AISLE = -27.3
const CROSS = -4.3
export const CELL = {
  label: '상자 적재 구역',
  colors: [0xd9463e, 0x3f6fd8, 0xe9dc93, 0xe8833a, 0xd9b07a],
  carton: { w: 0.5, h: 0.4 },
  rail: { x: -29.6, z0: 9.2, end: -0.4, y: 0.8, half: 0.42 },
  out: { z: -19.5, x0: -24.2, drop: -24.6, end: -33.2, y: 0.8, half: 0.42 },
  aisle: AISLE,
  arms: [
    { name: 'R-11', job: 'stack', x: -27.7, z: -0.4, pick: -Math.PI / 2, rest: 0, drop: Math.PI / 2, station: { x: -25.8, z: -0.4, via: [[-25.8, CROSS], [AISLE, CROSS]] } },
    { name: 'R-12', job: 'stack', x: -29.6, z: -2.4, pick: 0, rest: -Math.PI / 2, drop: -Math.PI, station: { x: -29.6, z: CROSS, via: [[AISLE, CROSS]] } },
    { name: 'R-13', job: 'unstack', x: -29.2, z: -17.6, pick: Math.PI / 2, rest: Math.PI * 0.75, drop: Math.PI, station: { x: AISLE, z: -17.6, via: [] } },
  ],
  full: SLOT_ROWS.map((z) => ({ x: -24.7, z, via: [[AISLE, z]] })),
  empty: SLOT_ROWS.map((z) => ({ x: -29.9, z, via: [[AISLE, z]] })),
  home: { x: AISLE, z: -15.2 },
  podHalf: 0.575,
  podDeck: 0.46,
  walk: -23.5,
}

// 입고 2번 도크 옆의 팔레트 적치장
export const YARD_STACK = { x: -11.5, z: 11.6, columns: 6, rows: 5, gap: 1.5 }
