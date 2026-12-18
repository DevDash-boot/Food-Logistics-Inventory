// 메인 화면의 3D 물류센터 장면
// 랙, 컨베이어, 지게차, AGV, 작업자가 정해진 경로를 따라 움직이는 시연용 장면이다

import * as THREE from 'three'
import { OrbitControls } from 'three/addons/controls/OrbitControls.js'

export const HALL = { x0: -32, x1: 32, z0: -22, z1: 20 }

const BAY = { w: 2.8, d: 1.1, levels: [0.35, 2.0, 3.65, 5.3], h: 6.4 }
const BAYS_PER_ROW = 12
const RACK_GROUPS = [
  { code: 'A', zc: -17 },
  { code: 'B', zc: -9 },
  { code: 'C', zc: -1 },
]

// 미니맵이 그릴 랙 영역
export const RACK_RECTS = RACK_GROUPS.map((group) => ({
  code: group.code,
  x0: (-BAYS_PER_ROW * BAY.w) / 2,
  x1: (BAYS_PER_ROW * BAY.w) / 2,
  z0: group.zc - BAY.d - 0.1,
  z1: group.zc + BAY.d + 0.1,
}))

// 냉동·냉장 창고. 랙 구역 오른쪽에 둔다
export const COLD_ROOMS = [
  { key: 'frozen', label: '냉동 창고', temp: '-18℃', x0: 19.5, x1: 31.5, z0: -21, z1: -10.5, floor: 0x9fdcff, wall: 0xcfeeff, color: '#38bdf8' },
  { key: 'chilled', label: '냉장 창고', temp: '3℃', x0: 19.5, x1: 31.5, z0: -9.5, z1: 1, floor: 0xa8e8da, wall: 0xd2f4ec, color: '#2dd4bf' },
]

// 입고장은 앞쪽 왼편, 출고장은 앞쪽 오른편 바깥에 둔다
export const DOCK_BAYS = [
  { id: 'T-101', kind: 'in', label: 'DOCK-IN 1', x: -22, stripe: 0x3b82f6, start: 10 },
  { id: 'T-102', kind: 'in', label: 'DOCK-IN 2', x: -10, stripe: 0x0ea5e9, start: 36 },
  { id: 'T-201', kind: 'out', label: 'DOCK-OUT 1', x: 10, stripe: 0xf97316, start: 14 },
  { id: 'T-202', kind: 'out', label: 'DOCK-OUT 2', x: 22, stripe: 0xef4444, start: 1 },
]

// 도착, 작업, 출발, 대기 순서로 도는 트럭 한 바퀴
const TRUCK_PHASES = [
  ['arriving', 7],
  ['working', 18],
  ['leaving', 6],
  ['waiting', 7],
]
const TRUCK_PARK_Z = 26.4
const TRUCK_FAR_Z = 70

// 판지 색 몇 가지를 섞어 단조롭지 않게 한다
const CARTON_COLORS = [0xc9a06a, 0xb98a55, 0xd4ad78, 0xbf9560, 0xa97f4e]

function seededRandom(seed) {
  let state = seed
  return () => {
    state = (state * 1664525 + 1013904223) % 4294967296
    return state / 4294967296
  }
}

function makeTag(text, dotColor, width = 320) {
  const canvas = document.createElement('canvas')
  canvas.width = width
  canvas.height = 80
  const context = canvas.getContext('2d')
  context.fillStyle = 'rgba(15, 23, 42, 0.88)'
  context.beginPath()
  context.roundRect(2, 2, width - 4, 76, 14)
  context.fill()
  context.fillStyle = dotColor
  context.beginPath()
  context.arc(34, 40, 11, 0, Math.PI * 2)
  context.fill()
  context.fillStyle = '#ffffff'
  context.font = 'bold 34px system-ui, sans-serif'
  context.textAlign = 'left'
  context.textBaseline = 'middle'
  context.fillText(text, 58, 42)
  const sprite = new THREE.Sprite(
    new THREE.SpriteMaterial({ map: new THREE.CanvasTexture(canvas), depthTest: false }),
  )
  sprite.scale.set((width / 320) * 3.6, 0.9, 1)
  sprite.renderOrder = 10
  return sprite
}

function makeSign(text) {
  const canvas = document.createElement('canvas')
  canvas.width = 256
  canvas.height = 112
  const context = canvas.getContext('2d')
  context.fillStyle = '#f8fafc'
  context.fillRect(0, 0, 256, 112)
  context.strokeStyle = '#334155'
  context.lineWidth = 6
  context.strokeRect(3, 3, 250, 106)
  context.fillStyle = '#0f172a'
  context.font = 'bold 68px system-ui, sans-serif'
  context.textAlign = 'center'
  context.textBaseline = 'middle'
  context.fillText(text, 128, 60)
  const sprite = new THREE.Sprite(new THREE.SpriteMaterial({ map: new THREE.CanvasTexture(canvas) }))
  sprite.scale.set(2.3, 1, 1)
  return sprite
}

