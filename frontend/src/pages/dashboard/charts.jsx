// 대시보드 차트. 막대, 선, 가로 막대, 도넛을 SVG와 CSS로만 그린다
import { useState } from 'react'
import { axisOf } from './chartData.js'

const RING = 42
const RING_LENGTH = 2 * Math.PI * RING

// 가로 눈금은 여섯 개 안팎만 적는다
function dayLabels(rows) {
  const step = Math.ceil(rows.length / 7)
  return rows.map((row, index) => ((rows.length - 1 - index) % step === 0 ? row.label : ''))
}

// 세로축, 격자, 날짜 축, 설명 상자를 함께 쓰는 틀
function Plot({ rows, max, format, line, children }) {
  const [active, setActive] = useState(null)
  const { ticks, top } = axisOf(max)
  const labels = dayLabels(rows)
  const row = active === null ? null : rows[active]
  const left = active === null ? 0 : ((active + 0.5) / rows.length) * 100
  return (
    <div className="ch-plot" onPointerLeave={() => setActive(null)}>
      <div className="ch-axis" aria-hidden="true">
        {ticks.map((tick) => (
          <span key={tick} style={{ bottom: `${(tick / top) * 100}%` }}>
            {tick.toLocaleString()}
          </span>
        ))}
      </div>
      <div className="ch-area">
        {ticks.map((tick) => (
          <i key={tick} className="ch-grid" style={{ bottom: `${(tick / top) * 100}%` }} />
        ))}
        {children(top, active)}
        <div className="ch-hits">
          {rows.map((item, index) => (
            <span key={item.key} onPointerEnter={() => setActive(index)} onPointerDown={() => setActive(index)} />
          ))}
        </div>
        {row && line && <i className="ch-cross" style={{ left: `${left}%` }} />}
        {row && (
          <p className="ch-tip" style={{ left: `clamp(64px, ${left}%, calc(100% - 64px))` }}>
            <b>{format(row)}</b>
            <small>{row.label}</small>
            {row.note && <small>{row.note}</small>}
          </p>
        )}
      </div>
      <div className="ch-days" aria-hidden="true">
        {labels.map((label, index) => (
          <span key={rows[index].key}>{label}</span>
        ))}
      </div>
    </div>
  )
}

export function ColumnChart({ rows, format }) {
  return (
    <Plot rows={rows} max={Math.max(...rows.map((row) => row.value))} format={format}>
      {(top, active) => (
        <div className="ch-columns">
          {rows.map((row, index) => (
            <span key={row.key} data-on={active === index || undefined}>
              <i style={{ height: `${(row.value / top) * 100}%` }} />
            </span>
          ))}
        </div>
      )}
    </Plot>
  )
}

// 값이 null인 날은 선을 끊는다
export function LineChart({ rows, format }) {
  return (
    <Plot rows={rows} max={Math.max(...rows.map((row) => row.value ?? 0))} format={(row) => (row.value === null ? '완료 없음' : format(row))} line>
      {(top, active) => {
        const x = (index) => ((index + 0.5) / rows.length) * 100
        const y = (value) => 100 - (value / top) * 100
        const path = rows
          .map((row, index) => (row.value === null ? '' : `${index === 0 || rows[index - 1].value === null ? 'M' : 'L'}${x(index)} ${y(row.value)}`))
          .join(' ')
        return (
          <>
            <svg className="ch-line" viewBox="0 0 100 100" preserveAspectRatio="none" aria-hidden="true">
              <path d={path} vectorEffect="non-scaling-stroke" />
            </svg>
            {rows.map(
              (row, index) =>
                row.value !== null &&
                (rows.length <= 14 || active === index) && (
                  <i key={row.key} className="ch-dot" style={{ left: `${x(index)}%`, top: `${y(row.value)}%` }} data-on={active === index || undefined} />
                ),
            )}
          </>
        )
      }}
    </Plot>
  )
}

