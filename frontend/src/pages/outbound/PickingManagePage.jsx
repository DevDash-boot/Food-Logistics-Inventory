import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import { errorMessage } from '../../api/client.js'
import {
  fetchAssignees,
  fetchDailyProductivity,
  fetchProductivity,
  fetchShortReasons,
  fetchSlowTasks,
  fetchStalledTasks,
  reassignPicking,
} from '../../api/outbound.js'
import { useAuth } from '../../auth/useAuth.js'
import { formatDateTime } from './status.js'
import './outbound.css'
import './picking.css'

const STAT_ROLES = ['OUTBOUND_STAFF', 'ORG_ADMIN']

// 초를 "3분 20초"로 바꾼다.
function formatSeconds(seconds) {
  const minutes = Math.floor(seconds / 60)
  return minutes > 0 ? `${minutes}분 ${seconds % 60}초` : `${seconds}초`
}

const percent = (rate) => `${Math.round(rate * 1000) / 10}%`

// 지역 시간 기준 날짜 문자열
function toDateInput(date) {
  const pad = (value) => String(value).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
}

// 피킹 통계와 이상 작업을 한 번에 본다. 담당자 재배정은 조직 관리자만 한다.
function PickingManagePage() {
  const { user } = useAuth()
  const roles = user?.roleCodes ?? []
  const canView = roles.some((code) => STAT_ROLES.includes(code))
  const isAdmin = roles.includes('ORG_ADMIN')

  const today = new Date()
  const [from, setFrom] = useState(toDateInput(new Date(today.getTime() - 6 * 86400000)))
  const [to, setTo] = useState(toDateInput(today))
  const [minutes, setMinutes] = useState(60)
  const [data, setData] = useState(null)
  const [daily, setDaily] = useState(null)
  const [error, setError] = useState('')
  const [reloadKey, setReloadKey] = useState(0)
  const [newAssignee, setNewAssignee] = useState({})
  const invalidRange = Boolean(from && to && from > to)
  const [assignees, setAssignees] = useState([])
  const [assigneeError, setAssigneeError] = useState('')

  // 담당자 후보 조회
  useEffect(() => {
    if (!isAdmin) return
    let ignore = false
    fetchAssignees()
      .then((rows) => !ignore && setAssignees(rows))
      .catch((e) => !ignore && setAssigneeError(e.message))
    return () => {
      ignore = true
    }
  }, [isAdmin])

  useEffect(() => {
    if (!canView || invalidRange) return
    // 조건을 빠르게 바꿨을 때 늦게 온 이전 응답은 버린다.
    let ignore = false
    Promise.all([
      fetchProductivity(from, to),
      fetchStalledTasks(minutes),
      fetchSlowTasks(from, to),
      fetchShortReasons(from, to),
    ])
      .then(([productivity, stalled, slow, shortReasons]) => {
        if (!ignore) {
          setData({ productivity, stalled, slow, shortReasons })
          setError('')
        }
      })
      .catch((e) => !ignore && setError(e.message))
    return () => {
      ignore = true
    }
  }, [canView, from, to, minutes, invalidRange, reloadKey])

  async function showDaily(worker) {
    setError('')
    try {
      setDaily({ worker, rows: await fetchDailyProductivity(from, to, worker.assigneeId) })
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  async function reassign(task) {
    const assigneeId = Number(newAssignee[task.taskId])
    if (!assigneeId) {
      setError('변경할 담당자를 선택해 주세요.')
      return
    }
    setError('')
    try {
      await reassignPicking(task.taskId, assigneeId)
      setNewAssignee({ ...newAssignee, [task.taskId]: '' })
      setReloadKey(reloadKey + 1)
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  if (!canView) {
    return <p className="ob-muted">피킹 관리는 출고관리 직원과 조직 관리자만 볼 수 있습니다.</p>
  }

  return (
    <div className="ol">
      <div className="ob-head">
        <div>
          <h1>피킹 관리</h1>
          <p className="ob-muted">작업자별 생산성과 오래 걸린 작업, 부족 사유를 봅니다.</p>
        </div>
        <Link to="/outbound/picking" className="ob-btn">
          피킹 작업으로
        </Link>
      </div>

      <div className="ob-filter">
        <label>
          완료일
          <input type="date" value={from} max={to || undefined} onChange={(e) => setFrom(e.target.value)} />
        </label>
        <label>
          ~
          <input type="date" value={to} min={from || undefined} onChange={(e) => setTo(e.target.value)} />
        </label>
        <label>
          방치 기준(분)
          <input
            type="number"
            min="1"
            value={minutes}
            onChange={(e) => setMinutes(Math.max(1, Number(e.target.value) || 1))}
          />
        </label>
      </div>

      {invalidRange && (
        <p className="form-error" role="alert">
          시작일은 종료일보다 늦을 수 없습니다.
        </p>
      )}
      {error && (
        <p className="form-error" role="alert">
          {error}
        </p>
      )}
      {assigneeError && (
        <p className="form-error" role="alert">
          담당자 목록을 불러오지 못했습니다. {assigneeError}
        </p>
      )}

      {!data ? (
        !error && !invalidRange && <p className="ob-muted">불러오는 중...</p>
      ) : (
        <div className="pk-manage">
          <section>
            <h2>작업자별 생산성</h2>
            {data.productivity.length === 0 ? (
              <p className="ob-empty">기간 안에 완료된 피킹이 없습니다.</p>
            ) : (
              <div className="ob-table-wrap">
                <table className="ob-table">
                  <thead>
                    <tr>
                      <th>작업자</th>
                      <th>완료 건수</th>
                      <th>평균 소요</th>
                      <th>부족률</th>
                      <th />
                    </tr>
                  </thead>
                  <tbody>
                    {data.productivity.map((row) => (
                      <tr key={row.assigneeId}>
                        <td>{row.assigneeName}</td>
                        <td>{row.completedCount}</td>
                        <td>{formatSeconds(row.averageSeconds)}</td>
                        <td>{percent(row.shortRate)}</td>
                        <td>
                          <button type="button" className="ob-btn" onClick={() => showDaily(row)}>
                            일자별
                          </button>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
            {daily && (
              <div className="ob-table-wrap">
                <h3>{daily.worker.assigneeName} 일자별 추이</h3>
                <table className="ob-table">
                  <thead>
                    <tr>
                      <th>날짜</th>
                      <th>완료 건수</th>
                      <th>평균 소요</th>
                      <th>부족률</th>
                    </tr>
                  </thead>
                  <tbody>
                    {daily.rows.map((row) => (
                      <tr key={row.date}>
                        <td>{row.date}</td>
                        <td>{row.completedCount}</td>
                        <td>{row.completedCount ? formatSeconds(row.averageSeconds) : '-'}</td>
                        <td>{row.completedCount ? percent(row.shortRate) : '-'}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </section>

          <section>
            <h2>방치된 진행 중 작업 ({minutes}분 이상)</h2>
            {data.stalled.length === 0 ? (
              <p className="ob-empty">방치된 작업이 없습니다.</p>
            ) : (
              <div className="ob-table-wrap">
                <table className="ob-table">
                  <thead>
                    <tr>
                      <th>작업</th>
                      <th>담당자</th>
                      <th>시작</th>
                      <th>경과</th>
                      {isAdmin && <th>담당자 변경</th>}
                    </tr>
                  </thead>
                  <tbody>
                    {data.stalled.map((task) => (
                      <tr key={task.taskId}>
                        <td>
                          #{task.taskId} (<Link to={`/outbound/orders/${task.outboundOrderId}`}>출고 #{task.outboundOrderId}</Link>)
                        </td>
                        <td>{task.assigneeName}</td>
                        <td>{formatDateTime(task.startedAt)}</td>
                        <td>{task.elapsedMinutes}분</td>
                        {isAdmin && (
                          <td>
                            <select
                              className="ob-input pk-assignee"
                              aria-label={`작업 ${task.taskId} 새 담당자`}
                              value={newAssignee[task.taskId] ?? ''}
                              onChange={(e) => setNewAssignee({ ...newAssignee, [task.taskId]: e.target.value })}
                            >
                              <option value="">담당자 선택</option>
                              {assignees.map((assignee) => (
                                <option key={assignee.id} value={assignee.id}>
                                  {assignee.name}
                                </option>
                              ))}
                            </select>{' '}
                            <button type="button" className="ob-btn" onClick={() => reassign(task)}>
                              변경
                            </button>
                          </td>
                        )}
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </section>

          <section>
            <h2>평균보다 오래 걸린 작업</h2>
            {data.slow.length === 0 ? (
              <p className="ob-empty">기간 안에 지연된 작업이 없습니다.</p>
            ) : (
              <div className="ob-table-wrap">
                <table className="ob-table">
                  <thead>
                    <tr>
                      <th>작업</th>
                      <th>담당자</th>
                      <th>완료</th>
                      <th>소요</th>
                      <th>평균</th>
                    </tr>
                  </thead>
                  <tbody>
                    {data.slow.map((task) => (
                      <tr key={task.taskId}>
                        <td>
                          #{task.taskId} (<Link to={`/outbound/orders/${task.outboundOrderId}`}>출고 #{task.outboundOrderId}</Link>)
                        </td>
                        <td>{task.assigneeName}</td>
                        <td>{formatDateTime(task.completedAt)}</td>
                        <td>{formatSeconds(task.durationSeconds)}</td>
                        <td>{formatSeconds(task.averageSeconds)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </section>

          <section>
            <h2>부족 사유 통계</h2>
            {data.shortReasons.length === 0 ? (
              <p className="ob-empty">기간 안에 부족 피킹이 없습니다.</p>
            ) : (
              <div className="ob-table-wrap">
                <table className="ob-table">
                  <thead>
                    <tr>
                      <th>사유</th>
                      <th>건수</th>
                      <th>부족 수량</th>
                    </tr>
                  </thead>
                  <tbody>
                    {data.shortReasons.map((row) => (
                      <tr key={row.reason}>
                        <td>{row.reason}</td>
                        <td>{row.lineCount}</td>
                        <td>{row.shortQuantity}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </section>
        </div>
      )}
    </div>
  )
}

export default PickingManagePage
