// 상자 적재 구역과 작업장 소품 모델
import * as THREE from 'three'
import { CELL, OFFICE, PILLARS, PILLAR_HALF, SCALE } from './hubLayout.js'
import { makeSign, makeWorker } from './hubModels.js'

const ARM_LENGTH = 1.35
const SHOULDER = 1.0
const TOOL = 0.45

// 회전축 둘과 집게로 상자 윗면을 잡는 로봇 팔
export function makeArm(kit) {
  const white = kit.material(0xf4f6f9, { roughness: 0.3 })
  const orange = kit.material(0xf59a23, { roughness: 0.35 })
  const dark = kit.material(0x2b3038)
  const base = kit.bake([
    kit.tube(0.48, 0.34, kit.material(0xf2b90c, { roughness: 0.4 }), 0, 0.17, 0),
    kit.tube(0.36, 0.26, dark, 0, 0.45, 0),
  ])
  const turret = kit.bake([kit.tube(0.3, 0.3, white, 0, 0.72, 0), kit.box(0.56, 0.42, 0.46, white, 0, SHOULDER, 0, 0.12), kit.tube(0.2, 0.66, orange, 0, SHOULDER, 0, 'x')])
  const upper = kit.bake([kit.box(0.28, ARM_LENGTH, 0.26, white, 0, ARM_LENGTH / 2, 0, 0.1), kit.tube(0.17, 0.46, orange, 0, ARM_LENGTH, 0, 'x')])
  const fore = kit.bake([kit.box(0.2, ARM_LENGTH, 0.2, white, 0, ARM_LENGTH / 2, 0, 0.08), kit.tube(0.12, 0.32, orange, 0, ARM_LENGTH, 0, 'x')])
  const tool = kit.bake([kit.tube(0.07, TOOL - 0.06, dark, 0, (TOOL - 0.06) / 2, 0), kit.box(0.4, 0.06, 0.4, dark, 0, TOOL - 0.03, 0, 0.02)])
  upper.position.y = SHOULDER
  fore.position.y = ARM_LENGTH
  tool.position.y = ARM_LENGTH
  fore.add(tool)
  upper.add(fore)
  turret.add(upper)
  const group = new THREE.Group()
  group.add(base, turret)
  group.userData.pose = (arm) => {
    const rise = arm.tip.y + TOOL - SHOULDER
    const reach = arm.tip.reach
    const lift = Math.atan2(rise, reach)
    const bend = Math.acos(Math.min(1, Math.hypot(reach, rise) / (2 * ARM_LENGTH)))
    turret.rotation.y = arm.tip.yaw
    upper.rotation.x = Math.PI / 2 - (lift + bend)
    fore.rotation.x = 2 * bend
    // 집게는 언제나 아래를 본다
    tool.rotation.x = Math.PI / 2 + (lift - bend)
  }
  return group
}

// 선반 밑으로 들어가는 납작한 이동 로봇
export function makeAmr(kit) {
  const group = kit.bake([
    kit.box(0.9, 0.2, 0.9, kit.material(0xf2b90c, { roughness: 0.35 }), 0, 0.17, 0, 0.09),
    kit.box(0.94, 0.06, 0.94, 0x2b3038, 0, 0.09, 0, 0.02),
    ...[-1, 1].flatMap((side) => [
      kit.box(0.5, 0.05, 0.03, kit.lamp(0x38bdf8), 0, 0.18, side * 0.455, 0.01),
      kit.box(0.03, 0.05, 0.5, kit.lamp(0xff5b4d), side * 0.455, 0.18, 0, 0.01),
    ]),
  ])
  const plate = kit.bake([kit.tube(0.3, 0.05, kit.metal(0xc6ced8), 0, 0.29, 0), kit.tube(0.14, 0.06, 0x2b3038, 0, 0.29, 0)])
  group.add(plate)
  group.userData.pose = (vehicle) => {
    plate.position.y = vehicle.lift
  }
  return group
}

// 상자를 쌓아 통째로 옮기는 다리 달린 선반
export function makePod(kit) {
  const blue = kit.material(0x2f7fc4, { roughness: 0.45 })
  const half = CELL.podHalf - 0.03
  return kit.bake([
    kit.box(1.15, 0.07, 1.15, blue, 0, CELL.podDeck - 0.045, 0, 0.02),
    ...[-half, half].flatMap((x) => [-half, half].map((z) => kit.box(0.06, 0.95, 0.06, blue, x, 0.475, z, 0.01))),
  ])
}

