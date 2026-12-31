// 메인 3D 화면의 재질, 장비 모델, 이름표
import * as THREE from 'three'
import { RoundedBoxGeometry } from 'three/addons/geometries/RoundedBoxGeometry.js'
import { mergeGeometries } from 'three/addons/utils/BufferGeometryUtils.js'

export const CARTON_COLORS = [0xd9b07a, 0xcb9f68, 0xe2bd8c, 0xc79a62, 0xb98a55]
const FONT = "'Pretendard', 'Noto Sans KR', 'Malgun Gothic', system-ui, sans-serif"

export function seededRandom(seed) {
  let state = seed
  return () => {
    state = (state * 1664525 + 1013904223) % 4294967296
    return state / 4294967296
  }
}

function paint(width, height, draw) {
  const canvas = document.createElement('canvas')
  canvas.width = width
  canvas.height = height
  draw(canvas.getContext('2d'), width, height)
  const texture = new THREE.CanvasTexture(canvas)
  texture.colorSpace = THREE.SRGBColorSpace
  texture.anisotropy = 8
  return texture
}

function speckle(context, width, height, count, tones) {
  const random = seededRandom(count)
  for (let index = 0; index < count; index += 1) {
    context.fillStyle = tones[index % tones.length]
    const size = 0.6 + random() * 2.2
    context.fillRect(random() * width, random() * height, size, size)
  }
}

// 상자 테이프와 라벨, 바닥 질감, 셔터 골
const TEXTURES = {
  carton: () =>
    paint(128, 128, (context) => {
      context.fillStyle = '#ffffff'
      context.fillRect(0, 0, 128, 128)
      speckle(context, 128, 128, 420, ['rgb(120 80 40 / 10%)', 'rgb(255 255 255 / 60%)'])
      context.fillStyle = 'rgb(150 105 55 / 42%)'
      context.fillRect(55, 0, 18, 128)
      context.fillStyle = 'rgb(90 60 30 / 35%)'
      context.fillRect(0, 63, 128, 2)
      context.fillStyle = '#fdfdfb'
      context.fillRect(82, 78, 34, 26)
      context.fillStyle = '#3b3f46'
      ;[0, 4, 6, 11, 15, 17, 22].forEach((x) => context.fillRect(86 + x, 83, 2, 11))
      context.strokeStyle = 'rgb(90 60 30 / 55%)'
      context.lineWidth = 3
      context.strokeRect(1, 1, 126, 126)
    }),
  concrete: () =>
    paint(512, 512, (context) => {
      context.fillStyle = '#939ca6'
      context.fillRect(0, 0, 512, 512)
      speckle(context, 512, 512, 5200, ['rgb(255 255 255 / 7%)', 'rgb(30 40 55 / 7%)', 'rgb(200 210 220 / 9%)'])
      context.strokeStyle = 'rgb(50 62 78 / 26%)'
      context.lineWidth = 2
      context.strokeRect(0, 0, 512, 512)
    }),
  asphalt: () =>
    paint(512, 512, (context) => {
      context.fillStyle = '#737e8b'
      context.fillRect(0, 0, 512, 512)
      speckle(context, 512, 512, 9000, ['rgb(255 255 255 / 6%)', 'rgb(0 0 0 / 14%)', 'rgb(160 170 185 / 8%)'])
    }),
  shutter: () =>
    paint(64, 256, (context) => {
      for (let y = 0; y < 256; y += 16) {
        const shade = context.createLinearGradient(0, y, 0, y + 16)
        shade.addColorStop(0, '#d9dfe7')
        shade.addColorStop(0.75, '#a9b3c0')
        shade.addColorStop(1, '#6d7887')
        context.fillStyle = shade
        context.fillRect(0, y, 64, 16)
      }
    }),
  wall: () =>
    paint(256, 256, (context) => {
      context.fillStyle = '#c3cbd5'
      context.fillRect(0, 0, 256, 256)
      for (let x = 0; x < 256; x += 32) {
        context.fillStyle = 'rgb(60 75 95 / 16%)'
        context.fillRect(x, 0, 3, 256)
        context.fillStyle = 'rgb(255 255 255 / 22%)'
        context.fillRect(x + 3, 0, 2, 256)
      }
    }),
  hazard: () =>
    paint(64, 64, (context) => {
      context.fillStyle = '#f2b90c'
      context.fillRect(0, 0, 64, 64)
      context.fillStyle = '#20242a'
      for (let x = -64; x < 64; x += 32) {
        context.beginPath()
        context.moveTo(x, 64)
        context.lineTo(x + 16, 64)
        context.lineTo(x + 80, 0)
        context.lineTo(x + 64, 0)
        context.fill()
      }
    }),
  belt: () =>
    paint(64, 64, (context) => {
      context.fillStyle = '#2b3037'
      context.fillRect(0, 0, 64, 64)
      context.fillStyle = '#4b525c'
      context.fillRect(0, 0, 6, 64)
      context.fillStyle = '#1b1f24'
      context.fillRect(6, 0, 3, 64)
    }),
}

