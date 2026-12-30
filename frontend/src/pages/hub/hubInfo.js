// 메인 화면에서 고른 대상의 정보. 서버에서 읽은 값과 장비 움직임을 함께 쓴다
import { BAY, CELL, COLD_ROOMS, DOCK_BAYS } from './hubLayout.js'

// 입고·출고 번호의 상세 화면
const orderPage = (incoming, id) =>
  incoming ? { to: `/inbound/${id}`, label: '입고 상세 보기' } : { to: `/outbound/orders/${id}`, label: '출고 상세 보기' }

// 정해진 도크에서 일하는 장비
const HOME_BAY = { 'F-02': 'T-101', 'F-04': 'T-102', 'A-01': 'T-201', 'A-02': 'T-202' }

// 장비를 눌렀을 때 갈 작업 화면. 맡은 작업이 없으면 도크의 주문이나 작업 목록
function vehicleLink({ name, task }, live) {
  if (task?.role === 'move') return { to: '/inventory/movements', label: '재고 이동 열기' }
  if (task?.role === 'pick') return orderPage(false, task.orderId)
  if (task) return { to: `/inbound/putaway/${task.taskId}`, label: '적치 작업 열기' }
  if (name === 'F-01') return { to: '/inbound/putaway', label: '적치 작업 목록' }
  if (name === 'F-03') return { to: '/outbound/picking', label: '피킹 작업 목록' }
  const dock = live.docks.find((item) => item.bay === HOME_BAY[name])
  return dock ? orderPage(dock.kind === 'in', dock.orderId) : null
}

const KIND = { forklift: '지게차', agv: 'AGV', amr: '이동 로봇', worker: '작업자', cart: '작업자' }

// 상태가 지나는 순서. 진행 단계 표시에 쓴다
const STAGES = {
  in: [
    ['입고 예정', ['REQUESTED']],
    ['하차·검수', ['INSPECTING']],
    ['입고 확정', ['PASSED', 'PARTIAL_PASSED']],
    ['적치', ['PUTAWAY_PENDING']],
  ],
  out: [
    ['출고 요청', ['REQUESTED', 'WAITING_STOCK']],
    ['재고 할당', ['ALLOCATED']],
    ['피킹', ['PICKING']],
    ['검수·상차', ['INSPECTING']],
  ],
}

function stagesOf(kind, status) {
  const now = STAGES[kind].findIndex(([, codes]) => codes.includes(status))
  return STAGES[kind].map(([label], index) => ({ label, state: index < now ? 'done' : index === now ? 'now' : 'next' }))
}

const day = (value) => (value ? String(value).slice(0, 10).replaceAll('-', '.') : '-')
const minute = (value) => (value ? `${day(value)} ${String(value).slice(11, 16)}` : '-')

