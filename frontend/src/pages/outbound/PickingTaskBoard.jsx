import { useCallback, useEffect, useRef, useState } from 'react'
import { Link } from 'react-router'
import { errorMessage } from '../../api/client.js'
import {
  completePicking,
  completePickingWave,
  createPickingWave,
  fetchPickingTasks,
  fetchPickingWave,
  removeWaveTask,
  resumePicking,
  startPicking,
  startPickingWave,
} from '../../api/outbound.js'
import { useAuth } from '../../auth/useAuth.js'
import { OUTBOUND_WORKERS, hasRole } from '../../auth/roles.js'
import { Empty, ErrorText, Loading } from '../../components/PageState.jsx'
import { useStatusCounts } from '../../components/useStatusCounts.js'
import PickingWaveCard from './PickingWaveCard.jsx'
import ShortReasonField from './ShortReasonField.jsx'
import { PRIORITY_LABELS, formatDateTime, stockPlace } from './status.js'
import './picking.css'

const PICKING_STATUS_LABELS = { PENDING: '대기', IN_PROGRESS: '진행 중', COMPLETED: '완료', ON_HOLD: '보류' }

// 피킹 작업 목록. 대기·진행 중인 작업을 위치 순서대로 보여 주고 시작·완료까지 처리한다.
function PickingTaskBoard({ onChanged }) {
  const { user } = useAuth()
  const canWork = hasRole(user, OUTBOUND_WORKERS)
  const [status, setStatus] = useState('PENDING')
  const [urgent, setUrgent] = useState(false)
  // 작업 번호순이 기본, 아니면 출고일 순
  const [byNumber, setByNumber] = useState(true)
  const [tasks, setTasks] = useState(null)
  const [page, setPage] = useState(0)
  const [totalPages, setTotalPages] = useState(0)
  const [error, setError] = useState('')
  // 처리하다 실패한 작업의 key와 오류. 그 작업 버튼 옆에 보여 준다
  const [failure, setFailure] = useState(null)
  const [busyId, setBusyId] = useState(null)
  const [waves, setWaves] = useState([])
  // 묶으려고 고른 작업 번호
  const [selected, setSelected] = useState([])
  // 라인별 입력값. 손대지 않은 라인은 할당 수량 그대로 보낸다.
  const [picks, setPicks] = useState({})

  const counts = useStatusCounts('/api/picking-tasks', ['PENDING', 'IN_PROGRESS', 'ON_HOLD'],
    { priority: urgent ? 'HIGH' : '' }, tasks)

  // 작업 목록과, 목록에 있는 작업이 속한 묶음을 함께 읽는다.
  const load = useCallback(async () => {
    const result = await fetchPickingTasks({ status, priority: urgent ? 'HIGH' : '', byNumber, page, size: 50 })
    const waveIds = [...new Set(result.content.map((task) => task.waveId).filter(Boolean))]
    return {
      tasks: result.content,
      totalPages: result.totalPages,
      waves: await Promise.all(waveIds.map(fetchPickingWave)),
    }
  }, [status, urgent, byNumber, page])

  const show = useCallback((result) => {
    setTasks(result.tasks)
    setWaves(result.waves)
    setSelected([])
    setTotalPages(result.totalPages)
    // 작업이 줄어 사라진 페이지에서 마지막 페이지로 이동
    setPage((current) => Math.min(current, Math.max(result.totalPages - 1, 0)))
  }, [])

  // 다른 목록을 읽기 전에 이전 목록 비우기
  const changeList = (nextStatus, nextPage, nextUrgent = urgent) => {
    setTasks(null)
    setWaves([])
    setSelected([])
    setFailure(null)
    setStatus(nextStatus)
    setUrgent(nextUrgent)
    setPage(nextPage)
  }

  useEffect(() => {
    let ignore = false
    load()
      .then((result) => {
        if (!ignore) {
          show(result)
          setError('')
        }
      })
      .catch((e) => !ignore && setError(e.message))
    return () => {
      ignore = true
    }
  }, [load, show])

  // 처리 중에 바뀐 필터를 알기 위한 최신 조회 함수
  const latestLoad = useRef(load)
  useEffect(() => {
    latestLoad.current = load
  }, [load])

  const pickOf = (line) => picks[line.id] ?? { quantity: String(line.allocatedQuantity), shortReason: '' }
  const setPick = (line, patch) =>
    setPicks((current) => ({ ...current, [line.id]: { ...pickOf(line), ...current[line.id], ...patch } }))
  // 완료한 라인의 입력만 지운다. 다른 작업에 적어 둔 수량은 남긴다.
  const clearPicks = (lineIds) =>
    setPicks((current) =>
      Object.fromEntries(Object.entries(current).filter(([id]) => !lineIds.includes(Number(id)))),
    )

  // 시작·완료 요청은 여기를 거치고, 끝나면 목록을 다시 읽는다.
  async function run(key, action) {
    setBusyId(key)
    setError('')
    setFailure(null)
    try {
      await action()
    } catch (e) {
      setFailure({ key, text: errorMessage(e) })
    }
    try {
      const current = latestLoad.current
      const result = await current()
      // 읽는 동안 필터가 바뀌었으면 옛 조건의 목록은 버린다
      if (latestLoad.current === current) {
        show(result)
      }
    } catch (e) {
      setError(e.message)
    }
    setBusyId(null)
    onChanged?.()
  }

  const toInput = (line) => {
    const pick = pickOf(line)
    return {
      pickingLineId: line.id,
      quantity: pick.quantity === '' ? null : Number(pick.quantity),
      shortReason: pick.shortReason.trim() || null,
    }
  }

  const finish = (task) =>
    run(task.id, async () => {
      await completePicking(task.id, task.lines.map(toInput))
      clearPicks(task.lines.map((line) => line.id))
    })

  const finishWave = (wave) =>
    run(`wave-${wave.id}`, async () => {
      const items = wave.walkLines.flatMap((walk) => walk.items)
      await completePickingWave(
        wave.id,
        items.map((item) => toInput({ id: item.pickingLineId, allocatedQuantity: item.allocatedQuantity })),
      )
      clearPicks(items.map((item) => item.pickingLineId))
    })

  const toggle = (taskId) =>
    setSelected(selected.includes(taskId) ? selected.filter((id) => id !== taskId) : [...selected, taskId])

  const singles = tasks?.filter((task) => !task.waveId)
  // 다른 사람이 먼저 처리해 카드가 사라졌으면 위에 보여 준다
  const failedCardShown =
    waves.some((wave) => failure?.key === `wave-${wave.id}`) || singles?.some((task) => failure?.key === task.id)
  const failureOf = (key) => failure?.key === key && <ErrorText className="pk-failure">{failure.text}</ErrorText>

  return (
    <section className="pk-board" aria-label="피킹 작업">
      <div className="pk-filters">
        <div className="ob-chips" role="group" aria-label="피킹 상태">
          <span className="pk-filter-label" aria-hidden="true">
            상태
          </span>
          {['PENDING', 'IN_PROGRESS', 'ON_HOLD'].map((value) => (
            <button
              key={value}
              type="button"
              className="ob-chip"
              aria-pressed={status === value}
              onClick={() => changeList(value, 0)}
            >
              {PICKING_STATUS_LABELS[value]}
              {counts[value] !== undefined && <b>{counts[value].toLocaleString('ko-KR')}</b>}
            </button>
          ))}
        </div>
        <div className="ob-chips" role="group" aria-label="피킹 우선순위">
          <span className="pk-filter-label" aria-hidden="true">
            우선순위
          </span>
          {[false, true].map((value) => (
            <button
              key={String(value)}
              type="button"
              className="ob-chip"
              aria-pressed={urgent === value}
              onClick={() => urgent !== value && changeList(status, 0, value)}
            >
              {value ? '긴급' : '전체'}
            </button>
          ))}
        </div>
        <label className="pk-sort">
          <span className="pk-filter-label">정렬</span>
          <select
            className="ob-input"
            value={byNumber ? 'number' : 'due'}
            onChange={(e) => {
              setTasks(null)
              setWaves([])
              setSelected([])
              setFailure(null)
              setPage(0)
              setByNumber(e.target.value === 'number')
            }}
          >
            <option value="number">작업 번호순</option>
            <option value="due">출고일 빠른순</option>
          </select>
        </label>
      </div>

      <ErrorText>{error}</ErrorText>
      {!failedCardShown && <ErrorText>{failure?.text}</ErrorText>}

      {!tasks ? (
        !error && <Loading />
      ) : tasks.length === 0 ? (
        <Empty>{PICKING_STATUS_LABELS[status]} 상태의 {urgent && '긴급 '}피킹 작업이 없습니다.</Empty>
      ) : (
        <>
          {canWork && selected.length >= 2 && (
            <div className="ob-actions">
              <button
                type="button"
                className="ob-btn ob-btn-primary"
                disabled={busyId === 'create-wave'}
                onClick={() => run('create-wave', () => createPickingWave(selected))}
              >
                {selected.length}건 묶기
              </button>
            </div>
          )}
          {waves.map((wave) => (
            <PickingWaveCard
              key={wave.id}
              wave={wave}
              canWork={canWork}
              busy={busyId === `wave-${wave.id}`}
              failure={failureOf(`wave-${wave.id}`)}
              pickOf={pickOf}
              setPick={setPick}
              onStart={() => run(`wave-${wave.id}`, () => startPickingWave(wave.id))}
              onComplete={() => finishWave(wave)}
              onRemove={(task) => run(`wave-${wave.id}`, () => removeWaveTask(wave.id, task.id))}
            />
          ))}
          {singles.map((task) => {
          // 시작 전에는 피킹 결과 열이 비어 있어 숨김
          const showPicked = task.pickingStatus !== 'PENDING'
          return (
          <article key={task.id} className="ob-card pk-task">
            <header className="pk-task-head">
              <h2>
                {canWork && task.pickingStatus === 'PENDING' && (
                  <input
                    type="checkbox"
                    className="pk-select"
                    aria-label={`작업 ${task.id} 묶기 선택`}
                    checked={selected.includes(task.id)}
                    onChange={() => toggle(task.id)}
                  />
                )}
                작업 #{task.id} · <Link to={`/outbound/orders/${task.outboundOrderId}`}>출고 #{task.outboundOrderId}</Link>
              </h2>
              <div className="pk-task-meta">
                <span>출고일 {formatDateTime(task.requestedDate)}</span>
                <span className="badge" data-tone={task.priority === 'HIGH' ? 'error' : undefined}>
                  {PRIORITY_LABELS[task.priority] ?? task.priority}
                </span>
              </div>
            </header>
            <div className="ob-table-wrap">
              <table className="ob-table">
                <thead>
                  <tr>
                    <th>동선 순서</th>
                    <th>위치</th>
                    <th>상품</th>
                    <th>LOT</th>
                    <th>유통기한</th>
                    <th>할당</th>
                    {showPicked && (
                      <>
                        <th>피킹</th>
                        <th>부족 사유</th>
                      </>
                    )}
                  </tr>
                </thead>
                <tbody>
                  {task.lines.map((line) => (
                    <tr key={line.id}>
                      <td>{line.pickSequence}</td>
                      <td>
                        {line.locationCode ? (
                          <span className="pk-place">
                            <b>{line.locationCode}</b>
                            <small>{line.warehouseName}</small>
                          </span>
                        ) : (
                          '-'
                        )}
                      </td>
                      <td>{line.productName}</td>
                      <td>{line.lotNumber ?? '-'}</td>
                      <td>{line.expirationDate ?? '-'}</td>
                      <td>{line.allocatedQuantity}</td>
                      {task.pickingStatus === 'IN_PROGRESS' && canWork ? (
                        <>
                          <td>
                            <input
                              className="ob-input pk-qty"
                              type="number"
                              min="0"
                              max={line.allocatedQuantity}
                              aria-label={`${stockPlace(line) ?? line.id} 피킹 수량`}
                              value={pickOf(line).quantity}
                              onChange={(e) => setPick(line, { quantity: e.target.value })}
                            />
                          </td>
                          <td className="ob-reason">
                            {Number(pickOf(line).quantity) < line.allocatedQuantity && (
                              <ShortReasonField
                                label={stockPlace(line) ?? line.id}
                                value={pickOf(line).shortReason}
                                onChange={(shortReason) => setPick(line, { shortReason })}
                              />
                            )}
                          </td>
                        </>
                      ) : (
                        showPicked && (
                        <>
                          <td>{line.quantity ?? '-'}</td>
                          <td>{line.shortReason ?? ''}</td>
                        </>
                        )
                      )}
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            {canWork && (
              <div className="ob-actions">
                {failureOf(task.id)}
                {task.pickingStatus === 'ON_HOLD' ? (
                  <button
                    type="button"
                    className="ob-btn ob-btn-primary"
                    disabled={busyId === task.id}
                    onClick={() => run(task.id, () => resumePicking(task.id))}
                  >
                    보류 해제
                  </button>
                ) : task.pickingStatus === 'PENDING' ? (
                  <button
                    type="button"
                    className="ob-btn ob-btn-primary"
                    disabled={busyId === task.id}
                    onClick={() => run(task.id, () => startPicking(task.id))}
                  >
                    피킹 시작
                  </button>
                ) : (
                  <button
                    type="button"
                    className="ob-btn ob-btn-primary"
                    disabled={busyId === task.id}
                    onClick={() => finish(task)}
                  >
                    피킹 완료
                  </button>
                )}
              </div>
            )}
          </article>
          )
          })}
        </>
      )}
      {totalPages > 1 && (
        <div className="ob-pager">
          <button type="button" className="ob-btn" disabled={page === 0} onClick={() => changeList(status, page - 1)}>
            이전
          </button>
          <span>
            {page + 1} / {totalPages}
          </span>
          <button
            type="button"
            className="ob-btn"
            disabled={page + 1 >= totalPages}
            onClick={() => changeList(status, page + 1)}
          >
            다음
          </button>
        </div>
      )}
      {!canWork && <p className="ob-muted">피킹 시작·완료는 출고관리 직원과 조직 관리자만 할 수 있습니다.</p>}
    </section>
  )
}

export default PickingTaskBoard