// 손수레를 미는 작업자
export function makeCart(kit) {
  const worker = makeWorker(kit)
  const metal = kit.metal(0x8995a3)
  const cart = kit.bake([
    kit.box(0.78, 0.06, 1.2, kit.material(0x1d5fd0), 0, 0.26, 0.96, 0.02),
    ...[-0.34, 0.34].flatMap((x) => [
      kit.box(0.05, 0.85, 0.05, metal, x, 0.68, 0.4, 0.02),
      kit.tube(0.1, 0.07, 0x17191d, x, 0.1, 0.55, 'x'),
      kit.tube(0.1, 0.07, 0x17191d, x, 0.1, 1.38, 'x'),
    ]),
    kit.box(0.74, 0.05, 0.05, metal, 0, 1.1, 0.4, 0.02),
    ...[[-0.18, 0.49, 0.78], [0.18, 0.49, 1.2], [-0.16, 0.49, 1.24], [0.17, 0.49, 0.78], [0, 0.88, 0.95]].map(([x, y, z], index) =>
      kit.box(0.33, 0.38, 0.38, kit.material([0xd9b07a, 0xcb9f68, 0xe2bd8c][index % 3], { map: kit.texture('carton') }), x, y, z, 0.02),
    ),
  ])
  const group = new THREE.Group()
  group.add(worker, cart)
  group.userData.pose = (vehicle, time) => worker.userData.pose(vehicle, time, true)
  return group
}

// 번호가 붙은 노란 기둥
export function buildPillars(scene, kit) {
  const yellow = kit.material(0xf2b90c, { roughness: 0.5 })
  const size = PILLAR_HALF * 2
  const parts = PILLARS.flatMap(({ x, z }) => [
    kit.box(size, 1.3, size, kit.material(0xaeb8c4, { roughness: 0.8 }), x, 0.65, z, 0.03),
    kit.box(size - 0.16, 3.9, size - 0.16, yellow, x, 3.2, z, 0.03),
    kit.box(size - 0.14, 0.24, size - 0.14, kit.material(0xffffff, { map: kit.texture('hazard', 2, 1) }), x, 1.5, z, 0),
    kit.box(size, 0.14, size, 0x39434f, x, 5.2, z, 0.02),
  ])
  scene.add(kit.bake(parts))
  PILLARS.forEach(({ code, x, z }) => {
    const plate = makePlate(code)
    plate.position.set(x, 3.4, z + PILLAR_HALF - 0.07)
    scene.add(plate)
  })
}

// 기둥 앞면에 붙는 글자판
function makePlate(text) {
  const canvas = document.createElement('canvas')
  canvas.width = 64
  canvas.height = 80
  const context = canvas.getContext('2d')
  context.fillStyle = '#ffffff'
  context.fillRect(0, 0, 64, 80)
  context.fillStyle = '#1f2937'
  context.font = '800 56px sans-serif'
  context.textAlign = 'center'
  context.textBaseline = 'middle'
  context.fillText(text, 32, 43)
  const map = new THREE.CanvasTexture(canvas)
  map.colorSpace = THREE.SRGBColorSpace
  return new THREE.Mesh(new THREE.PlaneGeometry(0.52, 0.65), new THREE.MeshStandardMaterial({ map, roughness: 0.6 }))
}

// 도크 사이의 관제실
export function buildOffice(scene, kit) {
  const { x0, x1, z0, z1, h } = OFFICE
  const width = x1 - x0
  const depth = z1 - z0
  const x = (x0 + x1) / 2
  const z = (z0 + z1) / 2
  const wall = kit.material(0xe6ebf1, { roughness: 0.6 })
  const parts = [
    kit.box(width, h, depth, wall, x, h / 2, z, 0.04),
    kit.box(width + 0.3, 0.16, depth + 0.3, 0x39434f, x, h + 0.06, z, 0.03),
    kit.box(width + 0.04, 0.3, depth + 0.04, kit.material(0x2457a8), x, 0.15, z, 0.02),
    ...[-1.7, 0.1].map((shift) => kit.box(1.5, 1.05, 0.06, kit.material(0xbfe3ff, { emissive: 0x7cc0f2, emissiveIntensity: 0.5 }), x + shift, 1.75, z1 + 0.02, 0.02)),
    kit.box(0.95, 2.1, 0.08, kit.material(0x5d7894), x + 2.1, 1.05, z1 + 0.02, 0.02),
    kit.box(0.06, 0.06, 0.1, kit.metal(0xd6dce3), x + 1.78, 1.05, z1 + 0.09, 0.02),
    // 지붕 위 실외기
    kit.box(1.2, 0.7, 0.8, 0xcfd6de, x - 1.6, h + 0.48, z - 0.6, 0.05),
    kit.tube(0.26, 0.06, 0x2b3038, x - 1.6, h + 0.48, z - 0.18, 'z'),
  ]
  scene.add(kit.bake(parts))
  const sign = makeSign('관제실', 3)
  sign.position.set(x + 0.7, h + 0.7, z1)
  scene.add(sign)
}