// 같은 재질과 도형을 한 번만 만들어 나눠 쓴다
export function createKit() {
  const materials = new Map()
  const geometries = new Map()
  const textures = new Map()
  const remember = (store, key, make) => {
    if (!store.has(key)) {
      store.set(key, make())
    }
    return store.get(key)
  }

  function texture(name, repeatX = 1, repeatY = 1) {
    return remember(textures, `${name}:${repeatX}:${repeatY}`, () => {
      const map = TEXTURES[name]()
      map.wrapS = THREE.RepeatWrapping
      map.wrapT = THREE.RepeatWrapping
      map.repeat.set(repeatX, repeatY)
      return map
    })
  }

  function material(color, options = {}) {
    const { map, ...rest } = options
    return remember(materials, JSON.stringify([color, rest, map?.uuid]), () => new THREE.MeshStandardMaterial({ color, roughness: 0.62, map: map ?? null, ...rest }))
  }

  const painted = (shiny) => material(0xffffff, { vertexColors: true, metalness: shiny ? 0.5 : 0.04, roughness: shiny ? 0.36 : 0.5 })
  // 넓은 바닥과 벽에 쓰는 반사 없는 재질. 화면을 많이 덮어 계산을 줄인다
  const matte = (map) =>
    remember(materials, `matte:${map.uuid}`, () => {
      const look = new THREE.MeshLambertMaterial({ map })
      look.color.setScalar(1.18)
      return look
    })
  const metal = (color) => material(color, { metalness: 0.55, roughness: 0.38 })
  const glass = () => material(0x14202f, { metalness: 0.4, roughness: 0.12 })
  const lamp = (color) => material(color, { emissive: color, emissiveIntensity: 0.9 })

  function mesh(geometry, look, x, y, z) {
    const item = new THREE.Mesh(geometry, typeof look === 'number' ? material(look) : look)
    item.position.set(x, y, z)
    return item
  }

  function box(width, height, depth, look, x = 0, y = 0, z = 0, radius = 0.05) {
    // 얇은 부품은 멀리서 둥근 모서리가 보이지 않아 단순한 상자로 만든다
    const thin = Math.min(width, height, depth) < 0.16
    const round = thin ? 0 : Math.min(radius, width / 2.1, height / 2.1, depth / 2.1)
    const geometry = remember(geometries, `b${width},${height},${depth},${round}`, () =>
      round < 0.015 ? new THREE.BoxGeometry(width, height, depth).toNonIndexed() : new RoundedBoxGeometry(width, height, depth, 1, round),
    )
    return mesh(geometry, look, x, y, z)
  }

  // axis는 원통이 누운 방향
  function tube(radius, length, look, x, y, z, axis = 'y') {
    const geometry = remember(geometries, `c${radius},${length}`, () => new THREE.CylinderGeometry(radius, radius, length, radius < 0.15 ? 8 : 12).toNonIndexed())
    const item = mesh(geometry, look, x, y, z)
    if (axis === 'x') {
      item.rotation.z = Math.PI / 2
    } else if (axis === 'z') {
      item.rotation.x = Math.PI / 2
    }
    return item
  }

  function ball(radius, look, x, y, z, half = false) {
    const geometry = remember(geometries, `s${radius},${half}`, () =>
      new THREE.SphereGeometry(radius, 12, 8, 0, Math.PI * 2, 0, half ? Math.PI / 2 : Math.PI).toNonIndexed(),
    )
    return mesh(geometry, look, x, y, z)
  }

  // 옆모습을 폭만큼 밀어낸 모양. profile은 [z, y] 점 목록
  function extrude(profile, width, look, x = 0, y = 0, z = 0) {
    const shape = new THREE.Shape(profile.map(([depth, height]) => new THREE.Vector2(-depth, height)))
    const geometry = new THREE.ExtrudeGeometry(shape, { depth: width - 0.12, bevelEnabled: true, bevelSize: 0.06, bevelThickness: 0.06, bevelSegments: 2 })
    geometry.translate(0, 0, -(width - 0.12) / 2)
    geometry.rotateY(Math.PI / 2)
    return mesh(geometry.index ? geometry.toNonIndexed() : geometry, look, x, y, z)
  }

  // 함께 움직이는 부품을 재질별로 합쳐 그리는 횟수를 줄인다
  function bake(items) {
    const group = new THREE.Group()
    const byMaterial = new Map()
    items.forEach((item) => {
      item.updateMatrix()
      const geometry = item.geometry.clone().applyMatrix4(item.matrix)
      const { material: own } = item
      const plain = !own.map && !own.transparent && own.emissive.getHex() === 0
      const look = plain ? painted(own.metalness > 0.3) : own
      if (plain) {
        // 색을 꼭짓점에 담아 여러 색 부품을 한 번에 그린다
        const colors = new Float32Array(geometry.attributes.position.count * 3)
        for (let index = 0; index < colors.length; index += 3) {
          own.color.toArray(colors, index)
        }
        geometry.setAttribute('color', new THREE.BufferAttribute(colors, 3))
      }
      byMaterial.set(look, [...(byMaterial.get(look) ?? []), geometry])
    })
    byMaterial.forEach((parts, look) => {
      const geometry = mergeGeometries(parts)
      parts.forEach((part) => part.dispose())
      const item = mesh(geometry, look, 0, 0, 0)
      group.add(item)
    })
    return group
  }

  function dispose() {
    ;[materials, geometries, textures].forEach((store) => store.forEach((item) => item.dispose()))
  }

  return { texture, material, matte, metal, glass, lamp, box, tube, ball, extrude, bake, dispose }
}