function box(width, height, depth, color, x = 0, y = 0, z = 0) {
  const mesh = new THREE.Mesh(
    new THREE.BoxGeometry(width, height, depth),
    new THREE.MeshStandardMaterial({ color, roughness: 0.8 }),
  )
  mesh.position.set(x, y, z)
  mesh.castShadow = true
  mesh.receiveShadow = true
  return mesh
}

function cylinder(radius, length, color, x, y, z) {
  const mesh = new THREE.Mesh(
    new THREE.CylinderGeometry(radius, radius, length, 14),
    new THREE.MeshStandardMaterial({ color, roughness: 0.9 }),
  )
  mesh.rotation.z = Math.PI / 2
  mesh.position.set(x, y, z)
  mesh.castShadow = true
  return mesh
}

function carton(width = 0.9, height = 0.7, depth = 0.9) {
  return box(width, height, depth, CARTON_COLORS[Math.floor(Math.random() * CARTON_COLORS.length)])
}

// 모델의 앞쪽은 +z
function makeForklift(withLoad) {
  const group = new THREE.Group()
  group.add(box(1.2, 0.8, 1.9, 0xf2b705, 0, 0.75, -0.1))
  group.add(box(1.2, 0.7, 0.6, 0x3b3f46, 0, 0.7, -1.0))
  group.add(box(0.9, 0.12, 0.8, 0x24282e, 0, 1.2, 0.15))
  ;[-0.55, 0.55].forEach((x) => {
    group.add(box(0.07, 1.3, 0.07, 0x2f343b, x, 1.75, -0.6))
    group.add(box(0.07, 1.3, 0.07, 0x2f343b, x, 1.75, 0.55))
  })
  group.add(box(1.25, 0.07, 1.3, 0x2f343b, 0, 2.4, -0.02))
  ;[-0.35, 0.35].forEach((x) => group.add(box(0.1, 2.6, 0.12, 0x555c66, x, 1.5, 1.15)))
  ;[-0.35, 0.35].forEach((x) => group.add(box(0.12, 0.08, 1.3, 0x3b3f46, x, 0.25, 1.75)))
  ;[-0.6, 0.6].forEach((x) => {
    group.add(cylinder(0.32, 0.25, 0x1f2328, x, 0.32, 0.5))
    group.add(cylinder(0.3, 0.25, 0x1f2328, x, 0.3, -0.85))
  })
  const driver = box(0.4, 0.6, 0.3, 0x1d4ed8, 0, 1.55, -0.3)
  group.add(driver)
  const head = new THREE.Mesh(new THREE.SphereGeometry(0.17, 12, 10), new THREE.MeshStandardMaterial({ color: 0xf5f5f5 }))
  head.position.set(0, 2.0, -0.3)
  group.add(head)
  if (withLoad) {
    const load = carton(1.0, 0.8, 1.0)
    load.position.set(0, 0.7, 1.8)
    group.add(load)
  }
  return group
}

function makeAgv() {
  const group = new THREE.Group()
  group.add(box(1.25, 0.28, 1.7, 0xf1f5f9, 0, 0.3, 0))
  group.add(box(1.27, 0.06, 1.72, 0x2563eb, 0, 0.2, 0))
  group.add(box(1.0, 0.05, 0.1, 0x38bdf8, 0, 0.46, 0.8))
  const pallet = box(1.1, 0.12, 1.1, 0x8a6a45, 0, 0.5, 0)
  group.add(pallet)
  const load = carton(0.95, 0.75, 0.95)
  load.position.set(0, 0.95, 0)
  group.add(load)
  return group
}

function makeWorker() {
  const group = new THREE.Group()
  const legs = [-0.12, 0.12].map((x) => {
    const leg = box(0.16, 0.8, 0.2, 0x2d3748, x, 0.4, 0)
    leg.geometry.translate(0, -0.4, 0)
    leg.position.y = 0.8
    group.add(leg)
    return leg
  })
  group.add(box(0.5, 0.65, 0.3, 0xc6f135, 0, 1.12, 0))
  group.add(box(0.52, 0.08, 0.32, 0xf5f5f5, 0, 1.0, 0))
  const head = new THREE.Mesh(new THREE.SphereGeometry(0.15, 12, 10), new THREE.MeshStandardMaterial({ color: 0xe0b48f }))
  head.position.y = 1.62
  group.add(head)
  const helmet = new THREE.Mesh(
    new THREE.SphereGeometry(0.17, 12, 8, 0, Math.PI * 2, 0, Math.PI / 2),
    new THREE.MeshStandardMaterial({ color: 0xffd23f }),
  )
  helmet.position.y = 1.65
  group.add(helmet)
  group.userData.legs = legs
  group.traverse((object) => {
    object.castShadow = true
  })
  return group
}

