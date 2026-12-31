// 메인 3D 화면에서 움직이지 않는 건물과 설비
import * as THREE from 'three'
import { mergeGeometries } from 'three/addons/utils/BufferGeometryUtils.js'
import {
  BAY,
  BAYS_PER_ROW,
  BELT,
  CLUTTER,
  COLD_ROOMS,
  DOCK_BAYS,
  HALL,
  INSPECT_DESK,
  PICK_SLOTS,
  PUTAWAY_SLOTS,
  RACK_GROUPS,
  RACK_ROWS,
  SCANNER,
  WALL_HEIGHT,
  YARD_STACK,
} from './hubLayout.js'
import { CARTON_COLORS, makeFloorText, makeSign, seededRandom } from './hubModels.js'

const YARD_Z = { from: HALL.z1 + 0.5, to: 66 }
const ROOM = { x0: HALL.x0 - 1, x1: HALL.x1 + 1, z0: HALL.z0 - 1 }

// 바닥에 칠한 면. 겹치는 순서를 정해 선이 깜박이지 않게 한다
export function paintFloor(scene, x0, x1, z0, z1, color, order = 1, opacity = 1) {
  const mesh = new THREE.Mesh(
    new THREE.PlaneGeometry(x1 - x0, z1 - z0),
    new THREE.MeshBasicMaterial({
      color,
      transparent: true,
      opacity,
      depthWrite: false,
      polygonOffset: true,
      polygonOffsetFactor: -order,
      polygonOffsetUnits: -order * 4,
    }),
  )
  mesh.rotation.x = -Math.PI / 2
  mesh.position.set((x0 + x1) / 2, 0.012 * order, (z0 + z1) / 2)
  mesh.renderOrder = order
  scene.add(mesh)
}

function ground(scene, kit, x0, x1, z0, z1, name, tile) {
  const mesh = new THREE.Mesh(
    new THREE.PlaneGeometry(x1 - x0, z1 - z0),
    kit.matte(kit.texture(name, (x1 - x0) / tile, (z1 - z0) / tile)),
  )
  mesh.rotation.x = -Math.PI / 2
  mesh.position.set((x0 + x1) / 2, 0, (z0 + z1) / 2)
  scene.add(mesh)
}

// 벽에 붙는 셔터 문. facing은 문이 바라보는 방향
function shutterDoor(kit, x, z, facing, number) {
  const frame = kit.material(0x39434f, { roughness: 0.5 })
  const parts = kit.bake([
    kit.box(5.2, 5.6, 0.12, kit.material(0xffffff, { map: kit.texture('shutter', 1, 1), roughness: 0.5 }), 0, 2.8, 0, 0),
    kit.box(0.4, 6.0, 0.4, frame, -2.75, 3.0, 0.1),
    kit.box(0.4, 6.0, 0.4, frame, 2.75, 3.0, 0.1),
    kit.box(5.9, 0.75, 0.6, frame, 0, 6.1, 0.15),
    kit.box(5.2, 0.28, 0.16, kit.material(0xffffff, { map: kit.texture('hazard', 6, 1) }), 0, 0.16, 0.04, 0),
    kit.box(0.4, 0.3, 0.3, kit.lamp(0x34d17c), 3.4, 4.6, 0.15),
    // 문 앞 충돌 방지봉
    ...[-3.3, 3.3].flatMap((side) => [
      kit.tube(0.16, 1.2, kit.material(0xf2b90c), side, 0.6, 1.2),
      kit.tube(0.165, 0.18, kit.material(0x20242a), side, 0.85, 1.2),
    ]),
  ])
  parts.position.set(x, 0, z)
  parts.rotation.y = facing
  const sign = makeSign(number, 2.5)
  sign.position.set(0, 6.9, 0.5)
  parts.add(sign)
  return parts
}

// 사람이 드나드는 문과 비상구 표시
function smallDoor(kit, x, z, facing) {
  const parts = kit.bake([
    kit.box(1.5, 2.7, 0.14, 0x39434f, 0, 1.35, 0.02),
    kit.box(1.24, 2.5, 0.1, kit.material(0x5d7894, { roughness: 0.4 }), 0, 1.26, 0.08),
    kit.box(0.5, 0.7, 0.04, kit.glass(), 0, 1.85, 0.13),
    kit.box(0.08, 0.08, 0.14, kit.metal(0xd6dce3), 0.46, 1.2, 0.16),
    kit.box(1.1, 0.4, 0.14, kit.lamp(0x16a34a), 0, 3.05, 0.08),
    // 소화기
    kit.tube(0.14, 0.6, kit.material(0xd92d20, { roughness: 0.3 }), 1.3, 0.75, 0.2),
    kit.box(0.5, 0.5, 0.04, kit.material(0xd92d20), 1.3, 1.7, 0.03),
  ])
  parts.position.set(x, 0, z)
  parts.rotation.y = facing
  return parts
}