function vehicleInfo(name, motion, { live }) {
  const vehicle = motion.vehicles.find((item) => item.name === name)
  const working = Boolean(vehicle.stops)
  const rows = [['상태', working ? '작업 중' : vehicle.moving ? '이동 중' : '대기']]
  if (vehicle.job) {
    rows.push(['맡은 작업', vehicle.job], ['실은 화물', vehicle.cargo || vehicle.pod ? '있음' : '없음'], ['마친 작업', `${vehicle.done}회 (화면을 연 뒤)`])
  } else {
    rows.push(['맡은 작업', vehicle.kind === 'cart' ? '손수레 운반' : '보관 상태 점검'])
  }
  const { task } = vehicle
  if (task?.role === 'move') {
    rows.push(
      ['이동 번호', `#${task.taskId}`, '/inventory/movements'],
      ['이동 상태', task.status === 'REQUESTED' ? '요청' : task.status === 'IN_PROGRESS' ? '진행 중' : '완료'],
      ['상품', task.product],
      ['LOT', task.lotNumber ?? '-'],
      ['수량', `${task.quantity}개`],
      ['위치', task.locationCode],
    )
  } else if (task) {
    rows.push(
      [task.role === 'pick' ? '출고 주문' : '입고 주문', `#${task.orderId}`, orderPage(task.role !== 'pick', task.orderId).to],
      ['상품', task.product],
      ['LOT', task.lotNumber ?? '-'],
      ['유통기한', day(task.expirationDate)],
      ['수량', `${task.quantity}개`],
      ['위치', task.locationCode ?? '처리하면 정해짐'],
    )
  }
  vehicle.skipped?.forEach((item) => rows.push([`미출고 ${item.locationCode}`, item.shortReason ?? '수량 0']))
  rows.push(['속도', `${(vehicle.speed * 3.6).toFixed(1)} km/h`])
  return {
    title: `${KIND[vehicle.kind]} ${name}`,
    badge: working ? { text: `${vehicle.job} 중`, tone: 'green' } : { text: vehicle.moving ? '이동 중' : '대기', tone: 'idle' },
    rows,
    stagesTitle: '이번 동선',
    stages: vehicle.stops?.map((stop, index) => ({ label: stop.label, state: index < vehicle.step ? 'done' : index === vehicle.step ? 'now' : 'next' })),
    link: vehicleLink(vehicle, live),
    note: task
      ? '작업 내용은 서버 값입니다. 장비 위치와 랙 칸·단은 화면에서 정한 자리입니다.'
      : '장비 움직임은 입출고 상태에 맞춘 연출이며 실제 장비 위치가 아닙니다.',
  }
}

function dockInfo(id, motion, { live }) {
  const bay = DOCK_BAYS.find((item) => item.id === id)
  const incoming = bay.kind === 'in'
  const dock = live.docks.find((item) => item.bay === id)
  const helpers = motion.vehicles.filter((vehicle) => vehicle.stops?.some((stop) => Math.abs(stop.x - bay.x) < 0.1)).map((vehicle) => `${KIND[vehicle.kind]} ${vehicle.name}`)
  const equipment = ['작업 장비', helpers.join(', ') || '없음']
  if (!dock) {
    return { title: bay.label, badge: { text: '비어 있음', tone: 'idle' }, rows: [['용도', incoming ? '입고 하차' : '출고 상차'], equipment] }
  }
  const { order } = dock
  return {
    title: `${incoming ? '입고' : '출고'} ${dock.id}`,
    badge: { text: dock.text, tone: dock.tone },
    rows: [
      [incoming ? '공급처' : '출고처', dock.name || '-'],
      ['도크', bay.label],
      ...(incoming
        ? [['입고 예정일', day(order.expectedDate)], ['등록', minute(order.createdAt)], ...(order.lineCount == null ? [] : [['품목', `${order.lineCount}종`]])]
        : [['출고 예정', minute(order.requestedDate)], ...(order.lines ? [['품목', `${order.lines.length}종`]] : [])]),
      equipment,
    ],
    stagesTitle: '진행 단계',
    stages: stagesOf(dock.kind, order.status),
    link: orderPage(incoming, dock.orderId),
    note: '도크 번호는 화면에서 정한 자리이며 실제 배차 정보가 아닙니다.',
  }
}

function coldInfo(key, { live }) {
  const room = COLD_ROOMS.find((item) => item.key === key)
  const data = live.rooms?.[key]
  if (!data) {
    return { title: room.label, badge: { text: room.temp, tone: 'blue' }, rows: [['설정 온도', room.temp]], note: '보관 위치를 아직 읽지 못했습니다.' }
  }
  return {
    title: room.label,
    badge: { text: data.percent === null ? '등록된 위치 없음' : `사용률 ${data.percent}%`, tone: data.percent >= 90 ? 'amber' : 'green' },
    percent: data.percent,
    rows: [['보관 위치', `${data.count}곳`], ['사용 / 전체', `${data.used.toLocaleString()} / ${data.capacity.toLocaleString()}`], ['남은 자리', (data.capacity - data.used).toLocaleString()]],
    bars: data.top,
    barsTitle: '보관 위치별 사용률 (누르면 재고 보기)',
  }
}