// 팔레트 위 상자 묶음. 원점은 팔레트 바닥
export function makeLoad(kit, seed) {
  const random = seededRandom(seed * 977 + 13)
  const tone = () => kit.material(CARTON_COLORS[Math.floor(random() * CARTON_COLORS.length)], { map: kit.texture('carton'), roughness: 0.85 })
  const wood = kit.material(0xa9814f, { roughness: 0.9 })
  const parts = [
    kit.box(1, 0.03, 1, wood, 0, 0.105, 0, 0),
    ...[-0.42, 0, 0.42].map((x) => kit.box(0.1, 0.09, 1, wood, x, 0.045, 0, 0)),
  ]
  const kind = seed % 3
  if (kind === 0) {
    parts.push(kit.box(0.94, 0.78, 0.94, tone(), 0, 0.51, 0, 0.03))
  } else if (kind === 1) {
    ;[-0.235, 0.235].forEach((x) =>
      [-0.235, 0.235].forEach((z) =>
        [0.31, 0.7].forEach((y) => parts.push(kit.box(0.45, 0.37, 0.45, tone(), x, y, z, 0.02))),
      ),
    )
  } else {
    ;[0.31, 0.7].forEach((y) => [-0.235, 0.235].forEach((x) => parts.push(kit.box(0.45, 0.37, 0.93, tone(), x, y, 0, 0.02))))
  }
  return kit.bake(parts)
}