export function buildHall(scene, kit) {
  ground(scene, kit, ROOM.x0, ROOM.x1, ROOM.z0, YARD_Z.from, 'concrete', 8)

  const yellow = 0xf0bd22
  const line = (x0, x1, z) => paintFloor(scene, x0, x1, z - 0.11, z + 0.11, yellow, 2)
  ;[-13, -5].forEach((z) => {
    line(-17.4, 17, z - 2.35)
    line(-17.4, 17, z + 2.35)
  })
  line(-22.2, 27, 1.9)
  line(-22.2, 27, 6.6)
  line(-27, 27, 19.7)
  // 지게차 세로 통로
  ;[-22.2, -17.9].forEach((x) => paintFloor(scene, x - 0.11, x + 0.11, -2.6, 6.6, yellow, 2))

  // 앞쪽이 트인 세 벽. 윗면을 밝게 해 건물 윤곽을 살린다
  const top = kit.material(0xeef2f7)
  const wallLook = (length) => kit.matte(kit.texture('wall', length / 6, 1))
  const depth = HALL.z1 + 0.5 - ROOM.z0
  const middle = (HALL.z1 + 0.5 + ROOM.z0) / 2
  const width = ROOM.x1 - ROOM.x0
  const wall = (w, d, x, z, length) => {
    const look = wallLook(length)
    const mesh = new THREE.Mesh(new THREE.BoxGeometry(w, WALL_HEIGHT, d), [look, look, top, look, look, look])
    mesh.position.set(x, WALL_HEIGHT / 2, z)
    scene.add(mesh)
  }
  wall(width + 0.8, 0.4, 0, ROOM.z0 - 0.2, width)
  wall(0.4, depth, ROOM.x0 - 0.2, middle, depth)
  wall(0.4, depth, ROOM.x1 + 0.2, middle, depth)

  const trim = []
  const beam = kit.material(0x74808f, { roughness: 0.5 })
  for (let x = -30; x <= 30; x += 10) {
    trim.push(kit.box(0.5, WALL_HEIGHT, 0.4, beam, x, WALL_HEIGHT / 2, ROOM.z0 + 0.2))
  }
  for (let z = -18; z <= 18; z += 9) {
    trim.push(kit.box(0.4, WALL_HEIGHT, 0.5, beam, ROOM.x0 + 0.2, WALL_HEIGHT / 2, z))
    trim.push(kit.box(0.4, WALL_HEIGHT, 0.5, beam, ROOM.x1 - 0.2, WALL_HEIGHT / 2, z))
  }
  // 벽 아래 보호대와 고창
  trim.push(kit.box(width, 0.5, 0.14, kit.material(0x55616f), 0, 0.25, ROOM.z0 + 0.07, 0))
  for (let x = -5; x <= 25; x += 10) {
    trim.push(kit.box(6, 1.1, 0.1, kit.material(0xcfe6fb, { emissive: 0x9fc9ee, emissiveIntensity: 0.55 }), x, 8.1, ROOM.z0 + 0.06, 0))
    trim.push(kit.box(6.3, 0.1, 0.16, beam, x, 7.5, ROOM.z0 + 0.08, 0))
  }
  // 벽 쪽 소모품 선반
  ;[-14].forEach((z) => {
    ;[0.4, 1.4, 2.4].forEach((y) => trim.push(kit.box(0.9, 0.08, 3.2, kit.metal(0x8d99a7), ROOM.x0 + 0.95, y, z, 0.01)))
    ;[-1.55, 1.55].forEach((side) => [0.55, 1.35].forEach((x) => trim.push(kit.box(0.08, 2.9, 0.08, kit.metal(0x5b6673), ROOM.x0 + x, 1.45, z + side, 0.01))))
    ;[-1, 0, 1].forEach((side) => [0.7, 1.7, 2.7].forEach((y) => trim.push(kit.box(0.6, 0.5, 0.7, kit.material(0xcb9f68, { map: kit.texture('carton') }), ROOM.x0 + 0.95, y, z + side, 0.02))))
  })
  scene.add(kit.bake(trim))

  // 사람이 건너는 길과 지게차 진행 방향
  for (let z = 2.3; z < 6.4; z += 0.9) {
    paintFloor(scene, 17.2, 19.4, z, z + 0.45, 0xffffff, 2, 0.85)
  }
  ;[-15, -4, 3, 25].forEach((x) => {
    const arrow = makeFloorText(x < 0 ? '◀' : '▶', 1.5, '#f0bd22')
    arrow.position.set(x, 0.03, 2.9)
    arrow.renderOrder = 3
    scene.add(arrow)
  })

  scene.add(shutterDoor(kit, -20.5, ROOM.z0 + 0.1, 0, 'D-1'))
  scene.add(shutterDoor(kit, ROOM.x1 - 0.1, 7.5, -Math.PI / 2, 'D-2'))
  scene.add(smallDoor(kit, ROOM.x0 + 0.05, 14.8, Math.PI / 2))
  scene.add(smallDoor(kit, ROOM.x1 - 0.05, 14.8, -Math.PI / 2))
}