function rackInfo(code, bay, motion, { live, cells }) {
  const cell = cells.find((item) => item.rack.code === code && item.bay === Number(bay))
  const group = cells.filter((item) => item.rack.code === code && item.shelf).map((item) => item.shelf)
  const title = cell?.shelf ? `보관 위치 ${cell.shelf.code}` : `${code} 랙 ${Number(bay) + 1}번 칸`
  if (!live.shelves) {
    return { title, badge: { text: '확인 중', tone: 'idle' }, rows: [['구조', `${BAY.levels.length}단 랙`]], note: '보관 위치를 아직 읽지 못했습니다.' }
  }
  if (!cell?.shelf) {
    return { title, badge: { text: '등록 안 됨', tone: 'idle' }, rows: [[`${code} 랙에 놓인 위치`, `${group.length}곳`]], note: '이 칸에 놓을 상온 보관 위치가 없습니다.' }
  }
  const { percent, used, capacity } = cell.shelf
  return {
    title,
    badge: { text: percent >= 90 ? '거의 참' : percent === 0 ? '비어 있음' : '사용 중', tone: percent >= 90 ? 'amber' : percent === 0 ? 'idle' : 'green' },
    percent,
    locationId: cell.shelf.id,
    rows: [['사용 / 전체', `${used.toLocaleString()} / ${capacity.toLocaleString()}`], ['남은 자리', (capacity - used).toLocaleString()], [`${code} 랙에 놓인 위치`, `${group.length}곳`]],
    note: '위치 코드 순서로 칸에 놓았으며, 실제 위치 좌표는 아닙니다.',
  }
}

function armInfo(name, motion) {
  const arm = motion.cell.arms.find((item) => item.name === name)
  const { pod } = arm.station
  const stack = arm.job === 'stack'
  const busy = Boolean(arm.held) || Math.abs(arm.tip.yaw - arm.rest) > 0.05
  return {
    title: `로봇 팔 ${name}`,
    badge: { text: busy ? '작업 중' : '대기', tone: busy ? 'green' : 'idle' },
    rows: [
      ['맡은 작업', stack ? '입고 상자를 선반에 쌓기' : '선반의 상자를 택배 벨트에 싣기'],
      ['옮긴 상자', `${arm.done}개 (화면을 연 뒤)`],
      ['앞 선반', pod ? `${pod.cartons.length} / ${motion.cell.size}개` : '교체 중'],
    ],
    percent: pod ? Math.round((pod.cartons.length / motion.cell.size) * 100) : null,
    note: `${CELL.label}의 움직임은 화면 연출이며 실제 설비와 연결되어 있지 않습니다.`,
  }
}

function inspectInfo(kind, id, motion, { live }) {
  const incoming = kind === 'in'
  const bay = motion.bays.find((item) => item.id === id)
  const step = live.flow.find((item) => item.key === (incoming ? 'receive' : 'ship'))
  return {
    title: `${incoming ? '입고' : '출고'} 검수대`,
    badge: { text: bay.line.moving ? '검수 중' : '대기', tone: bay.line.moving ? 'green' : 'idle' },
    rows: [['이어진 도크', bay.label], [incoming ? '입고 검수 중인 건' : '출고 검수 중인 건', step.value === null ? '-' : `${step.value}건`]],
    link: !incoming ? { to: '/outbound/inspection', label: '출고 검수로 이동' } : null,
  }
}

// key는 3D와 2D가 함께 쓰는 대상 이름
export function describe(key, motion, data) {
  const [type, a, b] = key.split(':')
  switch (type) {
    case 'vehicle':
      return vehicleInfo(a, motion, data)
    case 'dock':
      return dockInfo(a, motion, data)
    case 'cold':
      return coldInfo(a, data)
    case 'rack':
      return rackInfo(a, b, motion, data)
    case 'arm':
      return armInfo(a, motion)
    default:
      return inspectInfo(a === 'inspect-in' ? 'in' : 'out', b, motion, data)
  }
}
