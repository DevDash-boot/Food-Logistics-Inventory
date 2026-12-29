import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import { errorMessage } from '../../api/client.js'
import {
  fetchAssignees,
  fetchDailyProductivity,
  fetchFailReasons,
  fetchPartialAllocations,
  fetchProductivity,
  fetchShortReasons,
  fetchShortStocks,
  fetchSlowTasks,
  fetchStalledTasks,
  reassignPicking,
} from '../../api/outbound.js'
import { ADMIN, hasRole } from '../../auth/roles.js'
import { useAuth } from '../../auth/useAuth.js'
import { Empty, ErrorText, Loading } from '../../components/PageState.jsx'
import CutoffSetting from './CutoffSetting.jsx'
import { formatDateTime, toDateInput } from './status.js'
import './outbound.css'
import './picking.css'

// 초를 "3분 20초"로 바꾼다.
function formatSeconds(seconds) {
  const minutes = Math.floor(seconds / 60)
  return minutes > 0 ? `${minutes}분 ${seconds % 60}초` : `${seconds}초`
}

// 분을 "2일 3시간"으로 바꾼다.
function formatElapsed(minutes) {
  const hours = Math.floor(minutes / 60)
  return hours >= 24 ? `${Math.floor(hours / 24)}일 ${hours % 24}시간` : `${hours}시간 ${minutes % 60}분`
}

const percent = (rate) => `${Math.round(rate * 1000) / 10}%`

// 표가 비었을 때의 안내. 읽지 못했으면 오류를 보여 준다
function NoRows({ rows, children }) {
  return rows ? <Empty>{children}</Empty> : <ErrorText>불러오지 못했습니다. 잠시 뒤 다시 열어 주세요.</ErrorText>
}

