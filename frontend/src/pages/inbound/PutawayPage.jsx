import { Empty, ErrorText, Loading } from '../../components/PageState.jsx'
import { Link, useSearchParams } from 'react-router'
import { fetchTasks } from '../../api/putaway.js'
import { useResource } from './useResource.js'
import { useState } from 'react'
import { useStatusCounts } from '../../components/useStatusCounts.js'
import { storage } from './receiving.js'
import { taskStates, timeLabel, units } from './putaway.js'
import './inbound.css'
import './putaway.css'

export default function PutawayPage() {
  const [params, setParams] = useSearchParams()
  const query = {
    orderId: params.get('orderId') || '',
    productId: params.get('productId') || '',
    status: params.get('status') || '',
    sort: params.get('sort') || 'id,desc',
    page: Math.max(0, parseInt(params.get('page'), 10) || 0),
    size: 10,
  }

  // 새로고침 때 건수 재조회
  const [revision, setRevision] = useState(0)
  const counts = useStatusCounts('/api/putaway-tasks', ['PENDING', 'IN_PROGRESS', 'ON_HOLD', 'COMPLETED'],
    { orderId: query.orderId, productId: query.productId }, revision)

  function change(values) {
    const next = new URLSearchParams()
    for (const [key, value] of Object.entries({ ...query, page: 0, ...values })) {
      if (value && key !== 'size') next.set(key, value)
    }
    setParams(next)
  }

  function search(event) {
    event.preventDefault()
    change(Object.fromEntries(new FormData(event.currentTarget)))
  }

  return (
    <div className="inbound putaway">
      <h1>적치 작업</h1>
      <p>입고 확정 시 합격한 LOT마다 작업이 생성됩니다. 작업 번호를 선택해 적치를 진행하세요.</p>
      <div className="inbound-filters">
        <div role="group" aria-label="적치 상태">
          {['', 'PENDING', 'IN_PROGRESS', 'ON_HOLD', 'COMPLETED'].map((status) => (
            <button key={status} aria-pressed={query.status === status} onClick={() => change({ status })}>
              {status ? taskStates[status].label : '전체'}
              {counts[status] !== undefined && <b>{counts[status].toLocaleString('ko-KR')}</b>}
            </button>
          ))}
        </div>
        <form key={params.toString()} onSubmit={search} onReset={(e) => {
          e.preventDefault()
          e.currentTarget.elements.orderId.value = ''
          e.currentTarget.elements.productId.value = ''
          setParams({})
        }}>
          <label>입고 번호<input name="orderId" inputMode="numeric" pattern="[1-9][0-9]*" maxLength={19} defaultValue={query.orderId} /></label>
          <label>상품 번호<input name="productId" inputMode="numeric" pattern="[1-9][0-9]*" maxLength={19} defaultValue={query.productId} /></label>
          <button type="submit">검색</button>
          <button type="reset">초기화</button>
        </form>
      </div>
      <TaskList key={params.toString()} query={query} search={params.toString()} change={change}
        onReload={() => setRevision((value) => value + 1)} />
    </div>
  )
}

function TaskList({ query, search, change, onReload }) {
  const { data, error, reload } = useResource(fetchTasks, query)
  return (
    <>
      <div className="inbound-toolbar">
        <strong aria-live="polite">{data && '총 ' + data.totalElements.toLocaleString('ko-KR') + '건'}</strong>
        <div className="receiving-actions">
          <select aria-label="정렬 기준" value={query.sort} onChange={(e) => change({ sort: e.target.value })}>
            <option value="id,desc">최신순</option>
            <option value="id,asc">오래된순</option>
            <option value="remainingQuantity,desc">잔량 많은순</option>
            <option value="plannedQuantity,desc">예정 수량 많은순</option>
          </select>
          <button onClick={() => { reload(); onReload() }}>새로고침</button>
        </div>
      </div>
      {error ? <ErrorText onRetry={reload}>{error}</ErrorText>
        : !data ? <Loading />
        : !data.content.length ? <Empty>
          {query.page ? <button onClick={() => change({ page: 0 })}>첫 페이지로 돌아가기</button>
            : query.orderId || query.productId || query.status ? '조건에 맞는 적치 작업이 없습니다.' : '생성된 적치 작업이 없습니다.'}
        </Empty>
        : <>
          <table aria-label="적치 작업 목록">
            <thead><tr>
              <th>작업 / 입고</th><th>상품 / LOT</th><th>상태</th><th>완료 / 예정</th><th>잔량</th><th>담당자 / 생성 일시</th>
            </tr></thead>
            <tbody>
              {data.content.map((task) => {
                const state = taskStates[task.status]
                return (
                  <tr key={task.taskId}>
                    <td data-label="작업 / 입고"><div>
                      <Link to={String(task.taskId) + (search ? '?' + search : '')}><strong>작업 #{task.taskId}</strong></Link>
                      <small>입고 #{task.inboundOrderId}</small>
                    </div></td>
                    <td data-label="상품 / LOT"><div>
                      <strong>{task.productName}</strong>
                      <small>{task.lotNumber} · {storage[task.storageType]}</small>
                    </div></td>
                    <td data-label="상태"><span className="badge" data-tone={state?.tone}>{state?.label ?? task.status}</span></td>
                    <td data-label="완료 / 예정"><div>
                      {units(task.completedQuantity)} / {units(task.plannedQuantity)}
                      <progress aria-label={'작업 #' + task.taskId + ' 진행률'} value={task.completedQuantity} max={task.plannedQuantity} />
                    </div></td>
                    <td data-label="잔량"><strong>{units(task.remainingQuantity)}</strong></td>
                    <td data-label="담당자 / 생성 일시"><div>{task.assigneeName || '미배정'}<small>{timeLabel(task.createdAt)}</small></div></td>
                  </tr>
                )
              })}
            </tbody>
          </table>
          {data.totalPages > 1 && <nav className="inbound-pages" aria-label="적치 목록 페이지">
            <button disabled={query.page === 0} onClick={() => change({ page: query.page - 1 })}>이전</button>
            {query.page + 1} / {data.totalPages}
            <button disabled={query.page + 1 >= data.totalPages} onClick={() => change({ page: query.page + 1 })}>다음</button>
          </nav>}
        </>}
    </>
  )
}