// 모델의 앞쪽(운전석)은 +z, 짐칸 뒤쪽은 -z
function makeTruck(stripe) {
  const group = new THREE.Group()
  group.add(box(2.7, 3.0, 8.4, 0xeceff3, 0, 2.5, -1.4))
  group.add(box(2.74, 0.45, 8.0, stripe, 0, 2.2, -1.4))
  group.add(box(2.4, 0.5, 11, 0x363b42, 0, 0.75, 0))
  group.add(box(2.5, 2.2, 2.0, 0xf8fafc, 0, 1.9, 4.0))
  group.add(box(2.52, 0.9, 0.05, 0x1e293b, 0, 2.5, 5.03))
  group.add(box(2.6, 0.2, 0.3, 0x363b42, 0, 0.9, 5.1))
  // 열린 뒷문 안쪽
  group.add(box(2.5, 2.8, 0.1, 0x1f2937, 0, 2.5, -5.58))
  ;[-1.3, 1.3].forEach((x) => {
    ;[-4.6, -3.3, 4.0].forEach((z) => group.add(cylinder(0.5, 0.35, 0x1f2328, x, 0.5, z)))
  })
  return group
}

// 냉동·냉장 창고 안에 놓는 작은 랙
function makeMiniRack(bays, palette) {
  const group = new THREE.Group()
  const bayWidth = 2.4
  const depth = 0.9
  const levels = [0.25, 1.55, 2.85]
  const total = bays * bayWidth
  for (let index = 0; index <= bays; index += 1) {
    const x = -total / 2 + index * bayWidth
    ;[-1, 1].forEach((side) => group.add(box(0.1, 3.8, 0.1, 0x2a5db0, x, 1.9, (side * depth) / 2)))
  }
  levels.forEach((level) => {
    ;[-1, 1].forEach((side) => group.add(box(total, 0.12, 0.08, 0xe8791f, 0, level, (side * depth) / 2)))
    for (let index = 0; index < bays; index += 1) {
      const x = -total / 2 + (index + 0.5) * bayWidth
      const item = box(
        1.6,
        0.8 + Math.random() * 0.3,
        0.7,
        palette[(index + Math.round(level * 3)) % palette.length],
        x,
        level + 0.5,
        0,
      )
      group.add(item)
    }
  })
  return group
}

// 문이 한쪽에 난 반투명 냉동·냉장 창고. 안쪽 랙과 상자가 벽 너머로 보인다
function buildColdRoom(scene, room) {
  const wallHeight = 4.6
  const thick = 0.25
  const doorWidth = 3.6
  const width = room.x1 - room.x0
  const depth = room.z1 - room.z0
  const cx = (room.x0 + room.x1) / 2
  const cz = (room.z0 + room.z1) / 2

  const floor = new THREE.Mesh(
    new THREE.PlaneGeometry(width, depth),
    new THREE.MeshStandardMaterial({ color: room.floor, roughness: 0.4 }),
  )
  floor.rotation.x = -Math.PI / 2
  floor.position.set(cx, 0.035, cz)
  floor.receiveShadow = true
  scene.add(floor)

  const wallMaterial = new THREE.MeshStandardMaterial({
    color: room.wall,
    transparent: true,
    opacity: 0.5,
    roughness: 0.3,
    depthWrite: false,
  })
  const wall = (w, h, d, x, y, z) => {
    const mesh = new THREE.Mesh(new THREE.BoxGeometry(w, h, d), wallMaterial)
    mesh.position.set(x, y, z)
    scene.add(mesh)
  }
  wall(width, wallHeight, thick, cx, wallHeight / 2, room.z0)
  wall(width, wallHeight, thick, cx, wallHeight / 2, room.z1)
  wall(thick, wallHeight, depth, room.x1, wallHeight / 2, cz)
  const segment = (depth - doorWidth) / 2
  wall(thick, wallHeight, segment, room.x0, wallHeight / 2, room.z0 + segment / 2)
  wall(thick, wallHeight, segment, room.x0, wallHeight / 2, room.z1 - segment / 2)
  wall(thick, wallHeight - 3.2, doorWidth, room.x0, 3.2 + (wallHeight - 3.2) / 2, cz)

  // 출입문 비닐 커튼
  const curtain = new THREE.MeshStandardMaterial({ color: 0x6f9fc4, transparent: true, opacity: 0.55 })
  for (let index = 0; index < 3; index += 1) {
    const strip = new THREE.Mesh(new THREE.BoxGeometry(0.05, 3.2, doorWidth / 3 - 0.06), curtain)
    strip.position.set(room.x0, 1.6, cz + (index - 1) * (doorWidth / 3))
    scene.add(strip)
  }

  const glow = new THREE.PointLight(room.color, 14, 16)
  glow.position.set(cx, 4, cz)
  scene.add(glow)

  const palette = room.key === 'frozen' ? [0xe6f4ff, 0xcfe8fb, 0xf4fbff] : [0xe3f6ee, 0xcdeee2, 0xf1fbf7]
  const back = makeMiniRack(4, palette)
  back.position.set(cx, 0, room.z0 + 1.0)
  scene.add(back)
  const side = makeMiniRack(3, palette)
  side.rotation.y = Math.PI / 2
  side.position.set(room.x1 - 1.0, 0, cz + 0.8)
  scene.add(side)

  const tag = makeTag(`${room.label} ${room.temp}`, room.color, 420)
  tag.scale.set(4.7, 0.9, 1)
  tag.position.set(room.x0 - 0.3, 5.9, cz)
  scene.add(tag)
  return { tag, room }
}

