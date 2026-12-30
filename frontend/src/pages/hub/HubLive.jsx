import { useEffect, useMemo, useRef, useState } from 'react'
import { Link } from 'react-router'
import { completeMovement, MOVEMENT_CHANNEL, movements as fetchMovements } from '../../api/inventory.js'
import { fetchInboundCounts, fetchInboundOrders, fetchPutawayTask, fetchPutawayTasks, fetchReceivedOn, fetchStock } from '../../api/hub.js'
import { fetchAllocations, fetchOrder, fetchOrders, fetchPickingTask, fetchPickingTasks, fetchShippedOn, fetchSummary } from '../../api/outbound.js'
import { fetchLocations, fetchWarehouses } from '../../api/warehouse.js'
import { useAuth } from '../../auth/useAuth.js'
import { ORDER_SORT, toDateInput } from '../outbound/status.js'
import HubInfo from './HubInfo.jsx'
import { LEGEND, SHELF_LEGEND } from './hubData.js'
import { COLD_ROOMS, DOCK_BAYS, HALL, RACK_RECTS } from './hubLayout.js'
import { describe } from './hubInfo.js'
import { createJobFeed } from './hubJobs.js'
import { buildLive, placeShelves } from './hubLive.js'
import { createPlan } from './hubPlan.js'
import { createHubScene } from './hubScene.js'
import { pollWhileVisible } from './pollWhileVisible.js'

// 서버 값을 읽기 전의 빈 화면 값
const EMPTY = buildLive({})

const MAP = { width: 280, height: 110 }
const DOT_COLOR = { agv: '#3b82f6', forklift: '#f59e0b', worker: '#22c55e', amr: '#3b82f6', cart: '#22c55e', truck: '#64748b' }

// 미니맵은 바깥 하역장까지 보여 준다
const BOUNDS = { x0: -36, x1: 36, z0: -24, z1: 34 }

// 서버 값을 다시 읽는 간격
const REFRESH_MS = 30000
// 지게차가 따라가는 작업은 더 자주 읽는다
const JOB_REFRESH_MS = 5000

const JOB_API = {
  picking: async (status) => (await fetchPickingTasks({ status, size: 20 })).content,
  pickingOf: fetchPickingTask,
  allocations: fetchAllocations,
  order: fetchOrder,
  putaways: async (status) => (await fetchPutawayTasks(status)).content,
  putaway: fetchPutawayTask,
  movements: async (status, lotNumber) => {
    const items = []
    for (let page = 0, total = 1; page < total; page += 1) {
      const result = await fetchMovements({ status, lotNumber, page })
      items.push(...result.content)
      total = result.totalPages
    }
    return items
  },
}

// 다른 화면에 다녀와도 바로 이어서 보여 주게 사용자별로 서버 값, 장비 움직임, 작업 조회 상태를 남겨 둔다
let kept = null
function keptFor(userId) {
  if (kept?.userId !== userId) {
    kept = { userId, live: EMPTY, motion: undefined, feed: createJobFeed(JOB_API) }
  }
  return kept
}

const VIEWS = [
  { key: '3d', label: '3D View' },
  { key: 'top', label: 'Top View' },
  { key: '2d', label: '2D View' },
]

const KPI_ICONS = {
  stock: 'M12 2 3 7v10l9 5 9-5V7l-9-5Zm0 2.2 6.3 3.5L12 11.2 5.7 7.7 12 4.2ZM5 9.4l6 3.3v6.9l-6-3.3V9.4Zm8 10.2v-6.9l6-3.3v6.9l-6 3.3Z',
  out: 'M7 4 6 2H2v2h3l3.2 9.6-1.3 2.3A2 2 0 0 0 8.6 19H20v-2H8.6l1-1.8h7.7a2 2 0 0 0 1.7-1l3-5.4L20.3 8l-3 5.2H10L7 4Zm2 16a1.5 1.5 0 1 0 0 3 1.5 1.5 0 0 0 0-3Zm9 0a1.5 1.5 0 1 0 0 3 1.5 1.5 0 0 0 0-3Z',
  in: 'M11 3h2v9l3.3-3.3 1.4 1.4L12 15.8 6.3 10.1l1.4-1.4L11 12V3ZM5 18h14v2H5v-2Z',
  order: 'M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20Zm0 2a8 8 0 1 1 0 16 8 8 0 0 1 0-16Zm-1 3v6l5 3 1-1.7-4-2.3V7h-2Z',
}

