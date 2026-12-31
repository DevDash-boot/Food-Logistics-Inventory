// 메인 화면의 3D 물류센터 장면
// 움직임은 hubMotion, 건물은 hubBuild, 장비 모델은 hubModels가 맡는다
import * as THREE from 'three'
import { OrbitControls } from 'three/addons/controls/OrbitControls.js'
import { RoomEnvironment } from 'three/addons/environments/RoomEnvironment.js'
import { createBackdrop, drawsOnCpu, markStill, setStill } from './hubBackdrop.js'
import { buildClutter, buildColdRooms, buildConveyor, buildGarden, buildHall, buildRacks, buildScanners, buildYard, buildYardStack, mergeStatic, paintFloor } from './hubBuild.js'
import { BAY, BAYS_PER_ROW, BELT, CELL, COLD_ROOMS, DOCK_BAYS, INSPECT_DESK, RACK_RECTS, SCALE, SCANNER } from './hubLayout.js'
import { showsRoute } from './hubJobDrive.js'
import { placeShelves } from './hubLive.js'
import { createKit, disposeTag, makeAgv, makeBadge, makeForklift, makeLoad, makePin, makeRoute, makeTag, makeTruck, makeWorker } from './hubModels.js'
import { createMotion } from './hubMotion.js'
import { buildCell, buildOffice, buildPillars, buildScale, makeAmr, makeArm, makeCart, makePod } from './hubProps.js'

const MAX_DISTANCE = 160
// 초당 그리는 횟수. 카메라를 움직이는 동안에는 더 자주 그린다
const FPS = { idle: 30, moving: 60, lite: 24 }
// 색 보정을 거치면 #e6f3fc로 보이는 하늘색
const SKY = [2, 2.34, 2.6]
const HAZE = 0xdcecf8
const VIEW = { camera: [-19, 45.5, 88.5], target: [7.5, 0, 8] }
// 위에서 볼 때 화면에 담을 영역
const TOP_VIEW = { x: 9, z: -4, width: 92, depth: 92 }
const ROUTE_COLOR = { in: 0xffa85c, out: 0x37e0d0 }
const ROUTE_SHIFT = { in: 0.35, out: -0.35 }

// 소개 화면에서 트럭이 머무는 시간
const DEMO = { working: 70, waiting: 6 }

const MODELS = { forklift: makeForklift, agv: makeAgv, worker: makeWorker, amr: makeAmr, cart: makeCart }
const NAMES = { forklift: '지게차', agv: 'AGV', amr: '이동 로봇', worker: '작업자' }
const TAG_COLOR = { forklift: '#fbbf24', agv: '#38bdf8', amr: '#38bdf8', worker: '#34d17c' }
const TAG_HEIGHT = { forklift: 3, agv: 1.9, amr: 1.9, worker: 2.2 }