// 입고장·출고장 바깥 주차장과 구획
function buildYard(scene) {
  const asphalt = new THREE.MeshStandardMaterial({ color: 0x4b525a, roughness: 0.95 })
  const patch = (x0, x1, z0, z1, material) => {
    const mesh = new THREE.Mesh(new THREE.PlaneGeometry(x1 - x0, z1 - z0), material)
    mesh.rotation.x = -Math.PI / 2
    mesh.position.set((x0 + x1) / 2, 0.015, (z0 + z1) / 2)
    mesh.receiveShadow = true
    scene.add(mesh)
  }
  patch(-40, 40, HALL.z1 + 0.2, 80, asphalt)

  const paint = new THREE.MeshBasicMaterial({ color: 0xf1f5f9 })
  DOCK_BAYS.forEach((bay) => {
    ;[-2.3, 2.3].forEach((offset) => patch(bay.x + offset - 0.07, bay.x + offset + 0.07, HALL.z1 + 1.5, 62, paint))
    // 하역장 범퍼
    scene.add(box(2.4, 1.0, 0.7, 0x20242a, bay.x, 0.5, HALL.z1 + 0.5))
  })

  const inbound = makeTag('입고장 DOCK-IN', '#22c55e', 380)
  inbound.scale.set(4.3, 0.9, 1)
  inbound.position.set(-16, 6.5, HALL.z1 + 1)
  scene.add(inbound)
  const outbound = makeTag('출고장 DOCK-OUT', '#f97316', 400)
  outbound.scale.set(4.5, 0.9, 1)
  outbound.position.set(16, 6.5, HALL.z1 + 1)
  scene.add(outbound)
}

// 하역장 안쪽 입고 검수 구역과 출고 구역
function buildStaging(scene) {
  const zone = (x0, x1, z0, z1, color) => {
    const mesh = new THREE.Mesh(
      new THREE.PlaneGeometry(x1 - x0, z1 - z0),
      new THREE.MeshBasicMaterial({ color, transparent: true, opacity: 0.22, depthWrite: false }),
    )
    mesh.rotation.x = -Math.PI / 2
    mesh.position.set((x0 + x1) / 2, 0.03, (z0 + z1) / 2)
    scene.add(mesh)
  }
  zone(-28, -4, 15, 19.8, 0x3b82f6)
  zone(4, 28, 15, 19.8, 0xf97316)
  const inboundTag = makeTag('입고 검수 구역', '#3b82f6', 380)
  inboundTag.scale.set(4.3, 0.9, 1)
  inboundTag.position.set(-26, 3.2, 14.6)
  scene.add(inboundTag)
  const outboundTag = makeTag('출고 구역', '#f97316', 320)
  outboundTag.position.set(26, 3.2, 14.6)
  scene.add(outboundTag)
}