function formatNow(date) {
  const day = '일월화수목금토'[date.getDay()]
  const pad = (n) => String(n).padStart(2, '0')
  return `${date.getFullYear()}.${pad(date.getMonth() + 1)}.${pad(date.getDate())} (${day}) ${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
}

function drawMap(canvas, motion) {
  const context = canvas.getContext('2d')
  const scale = window.devicePixelRatio || 1
  const { width, height } = MAP
  context.setTransform(scale, 0, 0, scale, 0, 0)
  context.clearRect(0, 0, width, height)
  const pad = 8
  const ratio = Math.min((width - pad * 2) / (BOUNDS.x1 - BOUNDS.x0), (height - pad * 2) / (BOUNDS.z1 - BOUNDS.z0))
  // 가로로 넓은 카드에 맞춰 조금 늘리고 가운데에 놓는다
  const wide = Math.min((width - pad * 2) / (BOUNDS.x1 - BOUNDS.x0), ratio * 1.7)
  const left = (width - (BOUNDS.x1 - BOUNDS.x0) * wide) / 2
  const toX = (x) => left + (x - BOUNDS.x0) * wide
  const toY = (z) => pad + (z - BOUNDS.z0) * ratio

  context.strokeStyle = '#5b7285'
  context.lineWidth = 1.5
  context.strokeRect(toX(HALL.x0), toY(HALL.z0), (HALL.x1 - HALL.x0) * wide, (HALL.z1 - HALL.z0) * ratio)
  COLD_ROOMS.forEach((room) => {
    context.fillStyle = room.color
    context.globalAlpha = 0.55
    context.fillRect(toX(room.x0), toY(room.z0), (room.x1 - room.x0) * wide, (room.z1 - room.z0) * ratio)
    context.globalAlpha = 1
  })
  context.strokeStyle = '#a9c3d4'
  context.lineWidth = 1
  DOCK_BAYS.forEach((bay) => {
    context.strokeRect(toX(bay.x - 2.2), toY(HALL.z1 + 0.5), 4.4 * wide, 12 * ratio)
  })
  context.fillStyle = '#2f6fd6'
  RACK_RECTS.forEach((rack) => {
    context.fillRect(toX(rack.x0), toY(rack.z0), (rack.x1 - rack.x0) * wide, (rack.z1 - rack.z0) * ratio)
  })
  const entities = [
    ...motion.vehicles,
    ...motion.bays.filter((bay) => bay.truckZ < 60).map((bay) => ({ kind: 'truck', x: bay.x, z: Math.min(bay.truckZ, 30) })),
  ]
  entities.forEach((entity) => {
    context.fillStyle = DOT_COLOR[entity.kind]
    if (entity.kind === 'truck') {
      context.fillRect(toX(entity.x) - 2, toY(entity.z) - 4.5, 4, 9)
      return
    }
    context.beginPath()
    context.arc(toX(entity.x), toY(entity.z), entity.kind === 'worker' ? 2.6 : 3.6, 0, Math.PI * 2)
    context.fill()
  })
}

// 카드가 가리는 자리를 빼고 평면도가 들어갈 여백
function planInset(hub) {
  if (hub.clientWidth < 900 || hub.classList.contains('is-clean')) {
    return { left: 8, right: 8, top: 8, bottom: 8 }
  }
  const area = hub.getBoundingClientRect()
  const edge = (selector, side) => hub.querySelector(selector).getBoundingClientRect()[side]
  const info = hub.querySelector('.hub-info')
  return {
    left: (info ? info.getBoundingClientRect().right : edge('.hub-legend', 'right')) - area.left + 10,
    right: area.right - edge('.hub-side', 'left') + 12,
    top: edge('.hub-tools', 'bottom') - area.top + 10,
    bottom: area.bottom - edge('.hub-flow', 'top') + 10,
  }
}

function Ring({ value, label, tone }) {
  const radius = 26
  const length = 2 * Math.PI * radius
  const text = value === null ? '-' : `${value}%`
  return (
    <div className="hub-ring">
      <svg viewBox="0 0 64 64" role="img" aria-label={`${label} ${text}`}>
        <circle cx="32" cy="32" r={radius} className="hub-ring-bg" />
        <circle
          cx="32"
          cy="32"
          r={radius}
          className={`hub-ring-bar hub-${tone}`}
          strokeDasharray={`${(length * value) / 100} ${length}`}
          transform="rotate(-90 32 32)"
        />
        <text x="32" y="37" textAnchor="middle">
          {text}
        </text>
      </svg>
      <span>{label}</span>
    </div>
  )
}

// 로그인 후 메인 화면. 숫자와 목록은 모두 서버에서 읽은 값이다
function HubLive() {
  const { user } = useAuth()
  const sceneRef = useRef(null)
  const sceneApi = useRef(null)
  const mapRef = useRef(null)
  const hubRef = useRef(null)
  const planRef = useRef(null)
  const planApi = useRef(null)
  const viewRef = useRef('3d')
  const [now, setNow] = useState(() => new Date())
  const [live, setLive] = useState(() => keptFor(user.id).live)
  const [liveError, setLiveError] = useState(false)
  const [view, setView] = useState('3d')
  const [routes, setRoutes] = useState(true)
  const [clean, setClean] = useState(false)
  const [tip, setTip] = useState(null)
  const [target, setTarget] = useState(null)
  const [info, setInfo] = useState(null)
  const mapTurn = useRef(-1)
  useEffect(() => {
    const store = keptFor(user.id)
    const canvas = mapRef.current
    canvas.width = MAP.width * (window.devicePixelRatio || 1)
    canvas.height = MAP.height * (window.devicePixelRatio || 1)
    const plan = createPlan(planRef.current, { onPick: setTip, onSelect: setTarget })
    planApi.current = plan
    const scene = createHubScene(sceneRef.current, {
      motion: store.motion,
      onFrame: (motion) => {
        // 작은 맵은 여섯 번에 한 번만 그린다
        mapTurn.current = (mapTurn.current + 1) % 6
        if (mapTurn.current === 0) {
          drawMap(canvas, motion)
        }
        if (viewRef.current === '2d') {
          plan.draw(motion, performance.now() / 1000, planInset(hubRef.current))
        }
      },
      onSelect: setTarget,
    })
    sceneApi.current = scene
    store.motion = scene.motion
    // 작업자가 도착 위치에 닿으면 이동을 완료한다. 권한이 없거나 이미 처리됐으면 그대로 둔다
    scene.motion.setArrive((move) => completeMovement(move.taskId).catch(() => {}))
    if (store.live !== EMPTY) {
      scene.setLive(store.live)
    }
    return () => {
      sceneApi.current = null
      planApi.current = null
      scene.dispose()
      plan.dispose()
    }
  }, [user.id])

  // 평면도에도 같은 차량과 보관 위치를 넘긴다
  useEffect(() => {
    planApi.current?.setInfo(live)
  }, [live])

  // 고른 대상의 정보를 움직임에 맞춰 새로 읽는다
  const cells = useMemo(() => placeShelves(live.shelves ?? []).cells, [live])
  useEffect(() => {
    const panel = target && hubRef.current?.clientWidth >= 900 ? 400 : 0
    sceneApi.current?.select(target, panel)
    planApi.current?.select(target)
    if (!target) {
      return undefined
    }
    const refresh = () => sceneApi.current && setInfo(describe(target, sceneApi.current.motion, { live, cells }))
    refresh()
    const timer = setInterval(refresh, 400)
    return () => clearInterval(timer)
  }, [target, live, cells])

  // 서버 값을 읽어 오고, 하나도 읽지 못하면 비워 둔다
  useEffect(() => {
    let ignore = false
    const store = keptFor(user.id)
    async function load() {
      const today = toDateInput(new Date())
      const [warehouses, summary, outbound, inbound, picking, inspecting, shipped, putaway, counted, inboundCounts] = await Promise.allSettled([
        fetchWarehouses(),
        fetchSummary(),
        fetchOrders({ size: 20, sort: ORDER_SORT }),
        fetchInboundOrders(),
        // 오래된 주문이라도 지금 작업 중이면 도크에 세운다
        fetchOrders({ size: 2, sort: 'id,desc', status: 'PICKING' }),
        fetchOrders({ size: 2, sort: 'id,desc', status: 'INSPECTING' }),
        fetchShippedOn(today),
        fetchReceivedOn(today),
        fetchStock(),
        fetchInboundCounts(),
      ])
      let locations = null
      if (warehouses.status === 'fulfilled') {
        const pages = await Promise.allSettled(warehouses.value.content.slice(0, 5).map((item) => fetchLocations(item.id)))
        locations = pages.flatMap((page) => (page.status === 'fulfilled' ? page.value.content : []))
      }
      const value = (result) => (result.status === 'fulfilled' ? result.value : null)
      const data = {
        locations,
        summary: value(summary),
        // 지금 작업 중인 주문을 앞에 두어 도크에 먼저 세운다
        outbound: value(outbound) && [
          ...new Map([inspecting, picking, outbound].flatMap((result) => value(result)?.content ?? []).map((order) => [order.id, order])).values(),
        ],
        inbound: value(inbound)?.content ?? null,
        inboundCounts: value(inboundCounts),
        stock: value(counted)?.total ?? null,
        shipped: value(shipped),
        received: value(putaway),
      }
      const received = [locations, data.summary, data.outbound, data.inbound, data.stock].some((part) => part !== null)
      const next = received ? buildLive(data, store.live.docks) : EMPTY
      // 읽는 중에 화면을 나갔어도 다음에 들어올 때 쓰게 남긴다
      if (received) {
        store.live = next
      }
      if (ignore) {
        return
      }
      setLiveError(!received)
      setLive(next)
      sceneApi.current?.setLive(next)
    }
    const stop = pollWhileVisible(load, REFRESH_MS)
    return () => {
      ignore = true
      stop()
    }
  }, [user.id])

  useEffect(() => {
    let ignore = false
    const store = keptFor(user.id)
    async function poll() {
      const jobs = await store.feed.poll()
      if (!jobs) {
        return
      }
      // 화면을 나간 뒤에 도착한 실적은 남겨 둔 움직임에 바로 넘긴다
      if (ignore) {
        store.motion?.setJobs(jobs)
      } else {
        sceneApi.current?.setJobs(jobs)
      }
    }
    const stop = pollWhileVisible(poll, JOB_REFRESH_MS)
    // 같은 브라우저에서 이동을 처리하면 바로 읽는다. 앞 조회와 겹칠 수 있어 한 번 더 읽는다
    let again
    const channel = window.BroadcastChannel && new BroadcastChannel(MOVEMENT_CHANNEL)
    if (channel) {
      channel.onmessage = () => {
        poll()
        again = setTimeout(poll, 1500)
      }
    }
    return () => {
      ignore = true
      channel?.close()
      clearTimeout(again)
      stop()
    }
  }, [user.id])

  useEffect(() => {
    const tick = setInterval(() => setNow(new Date()), 1000)
    return () => clearInterval(tick)
  }, [])

  // 같은 시점을 다시 누르면 처음 위치로 돌아간다
  function changeView(next) {
    viewRef.current = next
    setView(next)
    setTip(null)
    sceneApi.current?.setView(next)
    planApi.current?.reset()
  }

  function changeZoom(ratio) {
    if (view === '2d') {
      planApi.current?.zoom(1 / ratio)
    } else {
      sceneApi.current?.zoom(ratio)
    }
  }

  function toggleRoutes() {
    const next = !routes
    setRoutes(next)
    sceneApi.current?.setRoutes(next)
    planApi.current?.setRoutes(next)
  }

  // 서버 값이 없을 때 목록에 대신 보여 줄 안내
  const ready = live !== EMPTY
  const missing = ready ? null : liveError ? '불러오지 못했습니다' : '불러오는 중입니다'

  return (
    <div ref={hubRef} className={clean ? 'hub is-clean' : 'hub'}>
      <div className="hub-scene">
        <div className="hub-canvas" ref={sceneRef} />
        <canvas className="hub-plan" ref={planRef} hidden={view !== '2d'} aria-label="2D 창고 평면도" />
        {tip && (
          <p className="hub-tip" style={{ left: tip.x, top: tip.y }}>
            <b>{tip.title}</b>
            {tip.detail}
          </p>
        )}
      </div>

      <header className="hub-top">
        <span className={`hub-demo ${ready ? 'is-live' : ''}`} role="status">
          {ready ? '입출고 상태·피킹·적치 실적 반영 · 장비 위치는 연출' : liveError ? '서버에 연결하지 못했습니다. 30초마다 다시 시도합니다' : '서버 값을 불러오는 중'}
        </span>
        <time>{formatNow(now)}</time>
      </header>

      <section className="hub-kpis" aria-label="요약">
        {live.kpis.map((kpi) => (
          <Link key={kpi.key} to={kpi.to} className="hub-card hub-kpi" data-tone={kpi.tone}>
            <span className={`hub-icon hub-${kpi.tone}`}>
              <svg viewBox="0 0 24 24" aria-hidden="true">
                <path d={KPI_ICONS[kpi.key]} />
              </svg>
            </span>
            <div>
              <small>{kpi.label}</small>
              <strong>
                {kpi.value} <em>{kpi.unit}</em>
              </strong>
            </div>
          </Link>
        ))}
      </section>

      <div className="hub-tools">
        <div role="group" aria-label="시점">
          {VIEWS.map((item) => (
            <button key={item.key} type="button" aria-pressed={view === item.key} onClick={() => changeView(item.key)}>
              {item.label}
            </button>
          ))}
        </div>
        <div role="group" aria-label="확대와 축소">
          <button type="button" aria-label="확대" onClick={() => changeZoom(0.8)}>
            +
          </button>
          <button type="button" aria-label="축소" onClick={() => changeZoom(1.25)}>
            −
          </button>
        </div>
        <div>
          <button type="button" aria-pressed={routes} onClick={toggleRoutes}>
            이동 경로
          </button>
          <button type="button" aria-pressed={clean} title="창고 화면만 크게 보기" onClick={() => {
            setClean(!clean)
            // 카드를 숨길 때는 고른 대상의 정보창과 표시도 함께 닫는다
            if (!clean) setTarget(null)
          }}>
            카드 숨기기
          </button>
        </div>
      </div>

      {target && info && <HubInfo key={target} info={info} onClose={() => setTarget(null)} />}

      <aside className="hub-side">
        <section className="hub-card">
          <h2>작업 현황</h2>
          <ul className="hub-feed">
            {live.events.length === 0 && <li className="hub-empty">{missing ?? '최근 입출고가 없습니다'}</li>}
            {live.events.map((event) => (
              <li key={event.id}>
                <Link to={event.to}>
                  <i className={`hub-dot hub-${event.tone}`} />
                  <time>
                    {event.time}
                    <small>{event.when}</small>
                  </time>
                  <span title={event.title}>
                    {event.title}
                    <small>{event.detail}</small>
                  </span>
                </Link>
              </li>
            ))}
          </ul>
        </section>
        <section className="hub-card">
          <h2>입출고 차량</h2>
          <ul className="hub-docks">
            {live.docks.length === 0 && <li className="hub-empty">{missing ?? '진행 중인 입출고가 없습니다'}</li>}
            {live.docks.map((dock) => {
              const name = `${dock.kind === 'in' ? '입고' : '출고'} ${dock.id}`
              return (
                <li key={`${dock.kind}${dock.id}`} title={dock.name}>
                  <Link to={dock.kind === 'out' ? `/outbound/orders/${dock.orderId}` : `/inbound/${dock.orderId}`}>
                    <i className={`hub-dot hub-${dock.tone}`} />
                    <span>
                      {name}
                      <small>{dock.label}</small>
                    </span>
                    <b>{dock.text}</b>
                  </Link>
                </li>
              )
            })}
          </ul>
        </section>
        <section className="hub-card">
          <h2>창고 현황</h2>
          <div className="hub-rings">
            {live.rings.map((ring) => (
              <Ring key={ring.key} value={ring.value} label={ring.label} tone={ring.tone} />
            ))}
          </div>
        </section>
      </aside>

      <ol className="hub-card hub-flow" aria-label="입출고 단계별 건수">
        {live.flow.map((step) => (
          <li key={step.key} data-tone={step.tone}>
            <small>{step.label}</small>
            <strong>{step.value ?? '-'}</strong>
          </li>
        ))}
      </ol>

      <div className="hub-card hub-legend">
        {LEGEND.map((item) => (
          <span key={item.label}>
            <i className={`hub-dot hub-${item.tone}`} />
            {item.label}
          </span>
        ))}
      </div>

      <section className="hub-card hub-map">
        <h2>{view === '2d' ? '보관 칸 사용률' : '창고 전체 맵'}</h2>
        <canvas ref={mapRef} hidden={view === '2d'} style={{ width: MAP.width, height: MAP.height }} aria-label="창고 전체 맵" />
        {view === '2d' && (
          <ul className="hub-shelves">
            {SHELF_LEGEND.map((item) => (
              <li key={item.tone} data-tone={item.tone}>
                {item.label}
              </li>
            ))}
          </ul>
        )}
      </section>
    </div>
  )
}

export default HubLive
