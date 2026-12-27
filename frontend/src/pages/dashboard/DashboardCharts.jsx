// 대시보드 차트 묶음. 기간을 고르면 아래 차트가 함께 바뀐다
import { useEffect, useState } from 'react'
import { fetchReceivedByDate } from '../../api/hub.js'
import { fetchDailyProductivity, fetchPerformance, fetchProductivity, fetchShortReasons } from '../../api/outbound.js'
import { fetchLocations, fetchWarehouses } from '../../api/warehouse.js'
import { OUTBOUND_WORKERS, hasRole } from '../../auth/roles.js'
import { useAuth } from '../../auth/useAuth.js'
import { BarList, ChartCard, ColumnChart, Donut, LineChart } from './charts.jsx'
import { PERIODS, customerRows, formatSeconds, paceRows, periodOf, progressRows, reasonRows, receivedRows, shippedRows, storageRows, workerRows } from './chartData.js'

const amount = (row) => `${row.value.toLocaleString()}개`
const count = (row) => `${row.value.toLocaleString()}건`
const total = (rows, key = 'value') => (rows ?? []).reduce((sum, row) => sum + row[key], 0)

// 응답 하나를 차트 줄과 상태로 바꾼다
function resolve(result, toRows) {
  if (!result) {
    return { state: 'loading', rows: [] }
  }
  if (result.status === 'rejected') {
    return { state: 'failed', rows: [] }
  }
  const rows = toRows(result.value)
  return { state: rows.some((row) => row.value > 0) ? 'ready' : 'empty', rows }
}

async function loadLocations() {
  const warehouses = await fetchWarehouses()
  const pages = await Promise.all(warehouses.content.map((item) => fetchLocations(item.id)))
  return pages.flatMap((page) => page.content)
}