export function BarList({ rows, format, max }) {
  const top = max ?? Math.max(...rows.map((row) => row.value), 1)
  return (
    <ul className="ch-bars">
      {rows.map((row) => (
        <li key={row.key} title={row.note ? `${row.label} · ${row.note}` : row.label}>
          <span>{row.label}</span>
          {row.note && <small>{row.note}</small>}
          <b>{format(row)}</b>
          <div data-track={max ? true : undefined}>
            <i style={{ width: `${(row.value / top) * 100}%` }} />
          </div>
        </li>
      ))}
    </ul>
  )
}

export function Donut({ rows, unit, caption }) {
  const [active, setActive] = useState(null)
  const total = rows.reduce((sum, row) => sum + row.value, 0)
  const shown = active === null ? { value: total, label: caption } : rows[active]
  const parts = rows.map((row, index) => ({
    length: (row.value / total) * RING_LENGTH,
    start: (rows.slice(0, index).reduce((sum, item) => sum + item.value, 0) / total) * RING_LENGTH,
  }))
  return (
    <div className="ch-donut" onPointerLeave={() => setActive(null)}>
      <svg viewBox="0 0 110 110" aria-hidden="true">
        {rows.map((row, index) => {
          const { length, start } = parts[index]
          // 조각 사이 2px 틈
          return (
            row.value > 0 && (
              <circle
                key={row.key}
                cx="55"
                cy="55"
                r={RING}
                data-step={index}
                data-dim={(active !== null && active !== index) || undefined}
                strokeDasharray={`${Math.max(1, length - (length < RING_LENGTH ? 1.4 : 0))} ${RING_LENGTH}`}
                strokeDashoffset={-start}
                transform="rotate(-90 55 55)"
                onPointerEnter={() => setActive(index)}
              />
            )
          )
        })}
        <text x="55" y="55" className="ch-donut-value">
          {shown.value.toLocaleString()}
          {unit}
        </text>
        <text x="55" y="69" className="ch-donut-label">
          {shown.label}
        </text>
      </svg>
      <ul>
        {rows.map((row, index) => (
          <li key={row.key} onPointerEnter={() => setActive(index)}>
            <i data-step={index} />
            <span>{row.label}</span>
            <b>
              {row.value.toLocaleString()}
              {unit} · {Math.round((row.value / total) * 100)}%
            </b>
          </li>
        ))}
      </ul>
    </div>
  )
}

// 제목, 표로 보기 전환, 빈 상태와 실패 안내를 맡는 카드
export function ChartCard({ title, summary, state, table, wide, children }) {
  const [asTable, setAsTable] = useState(false)
  return (
    <section className="cd-panel ch-card" data-wide={wide || undefined} aria-busy={state === 'loading'}>
      <div className="cd-panel-head">
        <h3>{title}</h3>
        {state === 'ready' && (
          <button type="button" aria-pressed={asTable} onClick={() => setAsTable(!asTable)}>
            {asTable ? '차트로 보기' : '표로 보기'}
          </button>
        )}
      </div>
      {state === 'loading' && <p className="cd-empty">불러오는 중입니다.</p>}
      {state === 'failed' && <p className="cd-empty">데이터를 불러오지 못했습니다.</p>}
      {state === 'empty' && <p className="cd-empty">{table.empty}</p>}
      {state === 'ready' && (
        <div className="ch-body">
          {summary && <p className="ch-summary">{summary}</p>}
          {asTable ? (
            <div className="ch-table">
              <table>
                <thead>
                  <tr>
                    {table.head.map((name) => (
                      <th key={name}>{name}</th>
                    ))}
                  </tr>
                </thead>
                <tbody>
                  {table.rows.map((cells) => (
                    <tr key={cells[0]}>
                      {cells.map((cell, index) => (
                        <td key={table.head[index]}>{cell}</td>
                      ))}
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          ) : (
            children
          )}
        </div>
      )}
    </section>
  )
}