// 모델의 앞쪽은 +z
export function makeForklift(kit) {
  const yellow = kit.material(0xf5b70a, { roughness: 0.34, metalness: 0.1 })
  const dark = kit.material(0x2b3038, { roughness: 0.55 })
  const steel = kit.metal(0x59626d)
  const tire = kit.material(0x17191d, { roughness: 0.95 })
  const wheels = [-0.6, 0.6].flatMap((x) => [
    kit.tube(0.36, 0.26, tire, x, 0.36, 0.62, 'x'),
    kit.tube(0.2, 0.28, steel, x, 0.36, 0.62, 'x'),
    kit.tube(0.3, 0.24, tire, x, 0.3, -0.85, 'x'),
    kit.tube(0.16, 0.26, steel, x, 0.3, -0.85, 'x'),
  ])
  const posts = [-0.52, 0.52].flatMap((x) => [
    kit.box(0.07, 1.36, 0.07, dark, x, 1.78, -0.72, 0.02),
    kit.box(0.07, 1.36, 0.07, dark, x, 1.78, 0.62, 0.02),
  ])
  const roof = [-0.42, -0.14, 0.14, 0.42].map((x) => kit.box(0.07, 0.05, 1.42, dark, x, 2.47, -0.05, 0.02))
  const body = kit.bake([
    kit.extrude([[-1.25, 0.3], [-1.32, 0.75], [-1.1, 1.18], [-0.35, 1.18], [-0.2, 0.85], [0.35, 0.72], [0.55, 1.08], [0.85, 1.08], [0.9, 0.32]], 1.14, yellow),
    kit.box(1.16, 0.34, 0.5, dark, 0, 0.5, -1.05, 0.08),
    kit.box(0.62, 0.14, 0.55, dark, 0, 1.24, -0.42, 0.06),
    kit.box(0.6, 0.6, 0.12, dark, 0, 1.52, -0.72, 0.06),
    kit.tube(0.03, 0.42, dark, 0, 1.22, 0.5, 'y'),
    kit.box(1.16, 0.06, 0.08, dark, 0, 2.47, 0.62, 0.02),
    kit.box(1.16, 0.06, 0.08, dark, 0, 2.47, -0.72, 0.02),
    kit.box(0.14, 0.1, 0.06, kit.lamp(0xfff3c4), -0.42, 1.95, 0.68, 0.02),
    kit.box(0.14, 0.1, 0.06, kit.lamp(0xfff3c4), 0.42, 1.95, 0.68, 0.02),
    kit.tube(0.07, 0.12, kit.lamp(0xff8a1f), 0, 2.56, -0.5),
    ...posts,
    ...roof,
    ...wheels,
    // 운전자
    kit.box(0.42, 0.56, 0.28, kit.material(0x2563eb), 0, 1.6, -0.42, 0.1),
    kit.box(0.44, 0.09, 0.3, kit.material(0xe8ff5a), 0, 1.6, -0.42, 0.04),
    kit.box(0.11, 0.1, 0.5, kit.material(0x2563eb), -0.22, 1.62, -0.12, 0.05),
    kit.box(0.11, 0.1, 0.5, kit.material(0x2563eb), 0.22, 1.62, -0.12, 0.05),
    kit.ball(0.15, kit.material(0xe0b48f), 0, 2.03, -0.42),
    kit.ball(0.18, kit.material(0xffffff), 0, 2.06, -0.42, true),
  ])
  const outer = kit.bake([
    ...[-0.4, 0.4].map((x) => kit.box(0.1, 2.4, 0.14, steel, x, 1.32, 1.0, 0.02)),
    kit.box(0.9, 0.1, 0.1, steel, 0, 2.46, 0.98, 0.02),
  ])
  const inner = kit.bake([
    ...[-0.3, 0.3].map((x) => kit.box(0.08, 2.3, 0.1, dark, x, 1.32, 1.04, 0.02)),
    kit.box(0.68, 0.08, 0.08, dark, 0, 2.43, 1.04, 0.02),
  ])
  const carriage = kit.bake([
    kit.box(1.02, 0.1, 0.08, dark, 0, 0.12, 1.14, 0.02),
    kit.box(1.02, 0.08, 0.06, dark, 0, 0.52, 1.14, 0.02),
    kit.box(1.02, 0.06, 0.05, dark, 0, 0.98, 1.14, 0.02),
    ...[-0.45, -0.15, 0.15, 0.45].map((x) => kit.box(0.05, 0.92, 0.05, dark, x, 0.52, 1.14, 0.02)),
    ...[-0.27, 0.27].map((x) => kit.box(0.14, 0.06, 1.44, steel, x, 0.035, 1.88, 0.02)),
  ])
  const group = new THREE.Group()
  group.add(body, outer, inner, carriage)
  group.userData.pose = (vehicle) => {
    carriage.position.y = vehicle.lift
    inner.position.y = Math.max(0, vehicle.lift - 1.35)
  }
  return group
}