export function createHubScene(container, { onFrame, onDock, onEvent }) {
  const reducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches

  const scene = new THREE.Scene()
  scene.background = new THREE.Color(0xc9d3dd)
  scene.fog = new THREE.Fog(0xc9d3dd, 70, 150)

  const camera = new THREE.PerspectiveCamera(40, 1, 0.5, 300)
  camera.position.set(-22, 33, 68)

  const renderer = new THREE.WebGLRenderer({ antialias: true })
  renderer.setPixelRatio(Math.min(window.devicePixelRatio, 1.75))
  renderer.shadowMap.enabled = true
  renderer.shadowMap.type = THREE.PCFSoftShadowMap
  renderer.domElement.setAttribute('aria-label', '3D 물류센터 시연 화면')
  container.appendChild(renderer.domElement)

  const controls = new OrbitControls(camera, renderer.domElement)
  controls.target.set(2, 0, 11)
  controls.enableDamping = true
  controls.maxPolarAngle = Math.PI / 2.1
  controls.minDistance = 12
  controls.maxDistance = 95
  controls.update()

  scene.add(new THREE.HemisphereLight(0xffffff, 0x9aa7b4, 1.5))
  const sun = new THREE.DirectionalLight(0xffffff, 1.7)
  sun.position.set(22, 42, 26)
  sun.castShadow = true
  sun.shadow.mapSize.set(2048, 2048)
  Object.assign(sun.shadow.camera, { left: -45, right: 45, top: 40, bottom: -40, near: 1, far: 120 })
  sun.shadow.bias = -0.0004
  scene.add(sun)

  buildHall(scene)
  buildRacks(scene)
  const conveyorBoxes = buildConveyor(scene)
  buildClutter(scene)
  const coldTags = COLD_ROOMS.map((room) => buildColdRoom(scene, room))
  buildYard(scene)
  buildStaging(scene)

  // 움직이는 것들
  const movers = []
  function addMover(object, points, speed, kind, y = 0) {
    const curve = new THREE.CatmullRomCurve3(
      points.map(([x, z]) => new THREE.Vector3(x, 0, z)),
      true,
      'centripetal',
    )
    scene.add(object)
    movers.push({ object, curve, length: curve.getLength(), speed, kind, y, u: Math.random() })
    return object
  }

  const forklift1 = addMover(
    makeForklift(true),
    [[-20, -13], [20, -13], [20, -5], [-20, -5]],
    3.2,
    'forklift',
  )
  const forkliftTag = makeTag('지게차 #F-01', '#f59e0b')
  forkliftTag.position.set(0, 3.6, 0)
  forklift1.add(forkliftTag)
  addMover(makeForklift(false), [[-6, 3], [18, 3], [18, 10], [-6, 10]], 2.8, 'forklift')
  const agv1 = addMover(makeAgv(), [[-22, 5], [22, 5], [22, 8], [-22, 8]], 2.4, 'agv')
  const agvTag = makeTag('AGV #A-01', '#3b82f6')
  agvTag.position.set(0, 2.4, 0)
  agv1.add(agvTag)
  // 출고 구역과 출고장 사이를 오가는 AGV
  addMover(makeAgv(), [[10.5, 15.8], [10.5, 19.4], [11.9, 19.4], [11.9, 15.8]], 1.5, 'agv')
  addMover(makeAgv(), [[22.5, 15.8], [22.5, 19.4], [23.9, 19.4], [23.9, 15.8]], 1.5, 'agv')
  // 입고장에서 검수 구역으로 짐을 옮기는 지게차
  const inboundForklift = addMover(
    makeForklift(true),
    [[-22.8, 19.6], [-22.8, 15.6], [-21.2, 15.6], [-21.2, 19.6]],
    2.4,
    'forklift',
  )
  const inboundTag = makeTag('입고 하차 #F-02', '#22c55e', 340)
  inboundTag.position.set(0, 3.6, 0)
  inboundForklift.add(inboundTag)
  addMover(makeForklift(true), [[-10.8, 19.6], [-10.8, 15.6], [-9.2, 15.6], [-9.2, 19.6]], 2.2, 'forklift')
  // 냉동 창고 안 지게차와 냉장 창고 작업자
  const coldForklift = addMover(makeForklift(true), [[22, -17], [27, -17], [27, -13.5], [22, -13.5]], 1.8, 'forklift')
  const coldTag = makeTag('지게차 #F-03', '#38bdf8', 320)
  coldTag.position.set(0, 3.6, 0)
  coldForklift.add(coldTag)
  addMover(makeWorker(), [[22, -6], [27, -6], [27, -4.5], [22, -4.5]], 1.0, 'worker')
  addMover(makeWorker(), [[-12, -13], [-3, -13], [-3, -12], [-12, -12]], 1.2, 'worker')
  addMover(makeWorker(), [[8, -5], [15, -5], [15, -4], [8, -4]], 1.1, 'worker')
  addMover(makeWorker(), [[-10, 10.5], [10, 10.5], [10, 9.5], [-10, 9.5]], 1.0, 'worker')

  // 이름표는 글자가 바뀔 때마다 새로 만든다
  function replaceTag(parent, oldTag, next) {
    if (oldTag) {
      parent.remove(oldTag)
      oldTag.material.map?.dispose()
      oldTag.material.dispose()
    }
    parent.add(next)
    return next
  }
  function setTruckTag(truck, name) {
    const tag = makeTag(`${truck.kind === 'in' ? '입고' : '출고'} ${name}`, truck.kind === 'in' ? '#22c55e' : '#f97316', 340)
    tag.position.set(0, 5.4, 0)
    truck.tag = replaceTag(truck.object, truck.tag, tag)
  }

  // 입고·출고 트럭. 후진으로 들어와 작업하고 앞으로 나간다
  const trucks = DOCK_BAYS.map((bay) => {
    const object = makeTruck(bay.stripe)
    const truck = { ...bay, object, t: reducedMotion ? 10 : bay.start, phase: '', z: TRUCK_PARK_Z, tag: null }
    setTruckTag(truck, bay.id)
    scene.add(object)
    return truck
  })
  const cycle = TRUCK_PHASES.reduce((sum, [, length]) => sum + length, 0)
  const dockSnapshot = () => trucks.map((truck) => ({ id: truck.id, kind: truck.kind, label: truck.label, phase: truck.phase }))

  const phaseEvent = {
    arriving: (truck) => ({
      tone: 'blue',
      title: `${truck.kind === 'in' ? '입고' : '출고'} 차량 ${truck.id} 도착`,
      detail: `(${truck.label})`,
    }),
    working: (truck) => ({
      tone: 'green',
      title: truck.kind === 'in' ? `${truck.id} 하차 시작` : `${truck.id} 상차 시작`,
      detail: `(${truck.label})`,
    }),
    leaving: (truck) => ({ tone: 'purple', title: `${truck.id} 출발`, detail: `(${truck.label})` }),
  }

  let live = false

  function updateTrucks(delta, announce) {
    if (live) {
      return
    }
    let changed = false
    trucks.forEach((truck) => {
      if (!reducedMotion) {
        truck.t = (truck.t + delta) % cycle
      }
      let rest = truck.t
      let phase = 'waiting'
      let progress = 0
      for (const [name, length] of TRUCK_PHASES) {
        if (rest < length) {
          phase = name
          progress = rest / length
          break
        }
        rest -= length
      }
      let z = TRUCK_PARK_Z
      if (phase === 'arriving') {
        z = TRUCK_FAR_Z + (TRUCK_PARK_Z - TRUCK_FAR_Z) * (1 - (1 - progress) ** 3)
      } else if (phase === 'leaving') {
        z = TRUCK_PARK_Z + (TRUCK_FAR_Z - TRUCK_PARK_Z) * progress ** 3
      }
      truck.z = z
      truck.object.position.set(truck.x, 0, z)
      truck.object.visible = phase !== 'waiting'
      if (phase !== truck.phase) {
        truck.phase = phase
        changed = true
        if (announce && phaseEvent[phase]) {
          onEvent?.(phaseEvent[phase](truck))
        }
      }
    })
    if (changed) {
      onDock?.(dockSnapshot())
    }
  }
  updateTrucks(0, false)

  // 서버 데이터가 있으면 트럭과 냉동·냉장 표시를 그 값으로 바꾼다. null이면 시연으로 돌아간다
  function setLive(data) {
    live = Boolean(data)
    if (!data) {
      trucks.forEach((truck) => setTruckTag(truck, truck.id))
      coldTags.forEach((cold) => {
        const tag = makeTag(`${cold.room.label} ${cold.room.temp}`, cold.room.color, 420)
        tag.scale.set(4.7, 0.9, 1)
        tag.position.copy(cold.tag.position)
        cold.tag.parent.add(tag)
        cold.tag.parent.remove(cold.tag)
        cold.tag = tag
      })
      onDock?.(dockSnapshot())
      return
    }
    const used = new Set()
    data.docks.forEach((dock) => {
      const truck = trucks.find((item) => item.id === dock.bay)
      used.add(truck.id)
      setTruckTag(truck, dock.id)
      truck.z = dock.phase === 'arriving' ? 44 : TRUCK_PARK_Z
      truck.object.position.set(truck.x, 0, truck.z)
      truck.object.visible = dock.phase !== 'waiting'
    })
    trucks.forEach((truck) => {
      if (!used.has(truck.id)) {
        truck.object.visible = false
      }
    })
    coldTags.forEach((cold) => {
      const percent = data.cold[cold.room.key]
      const text = percent === null ? `${cold.room.label} 위치 없음` : `${cold.room.label} 사용 ${percent}%`
      const tag = makeTag(text, cold.room.color, 420)
      tag.scale.set(4.7, 0.9, 1)
      tag.position.copy(cold.tag.position)
      cold.tag.parent.add(tag)
      cold.tag.parent.remove(cold.tag)
      cold.tag.material.map?.dispose()
      cold.tag.material.dispose()
      cold.tag = tag
    })
  }

  function resize() {
    const { clientWidth, clientHeight } = container
    if (clientWidth === 0 || clientHeight === 0) {
      return
    }
    renderer.setSize(clientWidth, clientHeight)
    camera.aspect = clientWidth / clientHeight
    camera.updateProjectionMatrix()
  }
  const observer = new ResizeObserver(resize)
  observer.observe(container)
  resize()

  const clock = new THREE.Clock()
  const point = new THREE.Vector3()
  const tangent = new THREE.Vector3()
  renderer.setAnimationLoop(() => {
    const delta = Math.min(clock.getDelta(), 0.05)
    const time = clock.elapsedTime
    if (!reducedMotion) {
      movers.forEach((mover) => {
        mover.u = (mover.u + (mover.speed * delta) / mover.length) % 1
      })
      conveyorBoxes.forEach((item) => {
        item.position.x += 1.1 * delta
        if (item.position.x > -6) {
          item.position.x = -27
        }
      })
    }
    movers.forEach((mover) => {
      mover.curve.getPointAt(mover.u, point)
      mover.curve.getTangentAt(mover.u, tangent)
      mover.object.position.set(point.x, mover.y, point.z)
      mover.object.rotation.y = Math.atan2(tangent.x, tangent.z)
      if (mover.kind === 'worker' && !reducedMotion) {
        const swing = Math.sin(time * 6 + mover.length) * 0.5
        mover.object.userData.legs[0].rotation.x = swing
        mover.object.userData.legs[1].rotation.x = -swing
      }
    })
    updateTrucks(delta, true)
    controls.update()
    renderer.render(scene, camera)
    onFrame?.([
      ...movers.map((mover) => ({ kind: mover.kind, x: mover.object.position.x, z: mover.object.position.z })),
      ...trucks
        .filter((truck) => truck.object.visible)
        .map((truck) => ({ kind: 'truck', x: truck.x, z: truck.z })),
    ])
  })

  function dispose() {
    renderer.setAnimationLoop(null)
    observer.disconnect()
    controls.dispose()
    scene.traverse((object) => {
      object.geometry?.dispose()
      const materials = Array.isArray(object.material) ? object.material : [object.material]
      materials.forEach((material) => {
        material?.map?.dispose()
        material?.dispose()
      })
    })
    renderer.dispose()
    renderer.domElement.remove()
  }

  return { dispose, setLive }
}