function DashboardCharts({ summary, summaryFailed }) {
  const { user } = useAuth()
  const canSeePicking = hasRole(user, OUTBOUND_WORKERS)
  const [days, setDays] = useState(14)
  const [data, setData] = useState({})
  const [received, setReceived] = useState(null)
  const [storage, setStorage] = useState(null)

  useEffect(() => {
    // 기간을 빠르게 바꿨을 때 늦게 온 응답은 버린다
    let ignore = false
    const { from, to } = periodOf(days)
    Promise.allSettled([
      fetchPerformance(from, to, 'DATE'),
      fetchPerformance(from, to, 'CUSTOMER'),
      ...(canSeePicking ? [fetchProductivity(from, to), fetchDailyProductivity(from, to), fetchShortReasons(from, to)] : []),
    ]).then(([shipped, customers, workers, pace, reasons]) => !ignore && setData({ shipped, customers, workers, pace, reasons }))
    return () => {
      ignore = true
    }
  }, [days, canSeePicking])

  // 거래 이력을 여러 쪽 읽어 느리므로 다른 차트와 따로 기다린다
  useEffect(() => {
    let ignore = false
    Promise.allSettled([fetchReceivedByDate(periodOf(days).from).then((totals) => ({ totals, days }))]).then(([result]) => !ignore && setReceived(result))
    return () => {
      ignore = true
    }
  }, [days])

  useEffect(() => {
    let ignore = false
    Promise.allSettled([loadLocations()]).then(([result]) => !ignore && setStorage(result))
    return () => {
      ignore = true
    }
  }, [])

  const progress = resolve(summary ? { status: 'fulfilled', value: summary } : summaryFailed ? { status: 'rejected' } : null, progressRows)
  const shelves = resolve(storage, storageRows)
  const arrived = resolve(received, (value) => receivedRows(value.totals, value.days))
  const shipped = resolve(data.shipped, shippedRows)
  const customers = resolve(data.customers, customerRows)
  const workers = resolve(data.workers, workerRows)
  const pace = resolve(data.pace, paceRows)
  const reasons = resolve(data.reasons, reasonRows)
  // 위치는 있고 모두 비어 있으면 0%로 보여 준다
  const shelfState = shelves.state === 'empty' && shelves.rows.length > 0 ? 'ready' : shelves.state

  return (
    <>
      <h2 className="ch-title">지금 현황</h2>
      <div className="ch-grid-2">
        <ChartCard
          title="처리 중인 출고"
          state={progress.state}
          table={{ head: ['단계', '건수'], rows: progress.rows.map((row) => [row.label, count(row)]), empty: '처리 중인 출고가 없습니다.' }}
        >
          <Donut rows={progress.rows} unit="건" caption="처리 중 주문" />
        </ChartCard>
        <ChartCard
          title="온도대별 보관 사용률"
          state={shelfState}
          table={{ head: ['온도대', '사용률', '사용 / 전체'], rows: shelves.rows.map((row) => [row.label, `${row.value}%`, row.note]), empty: '등록된 보관 위치가 없습니다.' }}
        >
          <BarList rows={shelves.rows} max={100} format={(row) => `${row.value}%`} />
        </ChartCard>
      </div>

      <div className="ch-title-row">
        <h2 className="ch-title">기간별 실적</h2>
        <div className="ch-periods" role="group" aria-label="조회 기간">
          {PERIODS.map((value) => (
            <button key={value} type="button" aria-pressed={days === value} onClick={() => setDays(value)}>
              최근 {value}일
            </button>
          ))}
        </div>
      </div>
      <div className="ch-grid-2">
        <ChartCard
          title="일별 입고 수량"
          state={arrived.state}
          summary={
            <>
              <strong>{total(arrived.rows).toLocaleString()}개</strong> 적치를 마친 수량
            </>
          }
          table={{ head: ['날짜', '수량'], rows: arrived.rows.map((row) => [row.label, amount(row)]), empty: '이 기간에 적치를 마친 입고가 없습니다.' }}
        >
          <ColumnChart rows={arrived.rows} format={amount} />
        </ChartCard>
        <ChartCard
          title="일별 출고 수량"
          state={shipped.state}
          summary={
            <>
              <strong>{total(shipped.rows).toLocaleString()}개</strong> 출고 {total(shipped.rows, 'orders').toLocaleString()}건
            </>
          }
          table={{ head: ['날짜', '수량', '건수'], rows: shipped.rows.map((row) => [row.label, amount(row), row.note]), empty: '이 기간에 확정된 출고가 없습니다.' }}
        >
          <ColumnChart rows={shipped.rows} format={amount} />
        </ChartCard>
        <ChartCard
          title="출고처별 출고 수량"
          wide={!canSeePicking}
          state={customers.state}
          table={{ head: ['출고처', '수량', '건수'], rows: customers.rows.map((row) => [row.label, amount(row), row.note]), empty: '이 기간에 확정된 출고가 없습니다.' }}
        >
          <BarList rows={customers.rows} format={amount} />
        </ChartCard>
        {canSeePicking && (
          <>
            <ChartCard
              title="피킹 평균 소요 시간"
              state={pace.state}
              summary="하루에 완료한 작업의 평균, 단위 분"
              table={{
                head: ['날짜', '평균 시간', '완료'],
                rows: pace.rows.map((row) => [row.label, row.value === null ? '-' : formatSeconds(row.seconds), row.note ?? '없음']),
                empty: '이 기간에 완료한 피킹이 없습니다.',
              }}
            >
              <LineChart rows={pace.rows} format={(row) => formatSeconds(row.seconds)} />
            </ChartCard>
            <ChartCard
              title="작업자별 피킹 완료"
              state={workers.state}
              table={{ head: ['작업자', '완료', '평균 시간'], rows: workers.rows.map((row) => [row.label, count(row), row.note]), empty: '이 기간에 완료한 피킹이 없습니다.' }}
            >
              <BarList rows={workers.rows} format={count} />
            </ChartCard>
            <ChartCard
              title="피킹 부족 사유"
              state={reasons.state}
              table={{ head: ['사유', '부족 수량', '피킹 항목'], rows: reasons.rows.map((row) => [row.label, amount(row), row.note]), empty: '이 기간에 부족하게 담은 피킹이 없습니다.' }}
            >
              <BarList rows={reasons.rows} format={amount} />
            </ChartCard>
          </>
        )}
      </div>
    </>
  )
}

export default DashboardCharts