// 움직이지 않는 물체를 재질별로 합쳐 그리기 횟수를 줄인다
export function mergeStatic(scene) {
  scene.updateMatrixWorld(true)
  const groups = new Map()
  scene.traverse((item) => {
    const { material } = item
    if (!item.isMesh || item.isInstancedMesh || item.userData.moving || Array.isArray(material)) {
      return
    }
    const flat = material.isMeshBasicMaterial && !material.map
    if (material.transparent && !flat) {
      return
    }
    const look = flat ? [material.color.getHex(), material.opacity, material.polygonOffsetFactor] : [material.uuid]
    const key = [...look, item.renderOrder].join()
    groups.set(key, [...(groups.get(key) ?? []), item])
  })
  groups.forEach((items) => {
    if (items.length < 2) {
      return
    }
    const parts = items.map(({ geometry, matrixWorld }) => {
      const copy = geometry.index ? geometry.toNonIndexed() : geometry.clone()
      return copy.applyMatrix4(matrixWorld)
    })
    const merged = new THREE.Mesh(mergeGeometries(parts), items[0].material)
    merged.renderOrder = items[0].renderOrder
    items.forEach((item) => item.removeFromParent())
    scene.add(merged)
  })
}

export function buildRacks(scene, kit) {
  const random = seededRandom(7)
  const bayCount = RACK_ROWS.length * BAYS_PER_ROW
  const levels = BAY.levels.length
  const instanced = (geometry, look, count) => {
    const mesh = new THREE.InstancedMesh(geometry, look, count)
    mesh.count = 0
    scene.add(mesh)
    return mesh
  }
  const posts = instanced(new THREE.BoxGeometry(0.12, BAY.h, 0.12), kit.material(0x2457a8, { roughness: 0.45 }), RACK_ROWS.length * (BAYS_PER_ROW + 1) * 2)
  const braces = instanced(new THREE.BoxGeometry(0.05, 1.42, 0.05), kit.material(0x2457a8, { roughness: 0.45 }), RACK_ROWS.length * (BAYS_PER_ROW + 1) * 4)
  const beams = instanced(new THREE.BoxGeometry(BAY.w - 0.1, 0.14, 0.07), kit.material(0xf07c1c, { roughness: 0.45 }), bayCount * levels * 2)
  const decks = instanced(new THREE.BoxGeometry(BAY.w - 0.1, 0.03, BAY.d - 0.1), kit.metal(0x9aa5b2), bayCount * levels)
  const loads = instanced(new THREE.BoxGeometry(1, 1, 1), kit.material(0xffffff, { map: kit.texture('carton'), roughness: 0.85 }), bayCount * levels * 4)
  const pallets = instanced(new THREE.BoxGeometry(1.08, 0.11, BAY.d * 0.86), kit.material(0xa9814f, { roughness: 0.9 }), bayCount * levels * 2)
  const guards = instanced(new THREE.BoxGeometry(0.22, 0.6, 0.22), kit.material(0xf2b90c, { roughness: 0.5 }), RACK_ROWS.length * (BAYS_PER_ROW + 1))

  const dummy = new THREE.Object3D()
  const color = new THREE.Color()
  const put = (mesh, x, y, z, scale = [1, 1, 1], tilt = 0) => {
    dummy.position.set(x, y, z)
    dummy.scale.set(...scale)
    dummy.rotation.set(tilt, 0, 0)
    dummy.updateMatrix()
    mesh.setMatrixAt(mesh.count, dummy.matrix)
    mesh.count += 1
  }
  // 장비가 직접 넣고 빼는 칸은 비워 둔다
  const taken = new Set([...PUTAWAY_SLOTS, ...PICK_SLOTS].map((slot) => [slot.rowIndex, slot.bay, slot.level, slot.side].join()))

  RACK_ROWS.forEach((row, rowIndex) => {
    for (let index = 0; index <= BAYS_PER_ROW; index += 1) {
      const x = (index - BAYS_PER_ROW / 2) * BAY.w
      ;[-1, 1].forEach((side) => put(posts, x, BAY.h / 2, row.z + (side * (BAY.d - 0.12)) / 2))
      for (let step = 0; step < 4; step += 1) {
        put(braces, x, 0.6 + step * 1.02, row.z, [1, 1, 1], step % 2 ? 0.76 : -0.76)
      }
      put(guards, x, 0.3, row.z + row.face * (BAY.d / 2 - 0.02))
    }
    for (let bay = 0; bay < BAYS_PER_ROW; bay += 1) {
      const x = (bay - (BAYS_PER_ROW - 1) / 2) * BAY.w
      BAY.levels.forEach((level, levelIndex) => {
        ;[-1, 1].forEach((side) => put(beams, x, level - 0.03, row.z + (side * (BAY.d - 0.07)) / 2))
        put(decks, x, level + 0.045, row.z)
        ;[0, 1].forEach((side) => {
          // 상자를 적고 크게 놓아 멀리서도 하나씩 구분되게 한다
          const empty = random() < 0.24
          const twin = random() < 0.12
          const height = 0.8 + random() * 0.3
          // 아래 칸 일부는 파란 플라스틱 상자
          const tint = levelIndex < 2 && random() < 0.3 ? 0x5aa9e6 : CARTON_COLORS[Math.floor(random() * CARTON_COLORS.length)]
          if (empty || taken.has([rowIndex, bay, levelIndex, side].join())) {
            return
          }
          const center = x + (side ? 0.65 : -0.65)
          put(pallets, center, level + 0.12, row.z)
          const addLoad = (offset, w, h) => {
            color.setHex(tint)
            loads.setColorAt(loads.count, color)
            put(loads, center + offset, level + 0.18 + h / 2, row.z, [w, h, BAY.d * 0.8])
          }
          if (twin) {
            addLoad(-0.26, 0.5, height)
            addLoad(0.26, 0.5, height * (0.75 + random() * 0.25))
          } else {
            addLoad(0, 1.02, height)
          }
        })
      })
    }
  })

  RACK_GROUPS.forEach((group) => {
    for (let index = 0; index < 4; index += 1) {
      const sign = makeSign(`${group.code}-0${index + 1}`)
      sign.position.set((index - 1.5) * 8.4, BAY.h + 0.55, group.zc + BAY.d)
      scene.add(sign)
    }
  })
}

