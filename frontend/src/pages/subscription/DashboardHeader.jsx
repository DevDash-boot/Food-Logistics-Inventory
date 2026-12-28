import { useId } from 'react'

const paths = {
  box: <><path d="m3 7 9-4 9 4v10l-9 4-9-4z" /><path d="m3 7 9 5 9-5M12 12v9M7.5 5l9 5" /></>,
  clock: <><circle cx="12" cy="12" r="9" /><path d="M12 7v5l3 2" /></>,
  inspect: <><rect x="5" y="5" width="14" height="16" rx="2" /><path d="M9 5V3h6v2M8 12l3 3 5-6" /></>,
  check: <><circle cx="12" cy="12" r="9" /><path d="m8 12 3 3 5-6" /></>,
  card: <><rect x="2" y="5" width="20" height="14" rx="3" /><path d="M2 10h20M6 15h4" /></>,
  calendar: <><rect x="3" y="5" width="18" height="16" rx="2" /><path d="M7 3v4M17 3v4M3 10h18M8 15h3" /></>,
  receipt: <><path d="M6 3h12v18l-3-2-3 2-3-2-3 2zM9 8h6M9 12h6" /></>,
}

export function DqIcon({ name, size = 20 }) {
  return <svg width={size} height={size} viewBox="0 0 24 24" fill="none" stroke="currentColor"
    strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">{paths[name]}</svg>
}

function ReturnArt({ id }) {
  return <>
    <ellipse cx="160" cy="155" rx="126" ry="22" fill="#051e31" opacity=".27" />
    <path d="m41 128 118-49 116 45-118 50z" fill={`url(#${id}-floor)`} />
    <path d="m41 128 116 46 118-50v7l-118 50-116-46z" fill="#276a78" />
    <path d="m63 117 57-24 62 23-58 26z" fill="#64adad" />
    <path d="m63 117 61 25v9l-61-25z" fill="#317c88" />
    <path d="m124 142 58-26v9l-58 26z" fill="#235a6e" />
    <path d="m77 78 42-18 43 16-43 19z" fill="#f5d79a" />
    <path d="m77 78 42 17v36l-42-17z" fill="#c89350" />
    <path d="m119 95 43-19v36l-43 19z" fill="#a9753c" />
    <path d="m94 71 42 17v12l-9 4V92L85 75z" fill="#fff0c9" opacity=".8" />
    <path d="m137 54 36-16 40 15-37 17z" fill="#f8dca4" />
    <path d="m137 54 39 16v34l-39-16z" fill="#ce9955" />
    <path d="m176 70 37-17v34l-37 17z" fill="#a87741" />
    <path d="m151 48 39 16v11l-8 4V68l-39-16z" fill="#fff0c9" opacity=".85" />
    <path d="m185 79 13-6v9l-13 6z" fill="#f6e5c5" />
    <path d="m180 125 37-16 41 16-39 17z" fill="#9ce2d6" />
    <path d="m180 125 39 17v12l-39-16z" fill="#368f91" />
    <path d="m219 142 39-17v12l-39 17z" fill="#256c79" />
    <circle cx="224" cy="90" r="17" fill="#b4efdc" />
    <path d="m216 90 6 6 10-12" stroke="#145c61" strokeWidth="3" strokeLinecap="round" strokeLinejoin="round" />
    <path d="M49 62h17m-9-9v18M245 47h12m-6-6v12" stroke="#a4e7da" opacity=".6" strokeWidth="2" strokeLinecap="round" />
  </>
}

function BillingArt({ id }) {
  return <>
    <ellipse cx="164" cy="157" rx="119" ry="22" fill="#111c3e" opacity=".28" />
    <path d="m48 134 117-46 113 44-117 46z" fill={`url(#${id}-floor)`} />
    <path d="m48 134 113 44 117-46v7l-117 46-113-44z" fill="#485c92" />
    <g transform="rotate(-9 162 92)">
      <rect x="91" y="48" width="138" height="88" rx="14" fill="#263961" opacity=".65" transform="translate(4 7)" />
      <rect x="91" y="48" width="138" height="88" rx="14" fill="#d9e8ff" />
      <path d="M91 65q0-17 14-17h110q14 0 14 14v16H91z" fill="#9ab6ec" />
      <rect x="105" y="91" width="25" height="19" rx="4" fill="#e6c47c" />
      <path d="M105 101h25m-13-10v19" stroke="#b28b42" strokeWidth="1.2" />
      <path d="M143 98h48m-48 10h30" stroke="#5874ac" strokeWidth="3" strokeLinecap="round" />
      <circle cx="208" cy="113" r="7" fill="#718dcc" />
    </g>
    <circle cx="236" cy="53" r="18" fill="#b9eddb" />
    <path d="m228 53 6 6 11-13" stroke="#236b62" strokeWidth="3" strokeLinecap="round" strokeLinejoin="round" />
    <path d="M61 68h14m-7-7v14M255 96h12m-6-6v12" stroke="#c9d8ff" opacity=".7" strokeWidth="2" strokeLinecap="round" />
  </>
}

export default function DashboardHeader({ kind, eyebrow, title, description, children }) {
  const id = useId().replace(/:/g, '')
  return <header className={`dq-hero dq-hero-${kind}`}>
    <div className="dq-hero-copy">
      <span className="dq-eyebrow"><i />{eyebrow}</span>
      <h1>{title}</h1>
      <p>{description}</p>
      {children && <div className="dq-hero-actions">{children}</div>}
    </div>
    <svg className="dq-hero-art" viewBox="0 0 320 190" aria-hidden="true" fill="none">
      <defs>
        <linearGradient id={`${id}-floor`} x1="0" y1="0" x2="1" y2="1">
          <stop stopColor="#82b8c9" /><stop offset="1" stopColor="#3b718b" />
        </linearGradient>
      </defs>
      {kind === 'returns' ? <ReturnArt id={id} /> : <BillingArt id={id} />}
    </svg>
  </header>
}

export function StatusPill({ value, children }) {
  const tone = ['ACTIVE', 'PAID', 'RESTOCKED'].includes(value) ? 'good'
    : ['REQUESTED', 'PENDING', 'CANCEL_SCHEDULED', 'PAST_DUE'].includes(value) ? 'warm'
      : ['DISPOSED', 'REJECTED', 'FAILED', 'CANCELLED'].includes(value) ? 'muted' : 'cool'
  return <span className={`dq-pill dq-pill-${tone}`}><i />{children}</span>
}

export function MetricCard({ icon, tone, label, value, caption }) {
  return <div className={`dq-metric-card dq-metric-${tone}`}>
    <span className="dq-metric-icon"><DqIcon name={icon} /></span>
    <div><span className="dq-metric-label">{label}</span><strong>{value}</strong><small>{caption}</small></div>
  </div>
}