export function makeAgv(kit) {
  const white = kit.material(0xf3f6fa, { roughness: 0.3 })
  const group = kit.bake([
    kit.box(1.26, 0.24, 1.72, white, 0, 0.26, 0, 0.1),
    kit.box(1.3, 0.08, 1.76, kit.material(0x2563eb, { roughness: 0.3 }), 0, 0.16, 0, 0.03),
    ...[-0.86, 0.86].map((z) => kit.box(0.9, 0.05, 0.05, kit.lamp(0x38bdf8), 0, 0.28, z, 0.02)),
    ...[-0.5, 0.5].flatMap((x) => [-0.6, 0.6].map((z) => kit.tube(0.14, 0.12, kit.material(0x17191d), x, 0.14, z, 'x'))),
    kit.tube(0.1, 0.08, kit.material(0x111827), 0.45, 0.42, 0.7),
  ])
  const deck = kit.bake([
    kit.box(1.14, 0.06, 1.24, kit.metal(0x8995a3), 0, -0.04, 0, 0.02),
    ...[-0.45, -0.15, 0.15, 0.45].map((z) => kit.tube(0.035, 1.06, kit.metal(0xcfd6de), 0, -0.03, z, 'x')),
  ])
  const legs = kit.bake([-0.4, 0.4].map((z) => kit.box(0.7, 1, 0.08, kit.metal(0x4d5763), 0, -0.5, z, 0.01)))
  group.add(deck, legs)
  group.userData.pose = (vehicle) => {
    deck.position.y = vehicle.lift
    legs.position.y = vehicle.lift - 0.05
    legs.scale.y = Math.max(0.05, vehicle.lift - 0.42)
  }
  return group
}

export function makeWorker(kit) {
  const skin = kit.material(0xe0b48f)
  const vest = kit.material(0xc8f03c, { roughness: 0.7 })
  const pants = kit.material(0x27364d)
  const limb = (x, y, parts) => {
    const pivot = kit.bake(parts)
    pivot.position.set(x, y, 0)
    return pivot
  }
  const legs = [-0.12, 0.12].map((x) =>
    limb(x, 0.82, [kit.box(0.17, 0.78, 0.2, pants, 0, -0.38, 0, 0.07), kit.box(0.17, 0.12, 0.3, 0x1c1f24, 0, -0.75, 0.05, 0.05)]),
  )
  const arms = [-0.32, 0.32].map((x) =>
    limb(x, 1.4, [kit.box(0.13, 0.52, 0.15, kit.material(0x3f5f8a), 0, -0.24, 0, 0.06), kit.ball(0.07, skin, 0, -0.54, 0)]),
  )
  const group = kit.bake([
    kit.box(0.5, 0.64, 0.28, vest, 0, 1.14, 0, 0.1),
    kit.box(0.515, 0.07, 0.295, 0xf8fafc, 0, 1.02, 0, 0.02),
    kit.box(0.515, 0.07, 0.295, 0xf8fafc, 0, 1.2, 0, 0.02),
    kit.ball(0.15, skin, 0, 1.63, 0),
    kit.ball(0.18, kit.material(0xffc928, { roughness: 0.3 }), 0, 1.66, 0, true),
    kit.tube(0.2, 0.025, kit.material(0xffc928, { roughness: 0.3 }), 0, 1.665, 0.03),
  ])
  group.add(...legs, ...arms)
  group.userData.pose = (vehicle, time, pushing = false) => {
    const swing = vehicle?.moving ? Math.sin(time * 7) * 0.5 : 0
    legs[0].rotation.x = swing
    legs[1].rotation.x = -swing
    // 상자를 들거나 수레를 밀 때는 두 팔을 앞으로 뻗는다
    if (pushing || vehicle?.cargo || vehicle?.grip) {
      arms.forEach((arm) => {
        arm.rotation.x = pushing ? -0.75 : -1.15
      })
      return
    }
    arms[0].rotation.x = vehicle ? -swing : -1.1 + Math.sin(time * 2.4) * 0.12
    arms[1].rotation.x = vehicle ? swing : -1.1 + Math.sin(time * 2.4 + 1) * 0.12
  }
  return group
}

