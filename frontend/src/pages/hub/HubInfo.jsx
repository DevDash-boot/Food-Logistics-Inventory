// 3D·2D 화면에서 고른 대상의 정보창
import { useState } from 'react'
import { Link } from 'react-router'
import LocationStock from './LocationStock.jsx'

function HubInfo({ info, onClose }) {
  // 눌러서 펼친 보관 위치
  const [openId, setOpenId] = useState(null)
  return (
    <section className="hub-card hub-info" aria-label="선택한 대상 정보">
      <header>
        <h2>{info.title}</h2>
        <button type="button" aria-label="정보창 닫기" onClick={onClose}>
          ✕
        </button>
      </header>
      <p className="hub-info-badge">
        <i className={`hub-dot hub-${info.badge.tone}`} />
        {info.badge.text}
      </p>
      {info.percent != null && (
        <div className="hub-info-bar" role="img" aria-label={`${info.percent}%`}>
          <i style={{ width: `${info.percent}%` }} />
        </div>
      )}
      <dl>
        {info.rows.map(([label, value, to], index) => (
          <div key={`${index}${label}`}>
            <dt>{label}</dt>
            <dd>{to ? <Link to={to}>{value}</Link> : value}</dd>
          </div>
        ))}
      </dl>
      {info.locationId != null && (
        <>
          <h3>보관 중인 재고</h3>
          <LocationStock key={info.locationId} locationId={info.locationId} />
        </>
      )}
      {info.stages && (
        <>
          <h3>{info.stagesTitle}</h3>
          <ol className="hub-stages">
            {info.stages.map((stage, index) => (
              <li key={stage.label} data-state={stage.state} aria-current={stage.state === 'now' ? 'step' : undefined}>
                <i>{stage.state === 'done' ? '✓' : index + 1}</i>
                {stage.label}
              </li>
            ))}
          </ol>
        </>
      )}
      {info.bars?.length > 0 && (
        <>
          <h3>{info.barsTitle}</h3>
          <ul className="hub-info-list">
            {info.bars.map((bar) => (
              <li key={bar.id}>
                <button type="button" aria-expanded={openId === bar.id} onClick={() => setOpenId(openId === bar.id ? null : bar.id)}>
                  <span>{bar.code}</span>
                  <span className="hub-info-bar">
                    <i style={{ width: `${bar.percent}%` }} />
                  </span>
                  <b>{bar.percent}%</b>
                </button>
                {openId === bar.id && <LocationStock locationId={bar.id} />}
              </li>
            ))}
          </ul>
        </>
      )}
      {info.link && (
        <Link to={info.link.to} className="hub-info-link">
          {info.link.label}
        </Link>
      )}
      {info.note && <p className="hub-info-note">{info.note}</p>}
    </section>
  )
}

export default HubInfo
