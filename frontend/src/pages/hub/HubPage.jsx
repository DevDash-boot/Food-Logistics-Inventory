import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router'
import { fetchInboundOrders } from '../../api/hub.js'
import { fetchOrders, fetchSummary } from '../../api/outbound.js'
import { fetchLocations, fetchWarehouses } from '../../api/warehouse.js'
import { useAuth } from '../../auth/useAuth.js'
import { DOCK_PHASE, KPIS, LEGEND, RINGS, makeEvent } from './hubData.js'
import { COLD_ROOMS, DOCK_BAYS, HALL, RACK_RECTS, createHubScene } from './hubScene.js'
import { buildLive } from './hubLive.js'
import './hub.css'

const MAP = { width: 280, height: 170 }
const DOT_COLOR = { agv: '#3b82f6', forklift: '#f59e0b', worker: '#22c55e', truck: '#e5e7eb' }

// 미니맵은 바깥 하역장까지 보여 준다
const BOUNDS = { x0: -36, x1: 36, z0: -24, z1: 34 }

// 서버 값을 다시 읽는 간격
const REFRESH_MS = 30000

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

const clock = (date) =>
  [date.getHours(), date.getMinutes(), date.getSeconds()].map((n) => String(n).padStart(2, '0')).join(':')

function drawMap(canvas, entities) {
  const context = canvas.getContext('2d')
  const scale = window.devicePixelRatio || 1
  const { width, height } = MAP
  context.setTransform(scale, 0, 0, scale, 0, 0)
  context.clearRect(0, 0, width, height)
  const pad = 8
  const ratio = Math.min((width - pad * 2) / (BOUNDS.x1 - BOUNDS.x0), (height - pad * 2) / (BOUNDS.z1 - BOUNDS.z0))
  const toX = (x) => pad + (x - BOUNDS.x0) * ratio
  const toY = (z) => pad + (z - BOUNDS.z0) * ratio

  context.strokeStyle = 'rgba(255,255,255,0.55)'
  context.lineWidth = 1.5
  context.strokeRect(toX(HALL.x0), toY(HALL.z0), (HALL.x1 - HALL.x0) * ratio, (HALL.z1 - HALL.z0) * ratio)
  COLD_ROOMS.forEach((room) => {
    context.fillStyle = room.color
    context.globalAlpha = 0.55
    context.fillRect(toX(room.x0), toY(room.z0), (room.x1 - room.x0) * ratio, (room.z1 - room.z0) * ratio)
    context.globalAlpha = 1
  })
  context.strokeStyle = 'rgba(255,255,255,0.3)'
  context.lineWidth = 1
  DOCK_BAYS.forEach((bay) => {
    context.strokeRect(toX(bay.x - 2.2), toY(HALL.z1 + 0.5), 4.4 * ratio, 12 * ratio)
  })
  context.fillStyle = '#2f6fd6'
  RACK_RECTS.forEach((rack) => {
    context.fillRect(toX(rack.x0), toY(rack.z0), (rack.x1 - rack.x0) * ratio, (rack.z1 - rack.z0) * ratio)
  })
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

function Ring({ value, label, tone }) {
  const radius = 26
  const length = 2 * Math.PI * radius
  return (
    <div className="hub-ring">
      <svg viewBox="0 0 64 64" role="img" aria-label={`${label} ${value}%`}>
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
          {value}%
        </text>
      </svg>
      <span>{label}</span>
    </div>
  )
}

// 로그인 전에는 시연 화면으로, 로그인 후에는 같은 화면을 메인으로 보여 준다
function HubPage() {
  const { isLoggedIn } = useAuth()
  const sceneRef = useRef(null)
  const sceneApi = useRef(null)
  const mapRef = useRef(null)
  const [now, setNow] = useState(() => new Date())
  const [docks, setDocks] = useState([])
  const [live, setLive] = useState(null)
  const [liveError, setLiveError] = useState(false)
  const eventId = useRef(100)
  const liveRef = useRef(false)
  const [events, setEvents] = useState(() => {
    const start = new Date()
    return [3, 2, 1, 0].map((index) => makeEvent(index, clock(new Date(start.getTime() - (index + 1) * 4000))))
  })

  useEffect(() => {
    const canvas = mapRef.current
    canvas.width = MAP.width * (window.devicePixelRatio || 1)
    canvas.height = MAP.height * (window.devicePixelRatio || 1)
    const scene = createHubScene(sceneRef.current, {
      onFrame: (entities) => drawMap(canvas, entities),
      onDock: (list) => !liveRef.current && setDocks(list),
      onEvent: (event) => {
        if (liveRef.current) {
          return
        }
        eventId.current += 1
        setEvents((previous) => [{ ...event, id: eventId.current, time: clock(new Date()) }, ...previous].slice(0, 4))
      },
    })
    sceneApi.current = scene
    return () => {
      sceneApi.current = null
      scene.dispose()
    }
  }, [])

  // 시연 소식과 차량 알림은 서버 값을 쓰는 동안 멈춘다
  useEffect(() => {
    liveRef.current = live !== null
  }, [live])

  // 로그인하면 서버 값을 읽어 오고, 읽지 못하면 샘플 화면으로 둔다
  useEffect(() => {
    if (!isLoggedIn) {
      return undefined
    }
    let ignore = false
    async function load() {
      const [warehouses, summary, outbound, inbound] = await Promise.allSettled([
        fetchWarehouses(),
        fetchSummary(),
        fetchOrders({ size: 20, sort: 'id,desc' }),
        fetchInboundOrders(),
      ])
      let locations = null
      if (warehouses.status === 'fulfilled') {
        const pages = await Promise.allSettled(warehouses.value.content.slice(0, 5).map((item) => fetchLocations(item.id)))
        locations = pages.flatMap((page) => (page.status === 'fulfilled' ? page.value.content : []))
      }
      if (ignore) {
        return
      }
      const value = (result) => (result.status === 'fulfilled' ? result.value : null)
      const data = {
        locations,
        summary: value(summary),
        outbound: value(outbound)?.content ?? null,
        inbound: value(inbound)?.content ?? null,
      }
      const received = [locations, data.summary, data.outbound, data.inbound].some((part) => part !== null)
      setLiveError(!received)
      if (received) {
        const next = buildLive(data)
        setLive(next)
        setDocks(next.docks)
        sceneApi.current?.setLive(next)
      } else {
        setLive(null)
        sceneApi.current?.setLive(null)
      }
    }
    load()
    const timer = setInterval(load, REFRESH_MS)
    return () => {
      ignore = true
      clearInterval(timer)
      setLive(null)
      sceneApi.current?.setLive(null)
    }
  }, [isLoggedIn])

  useEffect(() => {
    const tick = setInterval(() => setNow(new Date()), 1000)
    let next = 4
    const feed = setInterval(() => {
      if (liveRef.current) {
        return
      }
      eventId.current += 1
      const event = makeEvent(next, clock(new Date()))
      next += 1
      setEvents((previous) => [{ ...event, id: eventId.current }, ...previous].slice(0, 4))
    }, 3500)
    return () => {
      clearInterval(tick)
      clearInterval(feed)
    }
  }, [])

  return (
    <div className={`hub ${isLoggedIn ? '' : 'hub-public'}`}>
      <div className="hub-scene" ref={sceneRef} />

      <header className="hub-top">
        {!isLoggedIn && <b className="hub-brand">Food Logistics WMS</b>}
        <span className="hub-demo">
          {live ? '실시간 데이터 · 장비 움직임은 연출' : liveError ? '서버에 연결하지 못해 샘플을 보여 줍니다' : '시연 화면 · 샘플 데이터'}
        </span>
        <time>{formatNow(now)}</time>
        {!isLoggedIn && (
          <Link to="/login" className="hub-login">
            로그인
          </Link>
        )}
      </header>

      <section className="hub-kpis" aria-label="요약">
        {(live?.kpis ?? KPIS).map((kpi) => (
          <div key={kpi.key} className="hub-card hub-kpi">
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
          </div>
        ))}
      </section>

      <aside className="hub-side">
        <section className="hub-card">
          <h2>작업 현황</h2>
          <ul className="hub-feed">
            {(live?.events.length === 0 ? [{ id: 'none', tone: 'idle', time: '', title: '최근 입출고가 없습니다', detail: '' }] : (live?.events ?? events)).map((event) => (
              <li key={event.id}>
                <i className={`hub-dot hub-${event.tone}`} />
                <time>{event.time}</time>
                <span>
                  {event.title}
                  <small>{event.detail}</small>
                </span>
              </li>
            ))}
          </ul>
        </section>
        <section className="hub-card">
          <h2>입출고 차량</h2>
          <ul className="hub-docks">
            {docks.length === 0 && <li className="hub-empty">진행 중인 입출고가 없습니다</li>}
            {docks.map((dock) => {
              const phase = DOCK_PHASE[dock.phase] ?? DOCK_PHASE.waiting
              const action = dock.phase === 'working' ? (dock.kind === 'in' ? '하차 중' : '상차 중') : phase.text
              return (
                <li key={`${dock.kind}${dock.id}`} title={dock.name}>
                  <i className={`hub-dot hub-${phase.tone}`} />
                  <span>
                    {dock.kind === 'in' ? '입고' : '출고'} {dock.id}
                    <small>{dock.label}</small>
                  </span>
                  <b>{action}</b>
                </li>
              )
            })}
          </ul>
        </section>
        <section className="hub-card">
          <h2>창고 현황</h2>
          <div className="hub-rings">
            {(live?.rings ?? RINGS).map((ring) => (
              <Ring key={ring.key} value={ring.value} label={ring.label} tone={ring.tone} />
            ))}
          </div>
        </section>
      </aside>

      <div className="hub-card hub-legend">
        {LEGEND.map((item) => (
          <span key={item.label}>
            <i className={`hub-dot hub-${item.tone}`} />
            {item.label}
          </span>
        ))}
      </div>

      <section className="hub-card hub-map">
        <h2>창고 전체 맵</h2>
        <canvas ref={mapRef} style={{ width: MAP.width, height: MAP.height }} aria-label="창고 전체 맵" />
      </section>
    </div>
  )
}

export default HubPage