// 앞쪽(운전석)은 +z, 짐칸 뒷문은 -z. 짐칸 안은 비어 있다
export function makeTruck(kit, stripe) {
  const white = kit.material(0xf4f6f9, { roughness: 0.36 })
  const panel = kit.material(0xe4e8ee, { roughness: 0.5 })
  const dark = kit.material(0x2a2f37, { roughness: 0.6 })
  const accent = kit.material(stripe, { roughness: 0.4 })
  const tire = kit.material(0x15171a, { roughness: 0.95 })
  const wheel = (x, z) => [
    kit.tube(0.5, 0.34, tire, x, 0.5, z, 'x'),
    kit.tube(0.27, 0.37, kit.metal(0xc4ccd6), x, 0.5, z, 'x'),
  ]
  const cab = [[2.95, 0.55], [2.95, 1.05], [2.95, 3.15], [3.35, 3.3], [4.55, 3.2], [5.1, 1.95], [5.3, 1.7], [5.3, 0.55]]
  return kit.bake([
    // 짐칸 벽과 지붕
    kit.box(2.6, 0.12, 8.3, dark, 0, 0.97, -1.45, 0.01),
    kit.box(0.1, 3.0, 8.3, white, -1.3, 2.5, -1.45, 0.03),
    kit.box(0.1, 3.0, 8.3, white, 1.3, 2.5, -1.45, 0.03),
    kit.box(2.7, 0.1, 8.3, white, 0, 4.0, -1.45, 0.03),
    kit.box(2.6, 3.0, 0.1, white, 0, 2.5, 2.65, 0.03),
    ...[-1.36, 1.36].flatMap((x) => [
      kit.box(0.02, 0.5, 8.1, accent, x, 1.75, -1.45, 0),
      kit.box(0.02, 0.12, 8.1, accent, x, 1.3, -1.45, 0),
      ...[-4.4, -2.4, -0.4, 1.6].map((z) => kit.box(0.03, 2.8, 0.05, panel, x * 0.996, 2.5, z, 0)),
      kit.box(0.08, 0.5, 4.2, dark, x * 0.94, 0.62, -0.6, 0.03),
      kit.box(0.1, 0.16, 0.05, kit.lamp(0xef4444), x * 0.92, 0.85, -5.6, 0.01),
    ]),
    // 뒷문 틀
    kit.box(2.7, 0.14, 0.12, dark, 0, 3.98, -5.58, 0.02),
    ...[-1.31, 1.31].map((x) => kit.box(0.1, 3.0, 0.1, dark, x, 2.5, -5.58, 0.02)),
    // 차대와 바퀴
    kit.box(1.1, 0.3, 10.2, dark, 0, 0.72, -0.2, 0.05),
    ...[-1.12, 1.12].flatMap((x) => [...wheel(x, -4.5), ...wheel(x, -3.35), ...wheel(x, 4.1)]),
    // 운전석
    kit.extrude(cab, 2.46, white),
    kit.box(2.16, 1.18, 0.06, kit.glass(), 0, 2.58, 4.86, 0.02).rotateX(-0.42),
    ...[-1.235, 1.235].map((x) => kit.box(0.05, 0.8, 1.0, kit.glass(), x, 2.55, 4.05, 0.02)),
    kit.box(2.48, 0.32, 0.12, dark, 0, 0.75, 5.36, 0.05),
    kit.box(1.5, 0.42, 0.05, dark, 0, 1.32, 5.36, 0.03),
    ...[-0.98, 0.98].map((x) => kit.box(0.36, 0.2, 0.06, kit.lamp(0xfff6d8), x, 1.22, 5.36, 0.03)),
    ...[-1.42, 1.42].map((x) => kit.box(0.1, 0.55, 0.2, dark, x, 2.5, 4.75, 0.04)),
    kit.extrude([[2.95, 3.3], [2.95, 4.0], [3.3, 4.0], [4.4, 3.3]], 2.1, accent),
  ])
}