// 도크에서 안쪽으로 뻗는 입고 레일 두 줄
export function buildConveyor(scene, kit) {
  const blue = kit.material(0x1d5fd0, { roughness: 0.35 })
  const leg = kit.metal(0x66717e)
  const maps = DOCK_BAYS.filter((bay) => bay.kind === 'in').map((bay, index) => {
    // 1번 레일은 게이트 뒤부터 상자 레일이 이어받는다
    const z0 = index === 0 ? BELT.gate - BELT.gateHalf - 0.1 : BELT.z0
    const length = BELT.z1 - z0
    const middle = (BELT.z1 + z0) / 2
    const map = kit.texture('belt', length / 0.8, 1)
    const belt = kit.box(length, 0.1, 1.24, kit.material(0xffffff, { map, roughness: 0.8 }), bay.x, BELT.y - 0.07, middle, 0)
    belt.rotation.y = Math.PI / 2
    belt.userData.moving = true
    const parts = [
      ...[-0.7, 0.7].map((side) => kit.box(0.14, 0.34, length, blue, bay.x + side, BELT.y - 0.14, middle, 0.03)),
      ...[z0, BELT.z1].map((z) => kit.box(1.5, 0.34, 0.14, blue, bay.x, BELT.y - 0.14, z, 0.03)),
    ]
    for (let z = z0 + 0.5; z < BELT.z1; z += 1.9) {
      ;[-0.6, 0.6].forEach((side) => parts.push(kit.box(0.12, 0.8, 0.12, leg, bay.x + side, 0.4, z, 0.02)))
      parts.push(kit.box(1.2, 0.08, 0.08, leg, bay.x, 0.3, z, 0.01))
    }
    scene.add(belt, kit.bake(parts), makeGate(kit, bay.x, BELT.gate, BELT.y, BELT.gateHalf, 0x3b82f6))
    return map
  })

  // 두 레일 사이의 검수대와 모니터
  const desk = kit.bake([
    kit.box(2.3, 0.08, 1.0, kit.material(0xf1f4f8), 0, 0.98, 0, 0.03),
    ...[-1.05, 1.05].map((x) => kit.box(0.08, 0.96, 0.9, leg, x, 0.48, 0, 0.02)),
    ...[-0.45, 0.45].flatMap((x) => [
      kit.box(0.74, 0.46, 0.05, 0x14181e, x, 1.45, -0.22, 0.02),
      kit.box(0.68, 0.4, 0.02, kit.lamp(0x2c8fd8), x, 1.45, -0.185, 0),
      kit.box(0.08, 0.24, 0.08, 0x14181e, x, 1.12, -0.24, 0.01),
    ]),
  ])
  desk.position.set(INSPECT_DESK.x, 0, INSPECT_DESK.z)
  scene.add(desk)

  // 흐르는 벨트 표면. 도크 순서대로 움직인 거리를 받는다
  return (index, distance) => {
    maps[index].offset.x -= distance / 0.8
  }
}