function buildHall(scene) {
  const width = HALL.x1 - HALL.x0
  const depth = HALL.z1 - HALL.z0
  const floor = new THREE.Mesh(
    new THREE.PlaneGeometry(width + 40, depth + 40),
    new THREE.MeshStandardMaterial({ color: 0x8c949d, roughness: 0.55 }),
  )
  floor.rotation.x = -Math.PI / 2
  floor.position.set(0, 0, (HALL.z0 + HALL.z1) / 2)
  floor.receiveShadow = true
  scene.add(floor)

  // 바닥 안전 구획선
  const lineColor = 0xe9b822
  const addLine = (x, z, w, d) => {
    const line = new THREE.Mesh(
      new THREE.PlaneGeometry(w, d),
      new THREE.MeshBasicMaterial({ color: lineColor }),
    )
    line.rotation.x = -Math.PI / 2
    line.position.set(x, 0.02, z)
    scene.add(line)
  }
  ;[-13, -5, 3].forEach((z) => {
    addLine(0, z + 2.3, width - 8, 0.16)
    addLine(0, z - 2.3, width - 8, 0.16)
  })
  addLine(0, 14, width - 8, 0.16)
  addLine(0, HALL.z1 - 1, width - 8, 0.16)

  // 뒤쪽과 오른쪽 벽
  const wallMaterial = new THREE.MeshStandardMaterial({ color: 0xaab4bf, roughness: 0.9 })
  const back = new THREE.Mesh(new THREE.PlaneGeometry(width + 40, 16), wallMaterial)
  back.position.set(0, 8, HALL.z0 - 1)
  back.receiveShadow = true
  scene.add(back)
  const right = new THREE.Mesh(new THREE.PlaneGeometry(depth + 40, 16), wallMaterial)
  right.rotation.y = -Math.PI / 2
  right.position.set(HALL.x1 + 1, 8, (HALL.z0 + HALL.z1) / 2)
  scene.add(right)

  // 뒷벽 창과 하역 도어
  const windowMaterial = new THREE.MeshBasicMaterial({ color: 0xeaf4ff })
  for (let x = -26; x <= 26; x += 6.5) {
    const window = new THREE.Mesh(new THREE.PlaneGeometry(4, 1.6), windowMaterial)
    window.position.set(x, 11.5, HALL.z0 - 0.95)
    scene.add(window)
  }
  const doorMaterial = new THREE.MeshStandardMaterial({ color: 0x59636e })
  ;[-22, 22].forEach((x) => {
    const door = new THREE.Mesh(new THREE.PlaneGeometry(5, 6), doorMaterial)
    door.position.set(x, 3, HALL.z0 - 0.9)
    scene.add(door)
  })
}