// ---- 이름표 ----
// 화면 픽셀 크기로 그려 확대나 축소 없이 그대로 보인다. 자리는 장면의 anchor를 따라간다
function makeLabel(anchor, { width, height, priority }, order, draw) {
  const sprite = new THREE.Sprite(new THREE.SpriteMaterial({ depthTest: false, depthWrite: false, fog: false, toneMapped: false }))
  sprite.center.set(0, 0)
  sprite.renderOrder = order
  const canvas = document.createElement('canvas')
  const tag = { anchor, priority, width, height }
  // ratio는 화면 배율. 배율이 바뀌면 다시 그린다
  tag.redraw = (ratio) => {
    canvas.width = Math.round(width * ratio)
    canvas.height = Math.round(height * ratio)
    const context = canvas.getContext('2d')
    context.scale(canvas.width / width, canvas.height / height)
    draw(context)
    sprite.material.map?.dispose()
    const map = new THREE.CanvasTexture(canvas)
    map.colorSpace = THREE.SRGBColorSpace
    map.generateMipmaps = false
    map.minFilter = THREE.LinearFilter
    sprite.material.map = map
    sprite.material.needsUpdate = true
    tag.pixels = [canvas.width, canvas.height]
  }
  sprite.userData.tag = tag
  return sprite
}

export function makeTag(anchor, { title, sub = '', color, large = false, priority = 1 }) {
  const size = large ? 13 : 11
  const small = 10
  const probe = document.createElement('canvas').getContext('2d')
  const titleFont = `700 ${size}px ${FONT}`
  const subFont = `500 ${small}px ${FONT}`
  probe.font = titleFont
  const titleWidth = probe.measureText(title).width
  probe.font = subFont
  const subWidth = sub ? probe.measureText(sub).width : 0
  const width = Math.ceil(Math.max(titleWidth + 11, subWidth) + 15)
  const height = sub ? size + small + 13 : size + 10
  return makeLabel(anchor, { width, height, priority }, 20, (context) => {
    context.beginPath()
    context.roundRect(0.75, 0.75, width - 1.5, height - 1.5, 6)
    context.fillStyle = 'rgb(16 27 46 / 93%)'
    context.fill()
    context.lineWidth = 1.2
    context.strokeStyle = color
    context.stroke()
    const middle = sub ? size / 2 + 5 : height / 2
    context.fillStyle = color
    context.beginPath()
    context.arc(11, middle, 3, 0, Math.PI * 2)
    context.fill()
    context.textBaseline = 'middle'
    context.fillStyle = '#ffffff'
    context.font = titleFont
    context.fillText(title, 18, middle + 1)
    if (sub) {
      context.fillStyle = '#c3d2e6'
      context.font = subFont
      context.fillText(sub, 8, size + small / 2 + 9)
    }
  })
}

export function disposeTag(sprite) {
  sprite.removeFromParent()
  sprite.material.map?.dispose()
  sprite.material.dispose()
}

// 동선 위의 동그란 번호표
export function makeBadge(anchor, text, color, filled, priority) {
  return makeLabel(anchor, { width: 18, height: 18, priority }, 18, (context) => {
    context.beginPath()
    context.arc(9, 9, 7.7, 0, Math.PI * 2)
    context.fillStyle = filled ? color : '#ffffff'
    context.fill()
    context.lineWidth = 1.5
    context.strokeStyle = filled ? '#ffffff' : color
    context.stroke()
    context.fillStyle = filled ? '#ffffff' : '#0f1e2b'
    context.font = `800 10px ${FONT}`
    context.textAlign = 'center'
    context.textBaseline = 'middle'
    context.fillText(text, 9, 9.6)
  })
}

// 고른 대상 위에 뜨는 핀
export function makePin() {
  return makeLabel(null, { width: 30, height: 40, priority: 0 }, 22, (context) => {
    context.scale(30 / 96, 40 / 128)
    context.beginPath()
    context.moveTo(48, 122)
    context.bezierCurveTo(40, 92, 8, 78, 8, 46)
    context.arc(48, 46, 40, Math.PI, 0)
    context.bezierCurveTo(88, 78, 56, 92, 48, 122)
    context.fillStyle = '#2563eb'
    context.fill()
    context.lineWidth = 6
    context.strokeStyle = '#ffffff'
    context.stroke()
    context.beginPath()
    context.arc(48, 46, 15, 0, Math.PI * 2)
    context.fillStyle = '#ffffff'
    context.fill()
  })
}

