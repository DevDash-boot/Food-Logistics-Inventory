// 메인 화면의 2D 평면 관제. 3D와 같은 움직임 값을 위에서 본 도면으로 그린다
import {
  AGV_STOPS,
  BAY,
  BELT,
  CELL,
  CLUTTER,
  COLD_ROOMS,
  DOCK_BAYS,
  HALL,
  LANES,
  LOAD_REACH,
  OFFICE,
  PILLARS,
  BAYS_PER_ROW,
  RACK_RECTS,
  SCANNER,
  YARD_STACK,
} from './hubLayout.js'
import { showsRoute } from './hubJobDrive.js'
import { placeShelves } from './hubLive.js'

const FONT = "'Pretendard', 'Noto Sans KR', 'Malgun Gothic', system-ui, sans-serif"
const PLAN = { x0: -33.6, x1: 33.6, z0: -23.6, z1: 33.4 }
// 글자가 들어가게 가로를 세로보다 늘려 그리는 한도
const STRETCH = 1.5
// 평면도에서 랙 칸을 통로 쪽으로 넓혀 그리는 폭
const RACK_PAD = 0.7
const COLOR = {
  back: '#eaf5fd',
  grid: '#d3e6f3',
  floor: '#ffffff',
  line: '#5b7285',
  soft: '#bcd3e2',
  text: '#0f1e2b',
  muted: '#475b6c',
  lane: '#f1f7fc',
  in: '#0369a1',
  inSoft: '#e0f2fe',
  out: '#b45309',
  outSoft: '#fff4e0',
  yard: '#3b4654',
  forklift: '#f0a818',
  agv: '#0284c7',
  amr: '#c98a06',
  worker: '#16a34a',
  load: '#c08a4a',
}
const NAMES = { forklift: '지게차', agv: 'AGV', worker: '작업자', amr: '이동 로봇', cart: '작업자' }

// 사용률이 높을수록 진해지는 칸 색
function shelfColor(percent) {
  if (percent >= 90) {
    return ['#ffdad6', '#ba1a1a', '#93000a']
  }
  if (percent >= 70) {
    return ['#fef3c7', '#d08a1a', '#78350f']
  }
  return percent > 0 ? ['#dcfce7', '#3d9a62', '#14532d'] : ['#f3f7fa', '#bcd3e2', '#475b6c']
}