// quiet면 이름표와 조작 없이 뒤에 깔리는 배경으로만 쓴다
export function createHubScene(container, { quiet = false, motion: resumed, onFrame, onSelect }) {
  const reducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches

  const scene = new THREE.Scene()
  scene.background = new THREE.Color(...SKY)
  scene.fog = new THREE.Fog(HAZE, 110, 200)

  const camera = new THREE.PerspectiveCamera(40, 1, 2, 420)
  camera.position.set(...VIEW.camera)

  // CPU로 그리는 브라우저에서는 움직이는 장비를 가볍게 그린다. 배경 화질은 같다
  const lite = drawsOnCpu()
  const renderer = new THREE.WebGLRenderer({ antialias: !lite })
  renderer.setPixelRatio(Math.min(window.devicePixelRatio, lite ? 1.5 : 2))
  renderer.autoClear = false
  renderer.toneMapping = THREE.NeutralToneMapping
  renderer.toneMappingExposure = 1.05
  renderer.domElement.setAttribute('aria-label', '3D 물류센터 화면')
  container.appendChild(renderer.domElement)

  const controls = new OrbitControls(camera, renderer.domElement)
  controls.target.set(...VIEW.target)
  // 느린 브라우저는 손을 떼면 바로 멈춰 선명한 그림으로 돌아간다
  controls.enableDamping = !lite
  controls.dampingFactor = 0.12
  controls.maxPolarAngle = Math.PI / 2.1
  // 화면 이동은 바닥면을 따라
  controls.screenSpacePanning = false
  controls.minDistance = 12
  controls.maxDistance = MAX_DISTANCE
  controls.enabled = !quiet

  const studio = new RoomEnvironment()
  const filter = new THREE.PMREMGenerator(renderer)
  const reflections = filter.fromScene(studio, 0.04)
  scene.environment = reflections.texture
  scene.environmentIntensity = 0.42
  filter.dispose()
  studio.dispose()

  const ambient = new THREE.HemisphereLight(0xffffff, 0x7f8ea3, 0.95)
  scene.add(ambient)
  const sun = new THREE.DirectionalLight(0xfff6e8, 2.1)
  sun.position.set(24, 44, 28)
  scene.add(sun)

  const kit = createKit()
  buildGarden(scene, kit)
  buildHall(scene, kit)
  buildRacks(scene, kit)
  const rollBelt = buildConveyor(scene, kit)
  buildScanners(scene, kit)
  buildColdRooms(scene, kit)
  const moveDoors = buildYard(scene, kit)
  buildClutter(scene, kit, makeLoad)
  buildPillars(scene, kit)
  buildYardStack(scene, kit)
  buildOffice(scene, kit)
  buildScale(scene, kit, makeLoad)
  const rollOut = buildCell(scene, kit, paintFloor)
  mergeStatic(scene)
  markStill(scene)
  const backdrop = createBackdrop(renderer, scene, camera, { lite, ambient })

  // 검수대에 서 있는 작업자
  const inspectors = [
    { x: INSPECT_DESK.x, z: INSPECT_DESK.z + 1, turn: Math.PI },
    ...DOCK_BAYS.filter((bay) => bay.kind === 'in').map((bay) => ({ x: bay.x + 1.9, z: BELT.gate, turn: -Math.PI / 2 })),
    { x: SCALE.x, z: SCALE.z + 1.3, turn: Math.PI },
    ...DOCK_BAYS.filter((bay) => bay.kind === 'out').map((bay) => ({ x: bay.x + 1.9, z: SCANNER.gate, turn: -Math.PI / 2 })),
  ].map((spot) => {
    const worker = makeWorker(kit)
    worker.position.set(spot.x, 0, spot.z)
    worker.rotation.y = spot.turn
    scene.add(worker)
    return worker
  })

  // ---- 이름표 ----
  // 장면과 따로 화면 픽셀 좌표로 그려 글자가 흐려지지 않는다
  const labels = new THREE.Scene()
  const labelCamera = new THREE.OrthographicCamera(0, 1, 1, 0, -1, 1)
  const tags = new Set()
  const labelRatio = () => renderer.getPixelRatio() * (container.clientWidth < 700 ? 0.9 : 1)
  function addTag(tag) {
    tag.userData.tag.redraw(labelRatio())
    labels.add(tag)
    tags.add(tag)
    return tag
  }
  function dropTag(tag) {
    tags.delete(tag)
    disposeTag(tag)
  }
  function putTag(parent, old, options, [x, y, z]) {
    if (old) {
      dropTag(old)
    }
    return addTag(makeTag({ parent, spot: new THREE.Vector3(x, y, z) }, options))
  }
  putTag(scene, null, { title: '입고장', color: '#4b9bff', large: true, priority: 5 }, [INSPECT_DESK.x, 4.2, 20.4])
  putTag(scene, null, { title: '출고장', color: '#fb923c', large: true, priority: 5 }, [16, 4.2, 20.4])
  putTag(scene, null, { title: '입고 검수 구역', color: '#4b9bff', large: true, priority: 4 }, [INSPECT_DESK.x, 3.2, BELT.gate])
  putTag(scene, null, { title: '출고 검수 구역', color: '#fb923c', large: true, priority: 4 }, [16, 3.4, SCANNER.gate])
  putTag(scene, null, { title: CELL.label, color: '#a3e635', large: true, priority: 4 }, [CELL.aisle, 3.2, -10])
  const coldTags = COLD_ROOMS.map((room) => ({ room, tag: null }))
  function labelCold(values) {
    coldTags.forEach((item) => {
      const { room } = item
      const percent = values?.[room.key]
      const sub = !values ? '' : percent === null ? '등록된 위치 없음' : `사용률 ${percent}%`
      // 두 창고 이름표가 겹치지 않게 앞뒤로 떼어 놓는다
      const spot = room.key === 'frozen' ? [room.x0 + 1.5, 5, room.z0 + 1] : [room.x1 - 3.5, 5, room.z1 - 1]
      item.tag = putTag(scene, item.tag, { title: room.label, sub, color: room.color, large: true, priority: 6 }, spot)
    })
  }

  // ---- 움직이는 것들 ----
  // 앞에서 쓰던 움직임을 받으면 장비 위치와 작업을 이어서 보여 준다. 트럭 알림은 소개 화면 시연에만 쓴다
  const motion = resumed ?? createMotion({ onTruck: quiet ? handleTruck : undefined, followJobs: !quiet })

  const movers = motion.vehicles.map((vehicle) => {
    const object = MODELS[vehicle.kind](kit)
    scene.add(object)
    return { vehicle, object, tag: null, text: '', plan: null, route: null, badges: [], marked: '' }
  })
  const trucks = motion.bays.map((bay) => {
    const object = makeTruck(kit, bay.stripe)
    object.position.x = bay.x
    scene.add(object)
    return { bay, object, tag: null, parked: false }
  })
  function labelTruck(id, title, sub) {
    const truck = trucks.find((item) => item.bay.id === id)
    truck.tag = putTag(truck.object, truck.tag, { title, sub, color: truck.bay.kind === 'in' ? '#4b9bff' : '#fb923c', priority: 7 }, [0, 4.6, 0.5])
  }

  const cargo = new Map()
  function syncLoads() {
    motion.loads.forEach((load) => {
      let object = cargo.get(load.id)
      if (!object) {
        object = makeLoad(kit, load.id)
        cargo.set(load.id, object)
        scene.add(object)
      }
      object.position.set(load.x, load.y, load.z)
      object.rotation.y = load.heading
      object.scale.setScalar(load.scale)
      object.userData.alive = true
    })
    cargo.forEach((object, id) => {
      if (!object.userData.alive) {
        object.removeFromParent()
        object.children.forEach((part) => part.geometry.dispose())
        cargo.delete(id)
      }
      object.userData.alive = false
    })
  }

  // 적재 구역의 선반과 로봇 팔
  const pods = motion.cell.pods.map((pod) => {
    const object = makePod(kit)
    scene.add(object)
    return { pod, object }
  })
  const arms = motion.cell.arms.map((arm) => {
    const object = makeArm(kit)
    object.position.set(arm.x, 0, arm.z)
    scene.add(object)
    return { arm, object }
  })
  // 상자는 수가 많아 한 번에 묶어 그린다
  const { w, h } = CELL.carton
  const cartons = new THREE.InstancedMesh(new THREE.BoxGeometry(w, h, w), new THREE.MeshStandardMaterial({ map: kit.texture('carton'), roughness: 0.8 }), 160)
  cartons.frustumCulled = false
  scene.add(cartons)
  const spotOf = new THREE.Object3D()
  const tint = new THREE.Color()
  function syncCell() {
    pods.forEach(({ pod, object }) => object.position.set(pod.x, pod.y, pod.z))
    arms.forEach(({ arm, object }) => object.userData.pose(arm))
    cartons.count = 0
    motion.cell.cartons.forEach((carton) => {
      if (cartons.count < 160) {
        spotOf.position.set(carton.x, carton.y + h / 2, carton.z)
        spotOf.rotation.y = carton.heading
        spotOf.updateMatrix()
        cartons.setMatrixAt(cartons.count, spotOf.matrix)
        cartons.setColorAt(cartons.count, tint.setHex(CELL.colors[carton.id % CELL.colors.length]))
        cartons.count += 1
      }
    })
    cartons.instanceMatrix.needsUpdate = true
    cartons.instanceColor.needsUpdate = true
  }

  // ---- 눌러서 고르기 ----
  // 화면에 그리지 않는 상자로 대상을 찾는다. key는 정보창이 읽는 이름
  const pickers = []
  function addPicker(parent, key, [sx, sy, sz], [x, y, z], pin = sy) {
    const mesh = new THREE.Mesh(new THREE.BoxGeometry(sx, sy, sz), new THREE.MeshBasicMaterial())
    mesh.visible = false
    mesh.position.set(x, y + sy / 2, z)
    mesh.userData = { key, pin, base: y }
    parent.add(mesh)
    pickers.push(mesh)
  }
  movers.forEach(({ vehicle, object }) => {
    const forklift = vehicle.kind === 'forklift'
    addPicker(object, `vehicle:${vehicle.name}`, forklift ? [1.5, 2.6, 3.6] : [1.2, vehicle.kind === 'amr' ? 1.4 : 1.9, 1.4], [0, 0, forklift ? 0.4 : 0])
  })
  trucks.forEach(({ bay, object }) => addPicker(object, `dock:${bay.id}`, [2.7, 4.2, 11], [0, 0, 0]))
  arms.forEach(({ arm, object }) => addPicker(object, `arm:${arm.name}`, [1.3, 2.4, 1.3], [0, 0, 0]))
  COLD_ROOMS.forEach((room) => addPicker(scene, `cold:${room.key}`, [room.x1 - room.x0, 4.6, room.z1 - room.z0], [(room.x0 + room.x1) / 2, 0, (room.z0 + room.z1) / 2]))
  RACK_RECTS.forEach((rack) => {
    for (let bay = 0; bay < BAYS_PER_ROW; bay += 1) {
      addPicker(scene, `rack:${rack.code}:${bay}`, [BAY.w, BAY.h, rack.z1 - rack.z0], [rack.x0 + (bay + 0.5) * BAY.w, 0, (rack.z0 + rack.z1) / 2])
    }
  })
  DOCK_BAYS.filter((bay) => bay.kind === 'in').forEach((bay) => addPicker(scene, `zone:inspect-in:${bay.id}`, [2, 2.6, 2.4], [bay.x, 0, BELT.gate]))
  DOCK_BAYS.filter((bay) => bay.kind === 'out').forEach((bay) => addPicker(scene, `zone:inspect-out:${bay.id}`, [1.9, 2.3, 2.3], [bay.x, 0, SCANNER.gate]))

  const pin = makePin()
  pin.visible = false
  pin.userData.tag.redraw(labelRatio())
  labels.add(pin)
  const outline = new THREE.LineSegments(new THREE.BufferGeometry(), new THREE.LineBasicMaterial({ color: 0x60a5fa, depthTest: false, transparent: true }))
  outline.renderOrder = 17
  outline.visible = false
  scene.add(outline)
  let selected = null

  // 정보창이 덮는 왼쪽 너비와 그만큼 비켜 놓은 화면 거리
  let covered = 0
  let nudge = 0

  function select(key, panel = 0) {
    covered = panel
    selected = pickers.find((mesh) => mesh.userData.key === key) ?? null
    pin.visible = Boolean(selected)
    outline.visible = Boolean(selected)
    if (selected) {
      outline.geometry.dispose()
      outline.geometry = new THREE.EdgesGeometry(selected.geometry)
    }
  }

  const ray = new THREE.Raycaster()
  ray.layers.enableAll()
  const pointer = new THREE.Vector2()
  // 이름표를 누르면 그 대상. 화면 픽셀 좌표이며 y는 아래가 0
  function findTagged(x, y) {
    const tag = [...tags].find((item) => item.visible && x >= item.position.x && x <= item.position.x + item.scale.x
      && y >= item.position.y && y <= item.position.y + item.scale.y)
    const parent = tag?.userData.tag.anchor.parent
    if (!parent || parent === scene) {
      return null
    }
    return pickers.find((mesh) => mesh.parent === parent)?.userData.key ?? null
  }
  function findTarget(event) {
    const area = renderer.domElement.getBoundingClientRect()
    const tagged = findTagged(event.clientX - area.left, area.bottom - event.clientY)
    if (tagged) {
      return tagged
    }
    pointer.set(((event.clientX - area.left) / area.width) * 2 - 1, 1 - ((event.clientY - area.top) / area.height) * 2)
    ray.setFromCamera(pointer, camera)
    const hits = ray.intersectObjects(pickers.filter((mesh) => mesh.parent === scene || mesh.parent.visible), false)
    // 유리 안쪽의 작업자는 창고보다 먼저 고른다
    const first = hits[0]?.object.userData.key
    const inside = first?.startsWith('cold') && hits.find((item) => item.object.userData.key.startsWith('vehicle'))
    return inside ? inside.object.userData.key : (first ?? null)
  }
  let pressed = null
  let hovered = 0
  function onPress(event) {
    pressed = [event.clientX, event.clientY]
  }
  function onRelease(event) {
    if (event.button === 0 && pressed && Math.hypot(event.clientX - pressed[0], event.clientY - pressed[1]) < 5) {
      onSelect?.(findTarget(event))
    }
    pressed = null
  }
  function onHover(event) {
    if (event.buttons || event.timeStamp - hovered < 80) {
      return
    }
    hovered = event.timeStamp
    renderer.domElement.style.cursor = findTarget(event) ? 'pointer' : 'grab'
  }
  renderer.domElement.addEventListener('pointerdown', onPress)
  renderer.domElement.addEventListener('pointerup', onRelease)
  renderer.domElement.addEventListener('pointermove', onHover)

  let showRoutes = !quiet

  // 동선의 번호표. 지나온 지점은 체크로 바꾼다
  function syncBadges(mover) {
    const { vehicle } = mover
    const focus = selected?.userData.key === `vehicle:${vehicle.name}`
    const stops = showRoutes || focus ? vehicle.stops : null
    const mark = stops ? `${vehicle.done}:${vehicle.step}:${focus}` : ''
    if (mark === mover.marked) {
      return
    }
    mover.marked = mark
    mover.badges.forEach(dropTag)
    mover.badges = (stops ?? []).map((stop, index) => {
      const passed = index < vehicle.step
      const color = passed ? '#16a34a' : vehicle.tone === 'in' ? '#e07b16' : '#0891b2'
      const anchor = { parent: scene, spot: new THREE.Vector3(stop.x, 0.15, stop.z) }
      return addTag(makeBadge(anchor, passed ? '✓' : String(index + 1), color, passed || index === vehicle.step, focus ? 8 : 1))
    })
  }

  function syncMovers(delta, time) {
    movers.forEach((mover) => {
      const { vehicle, object } = mover
      object.position.set(vehicle.x, 0, vehicle.z)
      object.rotation.y = vehicle.heading
      object.userData.pose(vehicle, time)
      if (vehicle.job) {
        // 실제 작업을 맡은 지게차는 상품, 수량, 위치를 함께 적는다
        const { task } = vehicle
        const text = vehicle.note || (vehicle.plan ? `${vehicle.job} 중` : vehicle.moving ? '이동 중' : '대기')
        const sub = task ? `${task.product} ${task.quantity}개 · ${task.locationCode ?? '위치 미정'}` : ''
        if (`${text}|${sub}` !== mover.text) {
          mover.text = `${text}|${sub}`
          mover.tag = putTag(object, mover.tag, { title: `${NAMES[vehicle.kind]} ${vehicle.name} · ${text}`, sub, color: TAG_COLOR[vehicle.kind], priority: task ? 6 : vehicle.plan ? 3 : 2 }, [0, TAG_HEIGHT[vehicle.kind], 0])
        }
        // 할 일 없이 서 있는 장비의 이름표는 숨김
        mover.tag.userData.idle = !task && !vehicle.plan && !vehicle.moving
      }
      syncBadges(mover)
      const plan = (showRoutes && showsRoute(vehicle)) || selected?.userData.key === `vehicle:${vehicle.name}` ? vehicle.plan : null
      if (plan !== mover.plan) {
        mover.plan = plan
        mover.route?.userData.dispose()
        mover.route = plan && makeRoute(plan, ROUTE_COLOR[vehicle.tone], ROUTE_SHIFT[vehicle.tone])
        if (mover.route) {
          scene.add(mover.route)
        }
      }
      mover.route?.userData.flow(delta)
    })
    trucks.forEach((truck) => {
      const { bay, object } = truck
      const parked = object.position.z === bay.truckZ
      object.position.z = bay.truckZ
      object.visible = bay.truckZ < 73
      // 서 있는 트럭은 고화질 배경에 함께 그려 둔다
      if (parked !== truck.parked) {
        truck.parked = parked
        setStill(object, parked)
        backdrop.refresh()
      }
    })
    inspectors.forEach((worker) => worker.userData.pose(null, time))
  }

  // ---- 소개 화면의 시연 ----
  let started = false
  const demo = DOCK_BAYS.map((bay, index) => ({ bay, phase: index % 2 ? 'waiting' : 'working', left: index % 2 ? 4 + index * 5 : DEMO.working - index * 12 }))

  function applyDemo() {
    const docks = Object.fromEntries(
      demo.map(({ bay, phase }) => {
        const here = phase === 'arriving' || phase === 'working'
        const working = phase === 'working'
        return [bay.id, { truck: here ? 'docked' : 'away', unload: working && bay.kind === 'in', load: working && bay.kind === 'out' }]
      }),
    )
    motion.setWork({ docks, putaway: true, picking: true })
  }

  function setDemoPhase(item, phase) {
    item.phase = phase
    item.left = DEMO[phase] ?? Infinity
    applyDemo()
  }

  // 트럭이 도착하거나 떠난 뒤 시연 단계를 넘긴다
  function handleTruck(bay, event) {
    if (!quiet || !started) {
      return
    }
    const item = demo.find((entry) => entry.bay.id === bay.id)
    if (event === 'docked') {
      setDemoPhase(item, 'working')
    } else if (event === 'away') {
      setDemoPhase(item, 'waiting')
    }
  }

  function stepDemo(delta) {
    demo.forEach((item) => {
      item.left -= delta
      if (item.left <= 0) {
        setDemoPhase(item, item.phase === 'waiting' ? 'arriving' : 'leaving')
      }
    })
  }

  // ---- 입고·출고 상태 연결 ----
  let settled = false
  function setLive(data) {
    labelCold(data.cold)
    const docks = {}
    data.docks.forEach((dock) => {
      docks[dock.bay] = dock.work
      labelTruck(dock.bay, `${dock.kind === 'in' ? '입고' : '출고'} ${dock.id}`, `${dock.label} · ${dock.text}`)
    })
    motion.setWork({ docks, putaway: data.putaway, picking: data.picking })
    motion.setPlaces(placeShelves(data.shelves ?? []).cells, data.coldCodes ?? {})
    if (!settled || reducedMotion) {
      settled = true
      motion.settle()
    }
    if (reducedMotion) {
      motion.settleJobs()
    }
  }

  // 움직임을 줄인 화면은 옮기는 장면 없이 맡은 작업만 보여 준다
  function setJobs(result) {
    const still = (part) => part && { ...part, moves: [] }
    motion.setJobs(reducedMotion && result ? { pick: still(result.pick), putaway: still(result.putaway), move: still(result.move) } : result)
    if (reducedMotion) {
      motion.settleJobs()
    }
  }

  if (quiet) {
    applyDemo()
  } else {
    labelCold(null)
    if (!resumed) {
      motion.setWork({ docks: {}, putaway: false, picking: false })
    }
  }
  motion.settle()
  started = true

  // ---- 시점 ----
  let view = '3d'
  // 왼쪽 끌기와 한 손가락의 동작, 오른쪽 끌기는 항상 이동
  function applyDrag() {
    const pan = view === 'top'
    controls.mouseButtons.LEFT = pan ? THREE.MOUSE.PAN : THREE.MOUSE.ROTATE
    controls.touches.ONE = pan ? THREE.TOUCH.PAN : THREE.TOUCH.ROTATE
  }
  function setView(name) {
    view = name
    renderer.domElement.style.visibility = name === '2d' ? 'hidden' : ''
    if (name === '2d') {
      return
    }
    const top = name === 'top'
    controls.enableRotate = !top
    applyDrag()
    // 세로로 긴 화면은 창고가 잘리지 않게 뒤로 물러난다
    const back = Math.min(1.6, Math.max(1, 1.35 / camera.aspect))
    scene.fog.near = top ? 400 : 110 * back
    scene.fog.far = top ? 500 : 200 * back
    if (top) {
      const half = Math.tan(THREE.MathUtils.degToRad(camera.fov / 2))
      const height = Math.max(TOP_VIEW.depth, TOP_VIEW.width / camera.aspect) / 2 / half
      controls.maxDistance = Math.max(MAX_DISTANCE, height)
      controls.target.set(TOP_VIEW.x, 0, TOP_VIEW.z)
      camera.position.set(TOP_VIEW.x, height, TOP_VIEW.z + 0.01)
    } else {
      controls.maxDistance = MAX_DISTANCE
      controls.target.set(...VIEW.target)
      camera.position.set(...VIEW.camera).sub(controls.target).multiplyScalar(back).add(controls.target)
    }
    controls.update()
  }

  // 1보다 작으면 가까이, 크면 멀리
  function zoom(ratio) {
    const offset = camera.position.clone().sub(controls.target)
    offset.setLength(THREE.MathUtils.clamp(offset.length() * ratio, controls.minDistance, controls.maxDistance))
    camera.position.copy(controls.target).add(offset)
  }

  function setRoutes(visible) {
    showRoutes = visible
  }

  // 이름표를 화면 픽셀에 맞춰 놓고, 겹치면 중요한 것만 남긴다
  const spot = new THREE.Vector3()
  function toScreen(point) {
    point.project(camera)
    return { x: ((point.x + 1) / 2) * container.clientWidth, y: ((point.y + 1) / 2) * container.clientHeight, ahead: point.z < 1 }
  }
  function setLabel(sprite, centerX, bottom) {
    const ratio = renderer.getPixelRatio()
    const [width, height] = sprite.userData.tag.pixels
    sprite.scale.set(width / ratio, height / ratio, 1)
    sprite.position.set(Math.round(centerX * ratio - width / 2) / ratio, Math.round(bottom * ratio) / ratio, 0)
  }
  function layoutTags() {
    const compact = container.clientWidth < 700
    const ratio = renderer.getPixelRatio()
    const placed = []
    ;[...tags]
      .sort((a, b) => b.userData.tag.priority - a.userData.tag.priority)
      .forEach((tag) => {
        const { anchor, priority, pixels } = tag.userData.tag
        const { x, y, ahead } = toScreen(spot.copy(anchor.spot).applyMatrix4(anchor.parent.matrixWorld))
        const [width, height] = [pixels[0] / ratio, pixels[1] / ratio]
        const rect = [x - width / 2, y, x + width / 2, y + height]
        const hidden = placed.some((other) => rect[0] < other[2] && rect[2] > other[0] && rect[1] < other[3] && rect[3] > other[1])
        const idle = tag.userData.idle && anchor.parent !== selected?.parent
        tag.visible = !idle && !hidden && anchor.parent.visible && ahead && !(compact && priority < 5)
        if (tag.visible) {
          placed.push(rect)
          setLabel(tag, x, y)
        }
      })
    if (selected) {
      outline.matrixAutoUpdate = false
      outline.matrix.copy(selected.matrixWorld)
      outline.matrixWorldNeedsUpdate = true
      outline.updateMatrixWorld()
      // 같은 대상의 이름표가 있으면 그 위에 핀을 세운다
      const label = [...tags].find((tag) => tag.visible && tag.userData.tag.anchor.parent === selected.parent && selected.parent !== scene)
      if (label) {
        setLabel(pin, label.position.x + label.scale.x / 2, label.position.y + label.scale.y)
      } else {
        selected.getWorldPosition(spot)
        spot.y = selected.userData.base + selected.userData.pin + 0.2
        const { x, y } = toScreen(spot)
        setLabel(pin, x, y)
      }
    }
  }

  // 고른 대상이 정보창 뒤에 있으면 화면을 오른쪽으로 민다
  function uncover(delta) {
    const { clientWidth, clientHeight } = container
    let goal = 0
    if (selected && covered) {
      selected.getWorldPosition(spot).project(camera)
      goal = Math.max(0, covered - (((spot.x + 1) / 2) * clientWidth - nudge))
    }
    if (Math.abs(goal - nudge) < 0.5 && goal === 0) {
      if (camera.view?.enabled) {
        nudge = 0
        camera.clearViewOffset()
      }
      return
    }
    nudge += (goal - nudge) * Math.min(1, delta * 6)
    camera.setViewOffset(clientWidth, clientHeight, -nudge, 0, clientWidth, clientHeight)
  }

  function resize() {
    const { clientWidth, clientHeight } = container
    if (clientWidth === 0 || clientHeight === 0) {
      return
    }
    renderer.setSize(clientWidth, clientHeight)
    camera.aspect = clientWidth / clientHeight
    camera.updateProjectionMatrix()
    if (quiet) {
      // 글이 놓이는 왼쪽이나 위쪽을 비운다
      const wide = clientWidth >= 900
      camera.setViewOffset(clientWidth, clientHeight, wide ? -clientWidth * 0.2 : 0, wide ? 0 : -clientHeight * 0.24, clientWidth, clientHeight)
    }
    backdrop.resize()
    Object.assign(labelCamera, { right: clientWidth, top: clientHeight })
    labelCamera.updateProjectionMatrix()
    ;[...tags, pin].forEach((tag) => tag.userData.tag.redraw(labelRatio()))
  }
  const observer = new ResizeObserver(resize)
  observer.observe(container)
  resize()
  setView('3d')

  // 최근 화면 간격으로 느린 기기인지 본다
  let average = 0
  let drawnAt = 0

  const timer = new THREE.Timer()
  renderer.setAnimationLoop((now) => {
    // 카메라를 돌릴 때 배경을 거칠게 그릴지 정한다
    const slow = lite || average > 45
    const pace = 1000 / (lite ? FPS.lite : backdrop.isMoving(now) ? FPS.moving : FPS.idle)
    if (now - drawnAt < pace - 4) {
      return
    }
    average += (Math.min(now - drawnAt, 200) - average) * 0.1
    drawnAt = now
    timer.update(now)
    // 화면이 느려도 장비는 실제 시간만큼 움직인다
    const delta = Math.min(timer.getDelta(), 0.25)
    if (!reducedMotion) {
      if (quiet) {
        stepDemo(delta)
      }
      const steps = Math.ceil(delta / 0.04)
      for (let index = 0; index < steps; index += 1) {
        motion.step(delta / steps)
      }
      motion.bays.slice(0, 2).forEach((bay, index) => bay.line.moving && rollBelt(index, 0.9 * delta))
      if (motion.cell.work.drain) {
        rollOut(0.8 * delta)
      }
    }
    if (view !== '2d') {
      syncMovers(delta, reducedMotion ? 0 : timer.getElapsed())
      syncLoads()
      syncCell()
      moveDoors(motion.bays, reducedMotion ? 9 : delta)
      controls.update()
      camera.updateMatrixWorld()
      scene.updateMatrixWorld()
      if (!quiet) {
        uncover(delta)
        layoutTags()
      }
      backdrop.render(now, slow)
      if (!quiet) {
        renderer.render(labels, labelCamera)
      }
    }
    onFrame?.(motion)
  })

  function dispose() {
    renderer.setAnimationLoop(null)
    observer.disconnect()
    controls.dispose()
    renderer.domElement.removeEventListener('pointerdown', onPress)
    renderer.domElement.removeEventListener('pointerup', onRelease)
    renderer.domElement.removeEventListener('pointermove', onHover)
    scene.traverse((object) => {
      object.geometry?.dispose()
      const materials = Array.isArray(object.material) ? object.material : [object.material]
      materials.forEach((material) => {
        material?.map?.dispose()
        material?.dispose()
      })
      if (object.isInstancedMesh) {
        object.dispose()
      }
    })
    ;[...tags, pin].forEach(disposeTag)
    backdrop.dispose()
    kit.dispose()
    reflections.dispose()
    renderer.dispose()
    renderer.domElement.remove()
  }

  return { dispose, setLive, setJobs, setView, setRoutes, select, zoom, motion }
}