// 피킹 통계와 이상 작업을 한 번에 본다. 담당자 재배정은 조직 관리자만 한다.
function PickingManagePage() {
  const { user } = useAuth()
  const isAdmin = hasRole(user, ADMIN)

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
  // 담당자를 바꾸지 못한 작업과 오류
  const [reassignError, setReassignError] = useState(null)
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
    if (invalidRange) return
    // 조건을 빠르게 바꿨을 때 늦게 온 이전 응답은 버린다.
    let ignore = false
    Promise.allSettled([
      fetchProductivity(from, to),
      fetchStalledTasks(minutes),
      fetchSlowTasks(from, to),
      fetchShortReasons(from, to),
      fetchShortStocks(),
      fetchPartialAllocations(),
      fetchFailReasons(from, to),
    ])
      .then((results) => {
        if (!ignore) {
          // 한 영역이 실패해도 나머지는 보여 준다. 읽지 못한 값은 null이다
          const [productivity, stalled, slow, shortReasons, shortStocks, partials, failReasons] = results.map(
            (result) => (result.status === 'fulfilled' ? result.value : null),
          )
          setData({ productivity, stalled, slow, shortReasons, shortStocks, partials, failReasons })
          setError('')
        }
      })
    return () => {
      ignore = true
    }
  }, [from, to, minutes, invalidRange, reloadKey])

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
      setReassignError({ taskId: task.taskId, text: '변경할 담당자를 선택해 주세요.' })
      return
    }
    setReassignError(null)
    try {
      await reassignPicking(task.taskId, assigneeId)
      setNewAssignee({ ...newAssignee, [task.taskId]: '' })
      setReloadKey(reloadKey + 1)
    } catch (e) {
      setReassignError({ taskId: task.taskId, text: errorMessage(e) })
    }
  }

  return (
    <div className="ol">
      <div className="ob-head">
        <div>
          <h1>피킹 관리</h1>
          <p className="ob-muted">작업자별 생산성과 오래 걸린 작업, 부족 사유와 확인할 재고를 봅니다.</p>
        </div>
        <Link to="/outbound/picking" className="ob-btn">
          피킹 작업으로
        </Link>
      </div>

      <CutoffSetting canChange={isAdmin} />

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

      <ErrorText>{invalidRange && '시작일은 종료일보다 늦을 수 없습니다.'}</ErrorText>
      <ErrorText>{error}</ErrorText>
      <ErrorText>{assigneeError && `담당자 목록을 불러오지 못했습니다. ${assigneeError}`}</ErrorText>

      {!data ? (
        !error && !invalidRange && <Loading />
      ) : (
        <div className="pk-manage">
          <section>
            <h2>작업자별 생산성</h2>
            {!data.productivity?.length ? (
              <NoRows rows={data.productivity}>기간 안에 완료된 피킹이 없습니다.</NoRows>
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
              <div className="ob-table-wrap pk-daily">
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
            {!data.stalled?.length ? (
              <NoRows rows={data.stalled}>방치된 작업이 없습니다.</NoRows>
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
                            {reassignError?.taskId === task.taskId && <ErrorText>{reassignError.text}</ErrorText>}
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
            {!data.slow?.length ? (
              <NoRows rows={data.slow}>기간 안에 지연된 작업이 없습니다.</NoRows>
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
            {!data.shortReasons?.length ? (
              <NoRows rows={data.shortReasons}>기간 안에 부족 피킹이 없습니다.</NoRows>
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

          <section>
            <h2>검수 불합격 통계</h2>
            <p className="ob-muted">위에서 고른 기간에 검수한 불합격을 사유별로 셉니다.</p>
            {!data.failReasons?.length ? (
              <NoRows rows={data.failReasons}>기간 안에 검수 불합격이 없습니다.</NoRows>
            ) : (
              <div className="ob-table-wrap">
                <table className="ob-table">
                  <thead>
                    <tr>
                      <th>사유</th>
                      <th>건수</th>
                    </tr>
                  </thead>
                  <tbody>
                    {data.failReasons.map((row) => (
                      <tr key={row.reason}>
                        <td>{row.reason}</td>
                        <td>{row.count}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </section>

          <section>
            <h2>실사할 재고</h2>
            <p className="ob-muted">
              덜 담은 수량은 출고 확정이나 할당 해제 뒤 출고 가능 재고로 돌아갑니다. 파손·분실이면 다시 할당되지 않게
              실사로 수량을 맞춰 주세요. 실사를 완료하면 목록에서 빠집니다. 하나도 담지 못해 할당을 해제한 요청은 나오지 않으니
              바로 실사해 주세요.
            </p>
            {!data.shortStocks?.length ? (
              <NoRows rows={data.shortStocks}>실사할 재고가 없습니다.</NoRows>
            ) : (
              <div className="ob-table-wrap">
                <table className="ob-table">
                  <thead>
                    <tr>
                      <th>상품</th>
                      <th>LOT</th>
                      <th>위치</th>
                      <th>덜 담은 수량</th>
                      <th>출고 가능</th>
                      <th>사유</th>
                      <th>마지막 피킹</th>
                    </tr>
                  </thead>
                  <tbody>
                    {data.shortStocks.map((stock) => (
                      <tr key={stock.inventoryBalanceId}>
                        <td>{stock.productName}</td>
                        <td>{stock.lotNumber}</td>
                        <td>
                          {stock.warehouseName} {stock.locationCode}
                        </td>
                        <td>{stock.shortQuantity}</td>
                        <td>{stock.availableQuantity}</td>
                        <td>{stock.reasons.join(', ')}</td>
                        <td>{formatDateTime(stock.lastPickedAt)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </section>

          <section>
            <h2>하루 넘은 부분 할당</h2>
            <p className="ob-muted">
              재고 일부만 잡고 기다리는 요청입니다. 이틀이 지나면 자동으로 풀고, 전부 할당할 수 있는 요청부터 다시
              할당합니다. 급하면 한쪽을 직접 해제하고 다시 할당해 주세요.
            </p>
            {!data.partials?.length ? (
              <NoRows rows={data.partials}>오래 기다리는 부분 할당이 없습니다.</NoRows>
            ) : (
              <div className="ob-table-wrap">
                <table className="ob-table">
                  <thead>
                    <tr>
                      <th>출고 요청</th>
                      <th>출고처</th>
                      <th>출고일</th>
                      <th>잡은 수량</th>
                      <th>경과</th>
                    </tr>
                  </thead>
                  <tbody>
                    {data.partials.map((order) => (
                      <tr key={order.outboundOrderId}>
                        <td>
                          <Link to={`/outbound/orders/${order.outboundOrderId}`}>출고 #{order.outboundOrderId}</Link>
                        </td>
                        <td>{order.customerName}</td>
                        <td>{formatDateTime(order.requestedDate)}</td>
                        <td>{order.allocatedQuantity}</td>
                        <td>{formatElapsed(order.elapsedMinutes)}</td>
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