function buildRacks(scene) {
  const random = seededRandom(7)
  const rows = RACK_GROUPS.flatMap((group) => [
    { ...group, z: group.zc - BAY.d / 2 - 0.1, face: -1 },
    { ...group, z: group.zc + BAY.d / 2 + 0.1, face: 1 },
  ])
  const bayCount = rows.length * BAYS_PER_ROW
  const posts = new THREE.InstancedMesh(
    new THREE.BoxGeometry(0.12, BAY.h, 0.12),
    new THREE.MeshStandardMaterial({ color: 0x2a5db0, roughness: 0.6 }),
    bayCount * 4,
  )
  const beams = new THREE.InstancedMesh(
    new THREE.BoxGeometry(BAY.w, 0.14, 0.1),
    new THREE.MeshStandardMaterial({ color: 0xe8791f, roughness: 0.6 }),
    bayCount * BAY.levels.length * 2,
  )
  const loads = new THREE.InstancedMesh(
    new THREE.BoxGeometry(1, 1, 1),
    new THREE.MeshStandardMaterial({ color: 0xffffff, roughness: 0.85 }),
    bayCount * BAY.levels.length * 2,
  )
  const pallets = new THREE.InstancedMesh(
    new THREE.BoxGeometry(1.1, 0.1, BAY.d * 0.9),
    new THREE.MeshStandardMaterial({ color: 0x8a6a45 }),
    bayCount * BAY.levels.length * 2,
  )
  ;[posts, beams, loads, pallets].forEach((mesh) => {
    mesh.castShadow = true
    mesh.receiveShadow = true
    scene.add(mesh)
  })

  const dummy = new THREE.Object3D()
  const color = new THREE.Color()
  let postIndex = 0
  let beamIndex = 0
  let loadIndex = 0
  const place = (mesh, index) => {
    dummy.updateMatrix()
    mesh.setMatrixAt(index, dummy.matrix)
  }

  rows.forEach((row) => {
    for (let bay = 0; bay < BAYS_PER_ROW; bay += 1) {
      const x = (bay - (BAYS_PER_ROW - 1) / 2) * BAY.w
      dummy.rotation.set(0, 0, 0)
      dummy.scale.set(1, 1, 1)
      ;[-1, 1].forEach((sx) =>
        [-1, 1].forEach((sz) => {
          dummy.position.set(x + (sx * BAY.w) / 2, BAY.h / 2, row.z + (sz * BAY.d) / 2)
          place(posts, postIndex)
          postIndex += 1
        }),
      )
      BAY.levels.forEach((level) => {
        ;[-1, 1].forEach((sz) => {
          dummy.position.set(x, level, row.z + (sz * BAY.d) / 2)
          place(beams, beamIndex)
          beamIndex += 1
        })
        ;[-0.65, 0.65].forEach((offset) => {
          if (random() < 0.12) {
            dummy.scale.set(0, 0, 0)
            dummy.position.set(x, -10, row.z)
          } else {
            const w = 0.9 + random() * 0.3
            const h = 0.7 + random() * 0.7
            dummy.scale.set(w, h, BAY.d * 0.8)
            dummy.position.set(x + offset, level + 0.17 + h / 2, row.z)
          }
          place(loads, loadIndex)
          color.setHex(CARTON_COLORS[Math.floor(random() * CARTON_COLORS.length)])
          loads.setColorAt(loadIndex, color)
          dummy.scale.set(1, 1, 1)
          dummy.position.set(x + offset, level + 0.12, row.z)
          place(pallets, loadIndex)
          loadIndex += 1
        })
      })
    }
  })
  ;[posts, beams, loads, pallets].forEach((mesh) => {
    mesh.instanceMatrix.needsUpdate = true
  })
  if (loads.instanceColor) {
    loads.instanceColor.needsUpdate = true
  }

  // 랙 번호 표지
  RACK_GROUPS.forEach((group) => {
    for (let index = 0; index < 4; index += 1) {
      const sign = makeSign(`${group.code}-0${index + 1}`)
      sign.position.set((index - 1.5) * 8.4, BAY.levels[2] + 0.4, group.zc + BAY.d + 0.6)
      scene.add(sign)
    }
  })
}