// 무게를 재는 바닥 저울과 화면
export function buildScale(scene, kit, makeLoad) {
  scene.add(
    kit.bake([
      kit.box(1.4, 0.12, 1.4, kit.material(0xf2b90c), SCALE.x, 0.06, SCALE.z, 0.02),
      kit.box(1.24, 0.06, 1.24, kit.metal(0xb8c2cd), SCALE.x, 0.14, SCALE.z, 0.02),
      kit.box(0.08, 1.3, 0.08, 0xf07c1c, SCALE.x - 0.62, 0.7, SCALE.z + 0.62, 0.02),
      kit.box(0.42, 0.26, 0.1, 0x14181e, SCALE.x - 0.62, 1.44, SCALE.z + 0.62, 0.03),
      kit.box(0.34, 0.18, 0.02, kit.lamp(0x34d17c), SCALE.x - 0.62, 1.44, SCALE.z + 0.68, 0),
    ]),
  )
  const load = makeLoad(kit, 4)
  load.position.set(SCALE.x, 0.17, SCALE.z)
  scene.add(load)
}

// 게이트에서 이어지는 상자 레일과 택배 출고 벨트
export function buildCell(scene, kit, paintFloor) {
  const { rail, out, arms, full, empty } = CELL
  const roller = kit.metal(0xc6ced8)
  const leg = kit.metal(0x66717e)
  const blue = kit.material(0x1d5fd0, { roughness: 0.35 })
  const parts = []
  for (let z = rail.end - 0.3; z <= rail.z0 + 0.3; z += 0.24) {
    parts.push(kit.tube(0.05, 0.72, roller, rail.x, rail.y - 0.05, z, 'x'))
  }
  const length = rail.z0 - rail.end + 0.6
  const middle = (rail.z0 + rail.end) / 2
  ;[-0.4, 0.4].forEach((side) => {
    parts.push(kit.box(0.08, 0.2, length, blue, rail.x + side, rail.y - 0.08, middle, 0.02))
    for (let z = rail.end; z < rail.z0; z += 2.1) {
      parts.push(kit.box(0.07, rail.y - 0.15, 0.07, leg, rail.x + side, (rail.y - 0.15) / 2, z, 0.01))
    }
  })
  parts.push(kit.box(0.88, 0.32, 0.08, blue, rail.x, rail.y + 0.02, rail.end - 0.36, 0.02))

  // 왼쪽 벽 밖으로 나가는 벨트
  const wide = out.x0 - out.end
  const map = kit.texture('belt', wide / 0.8, 1)
  parts.push(
    ...[-0.4, 0.4].map((side) => kit.box(wide, 0.24, 0.1, kit.material(0xe8742c, { roughness: 0.4 }), out.x0 - wide / 2, out.y - 0.1, out.z + side, 0.02)),
    kit.box(0.1, 0.24, 0.9, kit.material(0xe8742c, { roughness: 0.4 }), out.x0, out.y - 0.1, out.z, 0.02),
  )
  for (let x = out.x0 - 0.6; x > out.end; x -= 2) {
    ;[-0.34, 0.34].forEach((side) => parts.push(kit.box(0.08, out.y - 0.2, 0.08, leg, x, (out.y - 0.2) / 2, out.z + side, 0.01)))
  }
  const frame = kit.material(0x39434f)
  parts.push(
    kit.box(0.5, 2.3, 0.24, frame, -32.8, 1.15, out.z - 0.75, 0.02),
    kit.box(0.5, 2.3, 0.24, frame, -32.8, 1.15, out.z + 0.75, 0.02),
    kit.box(0.5, 0.3, 1.74, frame, -32.8, 2.35, out.z, 0.02),
    ...[-0.45, -0.15, 0.15, 0.45].map((side) => kit.box(0.03, 1.35, 0.28, 0x1f2937, -32.55, 1.52, out.z + side, 0)),
  )
  scene.add(kit.bake(parts))
  const belt = kit.box(wide, 0.06, 0.74, kit.material(0xffffff, { map, roughness: 0.8 }), out.x0 - wide / 2, out.y - 0.035, out.z, 0)
  belt.userData.moving = true
  scene.add(belt)
  const sign = makeSign('택배 출고', 3)
  sign.position.set(-31, 3.2, out.z)
  scene.add(sign)

  // 선반이 놓이는 자리와 로봇 길
  const mark = (x, z, half, color) => {
    const edge = 0.09
    paintFloor(scene, x - half, x + half, z - half, z - half + edge, color, 2)
    paintFloor(scene, x - half, x + half, z + half - edge, z + half, color, 2)
    paintFloor(scene, x - half, x - half + edge, z - half, z + half, color, 2)
    paintFloor(scene, x + half - edge, x + half, z - half, z + half, color, 2)
  }
  ;[...full, ...empty, ...arms.map((arm) => arm.station)].forEach((spot) => mark(spot.x, spot.z, 0.74, 0xf97316))
  paintFloor(scene, CELL.aisle - 0.06, CELL.aisle + 0.06, -17, -4.3, 0x38bdf8, 2)
  arms.forEach((arm) => paintFloor(scene, arm.x - 0.75, arm.x + 0.75, arm.z - 0.75, arm.z + 0.75, 0xf2b90c, 1, 0.5))
  return (distance) => {
    map.offset.x += distance / 0.8
  }
}