// 검수를 기다리는 팔레트를 줄지어 쌓은 적치장
export function buildYardStack(scene, kit) {
  const random = seededRandom(33)
  const { x, z, columns, rows, gap } = YARD_STACK
  const count = columns * rows * 2
  const boxes = new THREE.InstancedMesh(new THREE.BoxGeometry(1.02, 0.86, 1.02), kit.material(0xffffff, { map: kit.texture('carton'), roughness: 0.8 }), count)
  const pallets = new THREE.InstancedMesh(new THREE.BoxGeometry(1.12, 0.13, 1.12), kit.material(0xa9814f, { roughness: 0.9 }), count)
  const spot = new THREE.Object3D()
  const color = new THREE.Color()
  let used = 0
  for (let column = 0; column < columns; column += 1) {
    for (let row = 0; row < rows; row += 1) {
      const stack = random() < 0.3 ? 0 : random() < 0.6 ? 1 : 2
      const tone = [0xd9463e, 0x4b55d6, 0xe9e08f, 0xd9b07a][Math.floor(random() * 4)]
      for (let level = 0; level < stack; level += 1) {
        spot.position.set(x + column * gap, 0.065 + level * 1.0, z + row * gap)
        spot.updateMatrix()
        pallets.setMatrixAt(used, spot.matrix)
        spot.position.y += 0.5
        spot.updateMatrix()
        boxes.setMatrixAt(used, spot.matrix)
        boxes.setColorAt(used, color.setHex(tone))
        used += 1
      }
    }
  }
  ;[boxes, pallets].forEach((mesh) => {
    mesh.count = used
    scene.add(mesh)
  })
  const x1 = x + (columns - 1) * gap
  const z1 = z + (rows - 1) * gap
  ;[z - 0.9, z1 + 0.8].forEach((line) => paintFloor(scene, x - 0.9, x1 + 0.9, line, line + 0.12, 0xf97316, 2))
  ;[x - 0.9, x1 + 0.8].forEach((line) => paintFloor(scene, line, line + 0.12, z - 0.9, z1 + 0.9, 0xf97316, 2))
}