export function createPlan(canvas, { onPick, onSelect }) {
  const context = canvas.getContext('2d')
  const view = { zoom: 1, x: 0, y: 0 }
  let info = { docks: [], cold: null, shelves: null }
  let layout = placeShelves([])
  let hits = []
  let selected = null
  let showRoutes = true
  let base = { scale: 1, depth: 1, left: 0, top: 0 }
  let ratio = 1

  const px = (x) => base.left + (x - PLAN.x0) * base.scale
  const pz = (z) => base.top + (z - PLAN.z0) * base.depth
  const len = (meters) => meters * base.scale
  const deep = (meters) => meters * base.depth

  function rect(x0, z0, x1, z1, { fill, stroke, width = 1, dash = [], radius = 3 } = {}) {
    context.beginPath()
    context.roundRect(px(x0), pz(z0), len(x1 - x0), deep(z1 - z0), radius)
    if (fill) {
      context.fillStyle = fill
      context.fill()
    }
    if (stroke) {
      context.strokeStyle = stroke
      context.lineWidth = width
      context.setLineDash(dash)
      context.stroke()
      context.setLineDash([])
    }
  }

  function write(text, x, y, { size = 11, weight = 600, color = COLOR.text, align = 'center', max } = {}) {
    context.font = `${weight} ${size}px ${FONT}`
    context.textAlign = align
    context.textBaseline = 'middle'
    context.fillStyle = color
    let label = text
    while (max && label.length > 1 && context.measureText(label).width > max) {
      label = label.slice(0, -1)
    }
    context.fillText(label === text ? text : `${label.slice(0, -1)}…`, x, y)
  }

  // 이름표 상자. 왼쪽 위 기준
  function chip(text, x, y, color, { size = 12, ink = '#ffffff', border } = {}) {
    context.font = `700 ${size}px ${FONT}`
    const width = context.measureText(text).width + 16
    const height = size + 11
    context.beginPath()
    context.roundRect(x, y, width, height, 4)
    context.fillStyle = color
    context.fill()
    if (border) {
      context.strokeStyle = border
      context.lineWidth = 1
      context.stroke()
    }
    write(text, x + 8, y + height / 2 + 0.5, { size, weight: 700, color: ink, align: 'left' })
    return width
  }

  const hit = (x0, z0, x1, z1, title, detail, key) => hits.push({ x0: px(x0), y0: pz(z0), x1: px(x1), y1: pz(z1), title, detail, key })
  // 글자가 칸에 들어가지 않는 좁은 화면
  const cramped = () => base.scale < 8
  const fontScale = () => Math.min(1.35, Math.max(0.72, base.scale / 12.6))

  function drawRacks() {
    const size = 11 * fontScale()
    layout.cells.forEach(({ rack, bay, shelf }) => {
      const x0 = rack.x0 + bay * BAY.w
      const z0 = rack.z0 - RACK_PAD
      const z1 = rack.z1 + RACK_PAD
      const inside = shelf && shelf.code.toUpperCase().startsWith(`${rack.code}-`)
      const [fill, stroke, ink] = shelf ? shelfColor(shelf.percent) : ['#f3f7fa', COLOR.soft, COLOR.muted]
      rect(x0 + 0.08, z0, x0 + BAY.w - 0.08, z1, { fill, stroke, radius: 2 })
      const cx = px(x0 + BAY.w / 2)
      const cz = pz((rack.z0 + rack.z1) / 2)
      if (shelf && cramped()) {
        hit(x0, z0, x0 + BAY.w, z1, `보관 위치 ${shelf.code}`, `사용률 ${shelf.percent}% · ${shelf.used} / ${shelf.capacity}`, `rack:${rack.code}:${bay}`)
      } else if (shelf) {
        write(inside ? shelf.code.slice(2) : shelf.code, cx, cz - size * 0.62, { size: size * 0.92, weight: 700, color: ink, max: len(BAY.w) - 4 })
        write(`${shelf.percent}%`, cx, cz + size * 0.68, { size: size * 0.92, color: ink })
        hit(x0, z0, x0 + BAY.w, z1, `보관 위치 ${shelf.code}`, `사용률 ${shelf.percent}% · ${shelf.used} / ${shelf.capacity}`, `rack:${rack.code}:${bay}`)
      } else {
        hit(x0, z0, x0 + BAY.w, z1, `${rack.code} 랙 ${bay + 1}번 칸`, info.shelves ? '등록된 위치 없음' : '', `rack:${rack.code}:${bay}`)
      }
      if (!info.shelves && !cramped()) {
        write(`${rack.code}-${String(bay + 1).padStart(2, '0')}`, cx, cz, { size: size * 0.92, color: ink })
      }
    })
    RACK_RECTS.forEach((rack) => {
      rect(rack.x0 - 2.7, rack.z0 - RACK_PAD, rack.x0 - 0.15, rack.z1 + RACK_PAD, { fill: COLOR.in })
      write(cramped() ? rack.code : `${rack.code} 랙`, px(rack.x0 - 1.42), pz((rack.z0 + rack.z1) / 2), { size: 13 * fontScale(), weight: 700, color: '#ffffff' })
      // 상온 위치가 하나도 없는 랙은 빈 이유를 표시
      if (info.shelves && !layout.cells.some((cell) => cell.rack === rack && cell.shelf)) {
        const text = cramped() ? '상온 위치 없음' : '상온 위치 없음 · 냉장·냉동 재고는 오른쪽 창고'
        const size = 12 * fontScale()
        context.font = `700 ${size}px ${FONT}`
        // 상자 기준점이 왼쪽 위라 랙 가운데에 맞춰 옮김
        const x = px(rack.x0 + (BAYS_PER_ROW * BAY.w) / 2) - (context.measureText(text).width + 16) / 2
        chip(text, x, pz((rack.z0 + rack.z1) / 2) - (size + 11) / 2, '#ffffff', { size, ink: COLOR.muted, border: COLOR.soft })
      }
    })
  }

  function drawColdRooms() {
    COLD_ROOMS.forEach((room) => {
      const tone = room.key === 'frozen' ? '#075985' : '#0f766e'
      const percent = info.cold?.[room.key]
      rect(room.x0, room.z0, room.x1, room.z1, { fill: room.key === 'frozen' ? '#e0f2fe' : '#dcf7f1', stroke: tone, width: 2, dash: [8, 4], radius: 6 })
      const size = 12 * fontScale()
      const text = !info.cold ? '' : percent === null ? '등록된 위치 없음' : `사용률 ${percent}%`
      const width = chip(room.label, px(room.x0 + 0.6), pz(room.z0 + 0.6), tone, { size })
      const line = cramped() && percent != null ? `${percent}%` : text
      write(line, px(room.x0 + 0.6) + width + 8, pz(room.z0 + 0.6) + (size + 11) / 2, { size, weight: 700, color: tone, align: 'left', max: len(room.x1 - room.x0 - 1.2) - width - 8 })
      ;[0, 1, 2].forEach((index) => rect(room.x0 + 4.2 + index * 2.4, room.z1 - 3.9, room.x0 + 6.3 + index * 2.4, room.z1 - 1.9, { fill: '#ffffff', stroke: tone, radius: 2 }))
      if (percent !== null && percent !== undefined) {
        rect(room.x0 + 0.7, room.z1 - 1.5, room.x1 - 0.8, room.z1 - 0.8, { fill: '#ffffff', stroke: tone, radius: 2 })
        rect(room.x0 + 0.7, room.z1 - 1.5, room.x0 + 0.7 + (room.x1 - room.x0 - 1.5) * (percent / 100), room.z1 - 0.8, { fill: tone, radius: 2 })
      }
      // 출입문
      const middle = (room.z0 + room.z1) / 2
      rect(room.x0 - 0.25, middle - 1.8, room.x0 + 0.25, middle + 1.8, { fill: COLOR.floor, stroke: tone, radius: 1 })
      hit(room.x0, room.z0, room.x1, room.z1, room.label, text, `cold:${room.key}`)
    })
  }

  function drawStations(motion) {
    const size = 12 * fontScale()
    rect(-32.4, 7.6, -13.7, 19.6, { fill: COLOR.inSoft, stroke: COLOR.in, radius: 6 })
    rect(8, 7.6, 31.4, 19.6, { fill: COLOR.outSoft, stroke: COLOR.out, radius: 6 })
    const word = cramped() ? '' : ' 구역'
    chip(`입고 검수${word}`, px(-26.8), pz(8.1), COLOR.in, { size })
    chip(`출고 검수${word}`, px(12.6), pz(8.1), COLOR.out, { size })

    const track = (x, half, z0, z1) => {
      rect(x - half, z0, x + half, z1, { fill: '#1f2a37', radius: 3 })
      context.strokeStyle = '#526376'
      context.lineWidth = 1
      for (let z = z0 + 0.8; z < z1; z += 0.8) {
        context.beginPath()
        context.moveTo(px(x - half), pz(z))
        context.lineTo(px(x + half), pz(z))
        context.stroke()
      }
    }
    const { rail, out } = CELL
    motion.bays.filter((bay) => bay.kind === 'in').forEach((bay, index) => track(bay.x, BELT.half, index === 0 ? rail.z0 : BELT.z0, BELT.z1))
    track(rail.x, rail.half, rail.end - 0.4, rail.z0)
    rect(HALL.x0 - 1, out.z - out.half, out.x0, out.z + out.half, { fill: '#1f2a37', radius: 3 })
    DOCK_BAYS.filter((bay) => bay.kind === 'out').forEach((bay) => {
      rect(bay.x - SCANNER.half, SCANNER.z0, bay.x + SCANNER.half, SCANNER.z1, { fill: '#4b5563', radius: 3 })
    })

    // 팔레트 적치장, 관제실, 기둥
    for (let column = 0; column < YARD_STACK.columns; column += 1) {
      for (let row = 0; row < YARD_STACK.rows; row += 1) {
        const x = YARD_STACK.x + column * YARD_STACK.gap
        const z = YARD_STACK.z + row * YARD_STACK.gap
        rect(x - 0.55, z - 0.55, x + 0.55, z + 0.55, { fill: '#eed9b8', stroke: COLOR.load, radius: 1 })
      }
    }
    chip('팔레트 적치장', px(YARD_STACK.x - 0.6), pz(8.1), '#8a5a1e', { size })
    rect(OFFICE.x0, OFFICE.z0, OFFICE.x1, OFFICE.z1, { fill: '#dfe7ee', stroke: COLOR.line, width: 2 })
    write('관제실', px((OFFICE.x0 + OFFICE.x1) / 2), pz((OFFICE.z0 + OFFICE.z1) / 2), { size, weight: 700 })
    CLUTTER.forEach((spot) => [0, 1.2].forEach((shift) => rect(spot.x + shift - 0.5, spot.z - 0.5, spot.x + shift + 0.5, spot.z + 0.5, { fill: '#e2bd8c', stroke: COLOR.load, radius: 1 })))
  }

  function drawPillars() {
    PILLARS.forEach((pillar) => {
      rect(pillar.x - 0.55, pillar.z - 0.55, pillar.x + 0.55, pillar.z + 0.55, { fill: '#f2b90c', stroke: '#8a5a1e', radius: 1 })
      write(pillar.code, px(pillar.x), pz(pillar.z), { size: 9.5 * fontScale(), weight: 800 })
    })
  }

  // 로봇 팔과 이동 로봇이 일하는 상자 적재 구역
  function drawCell(motion) {
    const { cell } = motion
    rect(-32.4, -21.4, -22.9, 1.6, { fill: '#f4fbe6', stroke: '#4d7c0f', dash: [8, 4], radius: 6 })
    chip(cramped() ? '적재' : CELL.label, px(-32), pz(-21.2), '#4d7c0f', { size: 12 * fontScale() })
    ;[...CELL.full, ...CELL.empty, ...CELL.arms.map((arm) => arm.station)].forEach((spot) =>
      rect(spot.x - 0.7, spot.z - 0.7, spot.x + 0.7, spot.z + 0.7, { stroke: '#f0a35e', dash: [3, 3], radius: 1 }),
    )
    cell.pods.forEach((pod) => rect(pod.x - 0.57, pod.z - 0.57, pod.x + 0.57, pod.z + 0.57, { fill: '#cfe4f6', stroke: '#2f7fc4', radius: 1 }))
    cell.cartons.forEach((carton) =>
      rect(carton.x - 0.24, carton.z - 0.24, carton.x + 0.24, carton.z + 0.24, { fill: `#${CELL.colors[carton.id % CELL.colors.length].toString(16)}`, radius: 1 }),
    )
    cell.arms.forEach((arm) => {
      context.beginPath()
      context.moveTo(px(arm.x), pz(arm.z))
      context.lineTo(px(arm.x + Math.sin(arm.tip.yaw) * arm.tip.reach), pz(arm.z + Math.cos(arm.tip.yaw) * arm.tip.reach))
      context.strokeStyle = '#e07b16'
      context.lineWidth = Math.max(3, len(0.22))
      context.lineCap = 'round'
      context.stroke()
      context.lineCap = 'butt'
      context.beginPath()
      context.arc(px(arm.x), pz(arm.z), Math.max(4, deep(0.42)), 0, Math.PI * 2)
      context.fillStyle = '#f2b90c'
      context.fill()
      hit(arm.x - 0.7, arm.z - 0.7, arm.x + 0.7, arm.z + 0.7, `로봇 팔 ${arm.name}`, arm.job === 'stack' ? '선반에 쌓기' : '벨트에 싣기', `arm:${arm.name}`)
    })
  }

  function drawGates() {
    DOCK_BAYS.forEach((bay) => {
      const incoming = bay.kind === 'in'
      const { gate, gateHalf } = incoming ? BELT : SCANNER
      const color = incoming ? COLOR.in : COLOR.out
      rect(bay.x - 1, gate - gateHalf, bay.x + 1, gate + gateHalf, { fill: '#ffffff', stroke: color, width: 2 })
      write('검수', px(bay.x), pz(gate), { size: 11 * fontScale(), weight: 700, color })
      hit(bay.x - 1, gate - gateHalf, bay.x + 1, gate + gateHalf, `${incoming ? '입고' : '출고'} 검수대`, bay.label, `zone:inspect-${bay.kind}:${bay.id}`)
    })
  }

  function drawYard(motion) {
    const size = 11.5 * fontScale()
    rect(HALL.x0 - 1, HALL.z1 + 0.4, HALL.x1 + 1, PLAN.z1, { fill: COLOR.yard, radius: 4 })
    motion.bays.forEach((bay) => {
      const color = bay.kind === 'in' ? '#38bdf8' : '#fb923c'
      const dock = info.docks.find((item) => item.bay === bay.id)
      context.strokeStyle = '#a9b8c8'
      context.lineWidth = 1.5
      context.setLineDash([7, 5])
      ;[-2.4, 2.4].forEach((side) => {
        context.beginPath()
        context.moveTo(px(bay.x + side), pz(HALL.z1 + 1.2))
        context.lineTo(px(bay.x + side), pz(PLAN.z1 - 0.6))
        context.stroke()
      })
      context.setLineDash([])
      rect(bay.x - 2, HALL.z1 - 0.1, bay.x + 2, HALL.z1 + 0.6, { fill: color, radius: 1 })
      write(cramped() ? bay.label.replace('DOCK-', '') : bay.label, px(bay.x + 2.8), pz(HALL.z1 + 2), { size, weight: 700, color: '#ffffff', align: 'left' })
      if (dock) {
        const name = `${bay.kind === 'in' ? '입고' : '출고'} ${dock.id}`
        const detail = [dock.name, dock.text].filter(Boolean)
        write(name, px(bay.x + 2.8), pz(HALL.z1 + 2) + size * 1.6, { size, color, align: 'left' })
        detail.forEach((line, index) => write(line, px(bay.x + 2.8), pz(HALL.z1 + 2) + size * (3.1 + index * 1.45), { size: size * 0.94, weight: 500, color: '#dbe6f0', align: 'left', max: len(6.6) }))
        hit(bay.x - 2.4, HALL.z1, bay.x + 9.4, PLAN.z1, `${bay.label} · ${name}`, detail.join(' · '), `dock:${bay.id}`)
      }
      // 화면 아래로 들어오고 나가는 트럭
      if (bay.truckZ < 60) {
        context.save()
        context.beginPath()
        context.rect(px(PLAN.x0), pz(HALL.z1), len(PLAN.x1 - PLAN.x0), deep(PLAN.z1 - HALL.z1))
        context.clip()
        const z = bay.truckZ > 40 ? bay.truckZ - 13.5 : bay.truckZ
        rect(bay.x - 1.4, z - 5.6, bay.x + 1.4, z + 2.8, { fill: '#f8fafc', stroke: color, width: 2 })
        rect(bay.x - 1.25, z + 3, bay.x + 1.25, z + 5.2, { fill: color })
        context.restore()
      }
    })
  }

  function drawRoutes(motion, time) {
    motion.vehicles.forEach((vehicle) => {
      if (!vehicle.plan || !showsRoute(vehicle)) {
        return
      }
      context.beginPath()
      vehicle.plan.forEach((point, index) => (index ? context.lineTo(px(point.x), pz(point.z)) : context.moveTo(px(point.x), pz(point.z))))
      context.strokeStyle = vehicle.tone === 'in' ? COLOR.in : COLOR.out
      context.lineWidth = 2.5
      context.lineJoin = 'round'
      context.setLineDash([9, 5])
      context.lineDashOffset = -time * 24
      context.stroke()
      context.setLineDash([])
    })
  }

  // 동선의 번호표
  function drawStops(motion) {
    const size = 10 * fontScale()
    motion.vehicles.forEach((vehicle) => {
      const focus = selected === `vehicle:${vehicle.name}`
      if (!vehicle.stops || !(showRoutes || focus)) {
        return
      }
      vehicle.stops.forEach((stop, index) => {
        const passed = index < vehicle.step
        const color = passed ? '#15803d' : vehicle.tone === 'in' ? COLOR.in : COLOR.out
        context.beginPath()
        context.arc(px(stop.x), pz(stop.z), size * (focus ? 1.15 : 0.9), 0, Math.PI * 2)
        context.fillStyle = passed || index === vehicle.step ? color : '#ffffff'
        context.fill()
        context.strokeStyle = passed || index === vehicle.step ? '#ffffff' : color
        context.lineWidth = 1.5
        context.stroke()
        write(passed ? '✓' : String(index + 1), px(stop.x), pz(stop.z) + 0.5, { size, weight: 800, color: passed || index === vehicle.step ? '#ffffff' : COLOR.text })
      })
    })
  }

  function drawSelected() {
    const target = [...hits].reverse().find((item) => item.key === selected)
    if (target) {
      context.beginPath()
      context.roundRect(target.x0 - 2, target.y0 - 2, target.x1 - target.x0 + 4, target.y1 - target.y0 + 4, 5)
      context.strokeStyle = '#2563eb'
      context.lineWidth = 3
      context.stroke()
    }
  }

  function drawLoads(motion) {
    motion.loads.forEach((load) => {
      const inTrailer = load.z > HALL.z1 + 0.4
      const inRack = load.z < 1
      if (inTrailer || inRack) {
        return
      }
      const half = 0.45 * load.scale
      rect(load.x - half, load.z - half, load.x + half, load.z + half, { fill: COLOR.load, stroke: '#7c5220', radius: 1 })
    })
  }

  function drawVehicles(motion) {
    const size = 11 * fontScale()
    motion.vehicles.forEach((vehicle) => {
      const x = px(vehicle.x)
      const y = pz(vehicle.z)
      if (vehicle.kind === 'worker' || vehicle.kind === 'cart') {
        context.beginPath()
        context.arc(x, y, Math.max(4, len(0.42)), 0, Math.PI * 2)
        context.fillStyle = COLOR.worker
        context.fill()
        context.strokeStyle = '#ffffff'
        context.lineWidth = 1.5
        context.stroke()
        hits.push({ x0: x - 10, y0: y - 10, x1: x + 10, y1: y + 10, title: `작업자 ${vehicle.name}`, detail: vehicle.job ?? '순회', key: `vehicle:${vehicle.name}` })
        return
      }
      context.save()
      context.translate(x, y)
      context.rotate(-vehicle.heading)
      const unit = (base.scale + base.depth) / 2
      const forklift = vehicle.kind === 'forklift'
      context.fillStyle = COLOR[vehicle.kind]
      context.strokeStyle = '#ffffff'
      context.lineWidth = 1.5
      context.beginPath()
      context.roundRect(-0.68 * unit, (forklift ? -1.35 : vehicle.kind === 'amr' ? -0.68 : -0.9) * unit, 1.36 * unit, (forklift ? 2.5 : vehicle.kind === 'amr' ? 1.36 : 1.8) * unit, 3)
      context.fill()
      context.stroke()
      if (forklift) {
        context.fillStyle = '#1f2a37'
        ;[-0.34, 0.2].forEach((side) => context.fillRect(side * unit, 1.15 * unit, 0.14 * unit, 1.4 * unit))
        context.fillStyle = '#fff4d6'
        context.fillRect(-0.42 * unit, -0.75 * unit, 0.84 * unit, 1.0 * unit)
      }
      if (vehicle.cargo) {
        context.fillStyle = COLOR.load
        context.strokeStyle = '#7c5220'
        context.lineWidth = 1
        const reach = forklift ? LOAD_REACH : vehicle.slide
        context.fillRect(-0.45 * unit, (reach - 0.45) * unit, 0.9 * unit, 0.9 * unit)
        context.strokeRect(-0.45 * unit, (reach - 0.45) * unit, 0.9 * unit, 0.9 * unit)
      }
      context.restore()
      const state = vehicle.plan ? `${vehicle.job} 중` : vehicle.moving ? '이동 중' : '대기'
      hits.push({ x0: x - len(1.4), y0: y - deep(1.4), x1: x + len(1.4), y1: y + deep(1.4), title: `${NAMES[vehicle.kind]} ${vehicle.name}`, detail: state, key: `vehicle:${vehicle.name}` })
    })
    // 이름표는 장비 위에 겹쳐 가려지지 않게 마지막에 그린다
    motion.vehicles.forEach((vehicle) => {
      // 좁은 화면은 고른 장비만 이름을 적는다
      if (vehicle.job && (!cramped() || selected === `vehicle:${vehicle.name}`)) {
        const text = vehicle.plan ? `${vehicle.name} ${vehicle.job}` : vehicle.name
        context.font = `700 ${size}px ${FONT}`
        const width = context.measureText(text).width + 16
        const forklift = vehicle.kind === 'forklift'
        // 적재 구역은 위쪽 이름표를 피해 아래에 붙인다
        const y = vehicle.kind === 'amr' || vehicle.kind === 'worker' ? pz(vehicle.z) + deep(0.9) + 4 : pz(vehicle.z) - deep(1.6) - size - 12
        chip(text, px(vehicle.x) - width / 2, y, forklift ? '#fff4d6' : '#0c4a6e', { size, ink: forklift ? '#78350f' : '#ffffff', border: forklift ? '#d08a1a' : null })
      }
    })
  }

  function drawFrame() {
    const step = len(4)
    const rise = deep(4)
    context.strokeStyle = COLOR.grid
    context.lineWidth = 1
    context.beginPath()
    for (let x = px(PLAN.x0) % step; x < canvas.width / ratio; x += step) {
      context.moveTo(x, 0)
      context.lineTo(x, canvas.height / ratio)
    }
    for (let y = pz(PLAN.z0) % rise; y < canvas.height / ratio; y += rise) {
      context.moveTo(0, y)
      context.lineTo(canvas.width / ratio, y)
    }
    context.stroke()

    rect(HALL.x0 - 1, HALL.z0 - 1, HALL.x1 + 1, HALL.z1 + 0.4, { fill: COLOR.floor, stroke: COLOR.line, width: 3, radius: 6 })
    // 지게차 통로
    const lane = { fill: COLOR.lane, stroke: COLOR.soft, dash: [6, 4], radius: 2 }
    rect(-22.4, 1.9, 31.6, 6.9, lane)
    rect(LANES.side - 1.9, -7.6, LANES.side + 1.9, 1.9, lane)
    ;[-13, -5].forEach((z) => rect(-16.8, z - 2.3, 17.4, z + 2.3, lane))
    // 건물 문
    ;[[-23.1, HALL.z0 - 1.3, -17.9, HALL.z0 - 0.6], [HALL.x0 - 1.3, CELL.out.z - 1, HALL.x0 - 0.6, CELL.out.z + 1], [HALL.x1 + 0.6, 4.9, HALL.x1 + 1.3, 10.1]].forEach((door) =>
      rect(...door, { fill: '#94a9bb', stroke: COLOR.line, radius: 1 }),
    )
    write('주 이동 통로', px(-8), pz(4.4), { size: 11 * fontScale(), color: COLOR.muted })
    ;[10, 22].forEach((x) => rect(x - 0.9, SCANNER.z1, x + 0.9, AGV_STOPS.dock + 0.9, { fill: '#ffffff', stroke: COLOR.agv, dash: [4, 4], radius: 2 }))
  }

  function draw(motion, time, inset) {
    const { clientWidth, clientHeight } = canvas
    ratio = Math.min(window.devicePixelRatio || 1, 2)
    if (canvas.width !== Math.round(clientWidth * ratio) || canvas.height !== Math.round(clientHeight * ratio)) {
      canvas.width = Math.round(clientWidth * ratio)
      canvas.height = Math.round(clientHeight * ratio)
    }
    const width = clientWidth - inset.left - inset.right
    const height = clientHeight - inset.top - inset.bottom
    const fit = Math.min(width / (PLAN.x1 - PLAN.x0), height / (PLAN.z1 - PLAN.z0))
    const depth = fit * view.zoom
    const scale = Math.min(width / (PLAN.x1 - PLAN.x0), fit * STRETCH) * view.zoom
    base = {
      scale,
      depth,
      left: inset.left + (width - scale * (PLAN.x1 - PLAN.x0)) / 2 + view.x,
      top: inset.top + (height - depth * (PLAN.z1 - PLAN.z0)) / 2 + view.y,
    }
    context.setTransform(ratio, 0, 0, ratio, 0, 0)
    context.fillStyle = COLOR.back
    context.fillRect(0, 0, clientWidth, clientHeight)
    hits = []
    drawFrame()
    drawPillars()
    drawRacks()
    drawColdRooms()
    drawStations(motion)
    drawCell(motion)
    drawYard(motion)
    if (showRoutes) {
      drawRoutes(motion, time)
    }
    drawLoads(motion)
    drawGates()
    drawVehicles(motion)
    drawStops(motion)
    drawSelected()
    const ambient = info.shelves
    if (ambient) {
      const text = ambient.length === 0 ? '등록된 상온 보관 위치가 없습니다' : `상온 보관 위치 ${ambient.length}곳${layout.hidden ? ` · ${layout.hidden}곳은 자리가 없어 생략` : ''}`
      write(text, px(-16.6), pz(HALL.z0 + 0.8), { size: 11.5 * fontScale(), color: COLOR.muted, align: 'left' })
    }
  }

  function setInfo(next) {
    info = next
    layout = placeShelves(next.shelves ?? [])
  }

  function zoomAt(ratioStep, x = canvas.clientWidth / 2, y = canvas.clientHeight / 2) {
    const next = Math.min(4, Math.max(0.7, view.zoom * ratioStep))
    const change = next / view.zoom
    const centerX = base.left + (base.scale * (PLAN.x1 - PLAN.x0)) / 2
    const centerY = base.top + (base.depth * (PLAN.z1 - PLAN.z0)) / 2
    view.x += (centerX - x) * (change - 1)
    view.y += (centerY - y) * (change - 1)
    view.zoom = next
  }

  function reset() {
    Object.assign(view, { zoom: 1, x: 0, y: 0 })
  }

  // 끌어서 옮기고, 휠로 확대하고, 가리키면 설명을 보여 준다
  const pointers = new Map()
  const place = (event) => {
    const area = canvas.getBoundingClientRect()
    return { x: event.clientX - area.left, y: event.clientY - area.top }
  }
  const find = (point) => [...hits].reverse().find((item) => point.x >= item.x0 && point.x <= item.x1 && point.y >= item.y0 && point.y <= item.y1)
  let pressed = null
  function pick(point) {
    const found = find(point)
    onPick(found ? { title: found.title, detail: found.detail, x: point.x, y: point.y } : null)
  }
  function onDown(event) {
    canvas.setPointerCapture(event.pointerId)
    pressed = place(event)
    pointers.set(event.pointerId, pressed)
    pick(pressed)
  }
  function onMove(event) {
    const point = place(event)
    const before = pointers.get(event.pointerId)
    if (!before) {
      pick(point)
      return
    }
    if (pointers.size === 1) {
      if (Math.hypot(point.x - before.x, point.y - before.y) > 0) {
        view.x += point.x - before.x
        view.y += point.y - before.y
        onPick(null)
      }
    } else {
      const other = [...pointers].find(([id]) => id !== event.pointerId)[1]
      const gap = Math.hypot(before.x - other.x, before.y - other.y)
      if (gap > 0) {
        zoomAt(Math.hypot(point.x - other.x, point.y - other.y) / gap, other.x, other.y)
      }
    }
    pointers.set(event.pointerId, point)
  }
  function onUp(event) {
    const point = place(event)
    pointers.delete(event.pointerId)
    // 끌지 않고 눌렀다 떼면 대상을 고른다
    if (event.type === 'pointerup' && event.button === 0 && pressed && Math.hypot(point.x - pressed.x, point.y - pressed.y) < 5) {
      onSelect(find(point)?.key ?? null)
    }
    pressed = null
  }
  const onLeave = () => onPick(null)
  // 오른쪽 끌기로 옮길 때 브라우저 메뉴가 뜨지 않게 한다
  const onMenu = (event) => event.preventDefault()
  function onWheel(event) {
    event.preventDefault()
    const point = place(event)
    zoomAt(event.deltaY < 0 ? 1.12 : 1 / 1.12, point.x, point.y)
  }
  const listeners = [
    ['pointerdown', onDown],
    ['pointermove', onMove],
    ['pointerup', onUp],
    ['pointercancel', onUp],
    ['pointerleave', onLeave],
    ['contextmenu', onMenu],
  ]
  listeners.forEach(([name, handler]) => canvas.addEventListener(name, handler))
  canvas.addEventListener('wheel', onWheel, { passive: false })

  function dispose() {
    listeners.forEach(([name, handler]) => canvas.removeEventListener(name, handler))
    canvas.removeEventListener('wheel', onWheel)
  }

  return {
    draw,
    setInfo,
    zoom: zoomAt,
    reset,
    dispose,
    select: (key) => {
      selected = key
    },
    setRoutes: (visible) => {
      showRoutes = visible
    },
  }
}