function buildConveyor(scene) {
  const group = new THREE.Group()
  group.position.set(0, 0, 13)
  group.add(box(20, 0.25, 1.4, 0x2f353d, -17, 0.85, 0))
  group.add(box(20, 0.35, 0.12, 0x2563eb, -17, 1.0, 0.72))
  group.add(box(20, 0.35, 0.12, 0x2563eb, -17, 1.0, -0.72))
  for (let x = -26; x <= -8; x += 3) {
    group.add(box(0.12, 0.85, 1.3, 0x59636e, x, 0.42, 0))
  }
  scene.add(group)

  const items = []
  for (let index = 0; index < 6; index += 1) {
    const item = carton(0.8, 0.6, 0.8)
    item.position.set(-27 + index * 3.4, 1.3, 13)
    scene.add(item)
    items.push(item)
  }

  // 작업대와 서 있는 작업자
  const desk = new THREE.Group()
  desk.position.set(-4, 0, 13)
  desk.add(box(2.4, 0.1, 1.1, 0xdfe4ea, 0, 1.0, 0))
  desk.add(box(0.1, 1.0, 1.0, 0x59636e, -1.1, 0.5, 0))
  desk.add(box(0.1, 1.0, 1.0, 0x59636e, 1.1, 0.5, 0))
  desk.add(box(0.7, 0.45, 0.06, 0x111827, -0.4, 1.4, -0.2))
  desk.add(box(0.7, 0.45, 0.06, 0x111827, 0.5, 1.4, -0.2))
  const worker = makeWorker()
  worker.position.set(0, 0, 1.2)
  worker.rotation.y = Math.PI
  desk.add(worker)
  scene.add(desk)
  return items
}

// 바닥에 쌓인 상자 더미
function buildClutter(scene) {
  const random = seededRandom(21)
  const spots = [
    [-27, -2], [-27, 4], [26, 12], [27, 16], [22, 17], [-26, 18], [14, 19],
  ]
  spots.forEach(([x, z]) => {
    const columns = 2 + Math.floor(random() * 2)
    for (let column = 0; column < columns; column += 1) {
      const stack = 1 + Math.floor(random() * 3)
      for (let level = 0; level < stack; level += 1) {
        const item = carton(1 + random() * 0.4, 0.8, 1 + random() * 0.3)
        item.position.set(x + column * 1.2, 0.4 + level * 0.8, z + random() * 0.3)
        item.rotation.y = (random() - 0.5) * 0.3
        scene.add(item)
      }
    }
    const pallet = box(2.6, 0.12, 1.3, 0x8a6a45, x + 0.6, 0.06, z)
    scene.add(pallet)
  })
}