// 화물이 지나는 검수 게이트. 원점은 바닥, 화물은 z 방향으로 지난다
function makeGate(kit, x, z, surface, half, color, turn = 0) {
  const shell = kit.material(0xe9eef5, { roughness: 0.32 })
  const height = 1.35
  const gate = kit.bake([
    ...[-0.86, 0.86].map((side) => kit.box(0.14, surface + height, half * 2, shell, side, (surface + height) / 2, 0, 0.05)),
    kit.box(1.86, 0.18, half * 2, shell, 0, surface + height + 0.05, 0, 0.06),
    ...[-half, half].flatMap((end) => [
      kit.box(1.62, 0.07, 0.05, kit.lamp(color), 0, surface + height - 0.08, end, 0.01),
      ...[-0.76, 0.76].map((side) => kit.box(0.06, height, 0.05, kit.lamp(color), side, surface + height / 2, end, 0.01)),
      ...[-0.6, -0.2, 0.2, 0.6].map((side) => kit.box(0.39, height - 0.1, 0.02, kit.material(0x1f2937, { roughness: 0.7 }), side, surface + height / 2 + 0.02, end * 0.93, 0)),
    ]),
    kit.box(0.9, 0.36, 0.06, 0x14181e, 0, surface + height + 0.36, half * 0.6, 0.03),
  ])
  gate.position.set(x, 0, z)
  gate.rotation.y = turn
  return gate
}

export function buildScanners(scene, kit) {
  const middle = (SCANNER.z0 + SCANNER.z1) / 2
  const length = SCANNER.z1 - SCANNER.z0
  const roller = kit.metal(0xc6ced8)
  DOCK_BAYS.filter((bay) => bay.kind === 'out').forEach((bay) => {
    const parts = [...[-0.64, 0.64].map((side) => kit.box(0.12, 0.26, length, kit.material(0xe8742c, { roughness: 0.4 }), side, SCANNER.y - 0.12, middle, 0.03))]
    for (let z = SCANNER.z0 + 0.12; z < SCANNER.z1; z += 0.26) {
      parts.push(kit.tube(0.055, 1.2, roller, 0, SCANNER.y - 0.06, z, 'x'))
    }
    ;[SCANNER.z0 + 0.3, middle, SCANNER.z1 - 0.3].forEach((z) =>
      [-0.6, 0.6].forEach((side) => parts.push(kit.box(0.1, SCANNER.y - 0.1, 0.1, kit.metal(0x66717e), side, (SCANNER.y - 0.1) / 2, z, 0.02))),
    )
    const table = kit.bake(parts)
    table.position.x = bay.x
    scene.add(table, makeGate(kit, bay.x, SCANNER.gate, SCANNER.y, SCANNER.gateHalf, 0xf97316))
  })
}