// 랙과 도크의 흰 번호판
export function makeSign(text, width = 3.8) {
  const map = paint(320, 140, (context) => {
    context.fillStyle = '#ffffff'
    context.beginPath()
    context.roundRect(4, 4, 312, 132, 14)
    context.fill()
    context.strokeStyle = '#1e3a5f'
    context.lineWidth = 8
    context.stroke()
    context.fillStyle = '#0f172a'
    context.font = `800 100px ${FONT}`
    context.textAlign = 'center'
    context.textBaseline = 'middle'
    // 긴 글자는 판 너비에 맞춰 줄인다
    const size = Math.min(100, Math.floor((100 * 288) / context.measureText(text).width))
    context.font = `800 ${size}px ${FONT}`
    context.fillText(text, 160, 76)
  })
  const sprite = new THREE.Sprite(new THREE.SpriteMaterial({ map, toneMapped: false }))
  sprite.scale.set(width, width * 0.44, 1)
  return sprite
}

// 바닥에 칠한 글자
export function makeFloorText(text, width, color) {
  const map = paint(512, 128, (context) => {
    context.fillStyle = color
    context.font = `800 84px ${FONT}`
    context.textAlign = 'center'
    context.textBaseline = 'middle'
    context.fillText(text, 256, 68)
  })
  const mesh = new THREE.Mesh(new THREE.PlaneGeometry(width, width / 4), new THREE.MeshBasicMaterial({ map, transparent: true, depthWrite: false }))
  mesh.rotation.x = -Math.PI / 2
  return mesh
}

// 작업 경로를 바닥 위에 빛나는 띠로 그린다
export function makeRoute(path, color, shift) {
  // 같은 통로를 쓰는 입고·출고 경로의 겹침 방지
  const points = path.map((point) => ({ ...point, x: point.x + shift, z: point.z + shift }))
  const map = paint(32, 128, (context) => {
    const glow = context.createLinearGradient(0, 128, 0, 0)
    glow.addColorStop(0, 'rgb(255 255 255 / 60%)')
    glow.addColorStop(0.55, 'rgb(255 255 255 / 80%)')
    glow.addColorStop(0.72, '#ffffff')
    glow.addColorStop(0.8, 'rgb(255 255 255 / 60%)')
    context.fillStyle = glow
    context.fillRect(0, 0, 32, 128)
  })
  map.wrapT = THREE.RepeatWrapping
  const ribbon = (width, height, options) => {
    const positions = []
    const uvs = []
    const index = []
    points.forEach((point, order) => {
      const before = points[Math.max(0, order - 1)]
      const after = points[Math.min(points.length - 1, order + 1)]
      const length = Math.hypot(after.x - before.x, after.z - before.z) || 1
      const sideX = ((after.z - before.z) / length) * (width / 2)
      const sideZ = (-(after.x - before.x) / length) * (width / 2)
      positions.push(point.x + sideX, height, point.z + sideZ, point.x - sideX, height, point.z - sideZ)
      uvs.push(0, point.at / 4, 1, point.at / 4)
      if (order > 0) {
        const base = order * 2
        index.push(base - 2, base - 1, base, base - 1, base + 1, base)
      }
    })
    const geometry = new THREE.BufferGeometry()
    geometry.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3))
    geometry.setAttribute('uv', new THREE.Float32BufferAttribute(uvs, 2))
    geometry.setIndex(index)
    const material = new THREE.MeshBasicMaterial({
      color,
      transparent: true,
      depthWrite: false,
      side: THREE.DoubleSide,
      toneMapped: false,
      ...options,
    })
    return new THREE.Mesh(geometry, material)
  }
  const group = new THREE.Group()
  const soft = ribbon(1.2, 0.06, { opacity: 0.32 })
  const line = ribbon(0.46, 0.07, { map, opacity: 1 })
  soft.renderOrder = 5
  line.renderOrder = 6
  const end = points.at(-1)
  const ring = new THREE.Mesh(
    new THREE.RingGeometry(0.55, 0.8, 28),
    new THREE.MeshBasicMaterial({ color, transparent: true, opacity: 0.9, depthWrite: false, toneMapped: false }),
  )
  ring.rotation.x = -Math.PI / 2
  ring.position.set(end.x, 0.07, end.z)
  ring.renderOrder = 6
  group.add(soft, line, ring)
  group.userData.flow = (delta) => {
    map.offset.y -= delta * 0.55
  }
  group.userData.dispose = () => {
    group.removeFromParent()
    map.dispose()
    group.children.forEach((item) => {
      item.geometry.dispose()
      item.material.dispose()
    })
  }
  return group
}