// 반투명 벽과 밝은 모서리로 안이 보이는 냉동·냉장 창고
export function buildColdRooms(scene, kit) {
  const height = 4.6
  const doorWidth = 3.6
  COLD_ROOMS.forEach((room) => {
    const width = room.x1 - room.x0
    const depth = room.z1 - room.z0
    const cx = (room.x0 + room.x1) / 2
    const cz = (room.z0 + room.z1) / 2
    paintFloor(scene, room.x0, room.x1, room.z0, room.z1, room.floor, 1, 0.75)

    const wall = new THREE.MeshStandardMaterial({
      color: room.wall,
      transparent: true,
      opacity: 0.2,
      roughness: 0.08,
      emissive: room.wall,
      emissiveIntensity: 0.12,
      depthWrite: false,
      side: THREE.DoubleSide,
    })
    const edge = new THREE.LineBasicMaterial({ color: room.color })
    const panel = (w, h, d, x, y, z) => {
      const geometry = new THREE.BoxGeometry(w, h, d)
      const mesh = new THREE.Mesh(geometry, wall)
      mesh.position.set(x, y, z)
      mesh.renderOrder = 8
      // 안에 있는 작업자보다 나중에 그린다
      mesh.userData.moving = true
      const lines = new THREE.LineSegments(new THREE.EdgesGeometry(geometry), edge)
      lines.position.copy(mesh.position)
      scene.add(mesh, lines)
    }
    const thick = 0.2
    const segment = (depth - doorWidth) / 2
    panel(width, height, thick, cx, height / 2, room.z0)
    panel(width, height, thick, cx, height / 2, room.z1)
    panel(thick, height, depth, room.x1, height / 2, cz)
    panel(thick, height, segment, room.x0, height / 2, room.z0 + segment / 2)
    panel(thick, height, segment, room.x0, height / 2, room.z1 - segment / 2)
    panel(width, 0.12, depth, cx, height, cz)

    const frame = kit.material(0xdfe9f2, { roughness: 0.3 })
    const parts = [
      ...[-1, 1].map((side) => kit.box(0.34, 3.5, 0.3, frame, room.x0, 1.75, cz + side * (doorWidth / 2 + 0.05))),
      kit.box(0.4, 0.4, doorWidth + 0.5, frame, room.x0, 3.6, cz),
      kit.box(0.08, 0.16, 1.2, kit.lamp(room.color), room.x0 - 0.22, 3.6, cz, 0.02),
      // 냉각기
      kit.box(1.1, 0.8, 2.6, frame, room.x1 - 0.8, 3.9, cz - 1.2),
      ...[-1.9, -0.5].map((z) => kit.tube(0.34, 0.08, 0x2b3038, room.x1 - 1.38, 3.9, cz + z, 'x')),
    ]
    const palette = room.key === 'frozen' ? [0xeaf5ff, 0xcfe6fa, 0xb8daf5] : [0xe6f7ef, 0xcaecdf, 0xb4e2d2]
    const shelf = (bays, place) => {
      const bayWidth = 2.4
      for (let index = 0; index <= bays; index += 1) {
        ;[-0.45, 0.45].forEach((side) => parts.push(place(0.1, 3.8, 0.1, kit.material(0x2457a8), -((bays * bayWidth) / 2) + index * bayWidth, 1.9, side)))
      }
      ;[0.25, 1.5, 2.75].forEach((level, floor) => {
        ;[-0.45, 0.45].forEach((side) => parts.push(place(bays * bayWidth, 0.1, 0.06, kit.material(0xf07c1c), 0, level, side)))
        for (let index = 0; index < bays * 2; index += 1) {
          const tone = kit.material(palette[(index + floor) % 3], { map: kit.texture('carton') })
          parts.push(place(0.98, 0.62 + ((index * 7 + floor * 3) % 4) * 0.09, 0.76, tone, -((bays * bayWidth) / 2) + (index + 0.5) * 1.2, level + 0.42, 0))
        }
      })
    }
    shelf(4, (w, h, d, look, x, y, z) => kit.box(w, h, d, look, cx + x, y, room.z0 + 1 + z, 0.02))
    shelf(3, (w, h, d, look, x, y, z) => kit.box(d, h, w, look, room.x1 - 1 + z, y, cz + 0.8 + x, 0.02))
    scene.add(kit.bake(parts))

    // 출입문 비닐 커튼
    const curtain = new THREE.MeshStandardMaterial({ color: room.wall, transparent: true, opacity: 0.4, depthWrite: false })
    for (let index = 0; index < 6; index += 1) {
      const strip = new THREE.Mesh(new THREE.BoxGeometry(0.03, 3.3, doorWidth / 6 - 0.05), curtain)
      strip.position.set(room.x0, 1.65, cz + (index - 2.5) * (doorWidth / 6))
      strip.renderOrder = 9
      strip.userData.moving = true
      scene.add(strip)
    }
  })
}

// 바깥 주차장, 도크 문, 하역 구역
export function buildYard(scene, kit) {
  ground(scene, kit, ROOM.x0 - 3, ROOM.x1 + 3, YARD_Z.from, YARD_Z.to, 'asphalt', 12)
  paintFloor(scene, -32.6, -13.8, 14.6, 19.5, 0x3b82f6, 1, 0.24)
  paintFloor(scene, 4, 28, 14.6, 19.5, 0xf97316, 1, 0.24)

  const parts = [kit.box(ROOM.x1 - ROOM.x0 + 0.8, 0.1, 0.24, kit.material(0xffffff, { map: kit.texture('hazard', 60, 1) }), 0, 0.05, YARD_Z.from, 0)]
  const doors = DOCK_BAYS.map((bay) => {
    const accent = bay.kind === 'in' ? 0x3b82f6 : 0xf97316
    ;[-2.3, 2.3].forEach((offset) => paintFloor(scene, bay.x + offset - 0.12, bay.x + offset + 0.12, YARD_Z.from + 0.9, 58, 0xf4f7fb, 2, 0.92))
    const text = makeFloorText(bay.label, 4.2, '#ffffff')
    text.position.set(bay.x, 0.03, 34.4)
    text.renderOrder = 3
    scene.add(text)

    const post = kit.material(0x39434f, { roughness: 0.5 })
    parts.push(
      ...[-1.95, 1.95].flatMap((side) => [
        kit.box(0.34, 4.4, 0.34, post, bay.x + side, 2.2, 20.25),
        kit.box(0.36, 1.1, 0.36, kit.material(0xffffff, { map: kit.texture('hazard', 1, 3) }), bay.x + side, 0.56, 20.25, 0),
        kit.box(0.12, 0.34, 0.1, kit.lamp(accent), bay.x + side, 3.5, 20.45, 0.03),
      ]),
      kit.box(4.24, 0.7, 0.7, post, bay.x, 4.6, 20.2),
      ...[-1.08, 1.08].map((side) => kit.box(0.32, 0.6, 0.22, 0x17191d, bay.x + side, 0.68, 20.66, 0.04)),
    )
    const shutter = kit.box(3.6, 4.2, 0.08, kit.material(0xffffff, { map: kit.texture('shutter', 1, 1), roughness: 0.5 }), 0, 0, 0, 0)
    shutter.geometry = shutter.geometry.clone().translate(0, -2.1, 0)
    shutter.position.set(bay.x, 4.28, 20.25)
    shutter.userData.moving = true
    const sign = makeSign(bay.kind === 'in' ? `IN ${bay.label.at(-1)}` : `OUT ${bay.label.at(-1)}`, 3.2)
    sign.position.set(bay.x, 5.5, 20.3)
    scene.add(shutter, sign)
    return { id: bay.id, shutter, open: 0 }
  })
  scene.add(kit.bake(parts))

  // 트럭이 들어올 때 올라가는 도크 문
  return (bays, delta) => {
    doors.forEach((door) => {
      const bay = bays.find((item) => item.id === door.id)
      const target = bay.truckZ < 31 ? 1 : 0
      door.open += Math.sign(target - door.open) * Math.min(Math.abs(target - door.open), delta / 1.6)
      door.shutter.scale.y = 1 - door.open * 0.94
    })
  }
}

// 바닥에 쌓아 둔 상자 더미
export function buildClutter(scene, kit, makeLoad) {
  const random = seededRandom(21)
  CLUTTER.forEach((spot, order) => {
    const columns = 2 + Math.floor(random() * 2)
    for (let column = 0; column < columns; column += 1) {
      const stack = 1 + Math.floor(random() * 2)
      for (let level = 0; level < stack; level += 1) {
        const load = makeLoad(kit, order * 7 + column * 3 + level)
        load.position.set(spot.x + column * 1.2, level * 0.93, spot.z + random() * 0.2)
        load.rotation.y = (random() - 0.5) * 0.12
        scene.add(load)
      }
    }
  })
}

// 부지 바깥의 잔디와 나무. 정지 배경이라 한 번만 그리고 나무는 인스턴스로 묶음
export function buildGarden(scene, kit) {
  const lawn = new THREE.Mesh(new THREE.PlaneGeometry(600, 600), kit.material(0x9cc47c, { roughness: 1 }))
  lawn.rotation.x = -Math.PI / 2
  lawn.position.set(0, -0.12, 10)
  scene.add(lawn)

  const random = seededRandom(29)
  const spots = []
  // 양옆과 뒤쪽에 조금씩 어긋나게 배치
  for (let z = -30; z <= 62; z += 7) {
    ;[-1, 1].forEach((side) => spots.push([side * (41 + random() * 9), z + random() * 4]))
  }
  for (let x = -34; x <= 34; x += 7) {
    spots.push([x + random() * 3, -29 - random() * 9])
  }

  const trunks = new THREE.InstancedMesh(new THREE.CylinderGeometry(0.22, 0.3, 1.6, 5), kit.material(0x8a6a4a, { roughness: 1 }), spots.length)
  const crowns = new THREE.InstancedMesh(new THREE.IcosahedronGeometry(1.7, 0), kit.material(0xffffff, { roughness: 1 }), spots.length)
  const greens = [0x4f9a55, 0x67ad5c, 0x3f8650].map((value) => new THREE.Color(value))
  const item = new THREE.Object3D()
  spots.forEach(([x, z], index) => {
    const size = 0.8 + random() * 0.5
    item.scale.setScalar(size)
    item.position.set(x, 0.8 * size, z)
    item.updateMatrix()
    trunks.setMatrixAt(index, item.matrix)
    item.position.y = 2.8 * size
    item.rotation.y = random() * Math.PI
    item.updateMatrix()
    crowns.setMatrixAt(index, item.matrix)
    crowns.setColorAt(index, greens[index % greens.length])
  })
  scene.add(trunks, crowns)
}
