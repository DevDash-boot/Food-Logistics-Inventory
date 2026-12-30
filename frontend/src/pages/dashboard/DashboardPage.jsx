// 대시보드: 전체 요약, 확인할 일, 영역별 현황, 차트, 구독과 게시판
import { Link } from 'react-router'
import { useAuth } from '../../auth/useAuth.js'
import { targetLabel } from '../board/labels.js'
import DashboardCharts from './DashboardCharts.jsx'
import RecentWork from './RecentWork.jsx'
import { SUBSCRIPTION_LABELS, inboundStages, outboundStages, returnStages, stockStages, today } from './flow.js'
import { useDashboardData } from './useDashboardData.js'
import './dashboard.css'

const show = (value, unit = '') => (value == null ? '-' : `${value.toLocaleString('ko-KR')}${unit}`)
const sum = (stages) => (stages.some((stage) => stage.value == null) ? null : stages.reduce((total, stage) => total + stage.value, 0))
// 오늘 끝낸 칸을 뺀 처리 중 건수
const openSum = (stages) => sum(stages.filter((stage) => !stage.done))
const day = (value) => value.slice(0, 10).replaceAll('-', '.')

// 0이 아닌데 0%로 보이지 않게 표시
const percentText = (value, total) => (value > 0 && value / total < 0.01 ? '1% 미만' : `${Math.round((value / total) * 100)}%`)

// 요약 카드 아이콘 그림
const ICONS = {
  stock: 'M4 7l8-4 8 4v10l-8 4-8-4V7zm0 0l8 4 8-4M12 11v10',
  inbound: 'M12 3v11m-4-4l4 4 4-4M4 15v5h16v-5',
  outbound: 'M12 15V4m-4 4l4-4 4 4M4 15v5h16v-5',
  progress: 'M20 12a8 8 0 1 1-3-6.2M20 4v5h-5',
  returns: 'M9 7L4 12l5 5M4 12h11a5 5 0 0 0 0-10',
  subscription: 'M3 6h18v12H3zM3 10h18',
}

// 갈 화면이 있는 카드만 링크로 만든다
function Kpi({ label, value, note, to, tone, icon }) {
  const Tag = to ? Link : 'div'
  return (
    <Tag to={to} className="kpi" data-tone={tone}>
      {icon && (
        <i className="cd-icon" data-icon={icon} aria-hidden="true">
          <svg viewBox="0 0 24 24">
            <path d={ICONS[icon]} />
          </svg>
        </i>
      )}
      <small>{label}</small>
      <strong>{value}</strong>
      {note && <span>{note}</span>}
    </Tag>
  )
}

// 한 영역의 단계별 값. 입고와 출고는 합계에서 오늘 끝낸 건수를 뺀다
function AreaPanel({ title, unit, stages, inProgress, share, extra }) {
  const total = stages.reduce((result, stage) => result + (stage.value ?? 0), 0)
  const headline = inProgress ? `처리 중 ${show(openSum(stages), unit)}` : `전체 ${show(sum(stages), unit)}`
  return (
    <section className="cd-panel">
      <div className="cd-panel-head">
        <h2>{title}</h2>
        <span>
          {headline}
          {extra && ` · ${extra}`}
        </span>
      </div>
      <div className="cd-stages">
        {stages.map(({ label, value, notes, to, done }) => {
          const Tag = to ? Link : 'div'
          return (
            <Tag key={label} to={to} className="cd-stage" data-done={done}>
              <small>{label}</small>
              <strong>{show(value)}</strong>
              <i style={{ '--level': `${total ? (value / total) * 100 : 0}%` }} />
              {share && total > 0 && value != null && <span>전체의 {percentText(value, total)}</span>}
              {notes?.map((note) => (
                <span key={note}>{note}</span>
              ))}
            </Tag>
          )
        })}
      </div>
    </section>
  )
}

function SubscriptionPanel({ subscription }) {
  return (
    <section className="cd-panel">
      <div className="cd-panel-head">
        <h2>구독·결제</h2>
        {subscription && <span>{SUBSCRIPTION_LABELS[subscription.status]}</span>}
        <Link to="/subscription">전체 보기</Link>
      </div>
      {subscription ? (
        <dl className="cd-facts">
          <dt>요금제</dt>
          <dd>{subscription.planName}</dd>
          <dt>월 요금</dt>
          <dd>{show(subscription.monthlyPrice, '원')}</dd>
          <dt>이용 기간</dt>
          <dd>{subscription.currentPeriodEnd ? `${day(subscription.currentPeriodStart)} ~ ${day(subscription.currentPeriodEnd)}` : '-'}</dd>
          <dt>다음 결제일</dt>
          <dd>{subscription.nextBillingAt ? day(subscription.nextBillingAt) : '-'}</dd>
        </dl>
      ) : (
        <p className="cd-empty">{subscription === null ? '구독 중인 요금제가 없습니다.' : '구독 정보를 아직 읽지 못했습니다.'}</p>
      )}
    </section>
  )
}

// 목록이 비었을 때의 안내. 읽기 전이거나 실패한 목록은 없다고 말하지 않는다
const listNote = (list, failed, emptyText) =>
  list ? emptyText : failed ? '불러오지 못했습니다.' : '불러오는 중...'

function DashboardPage() {
  const { user } = useAuth()
  const { summary, shipped, inbound, received, stock, fillRate, returns, holds, disposals, subscription, pinned, notices, open, stalled, partials, shortStocks, recentInbound, recentOutbound, isOutboundWorker, failed } =
    useDashboardData()

  const inboundFlow = inboundStages(inbound, received)
  const outboundFlow = outboundStages(summary, shipped)

  const kpis = [
    { label: '전체 재고', icon: 'stock', value: show(stock?.total, '개'), to: '/inventory' },
    { label: '오늘 입고', icon: 'inbound', value: show(received?.orders, '건'), note: received && show(received.quantity, '개'), tone: 'info', to: '/inbound/inspection?status=COMPLETED' },
    { label: '오늘 출고', icon: 'outbound', value: show(shipped?.orders, '건'), note: shipped && show(shipped.quantity, '개'), tone: 'ok', to: '/outbound' },
    { label: '처리 중 입출고', icon: 'progress', value: show(openSum([...inboundFlow, ...outboundFlow]), '건'), to: '/outbound' },
    { label: '처리할 반품', icon: 'returns', value: show(returns && returns.REQUESTED + returns.INSPECTING, '건'), tone: 'warn', to: '/returns' },
    { label: '구독', icon: 'subscription', value: subscription === undefined ? '-' : (subscription?.planName ?? '없음'), to: '/subscription' },
  ]

  // 고정 공지를 앞에 두고 남는 자리는 최근 공지
  const noticeRows = pinned && notices && [...pinned, ...notices.content.filter((post) => !post.pinned)].slice(0, 4)

  const alert = (count) => (count ? 'error' : undefined)
  const checks = [
    { label: '납기 지난 출고', count: summary?.overdue, to: '/outbound?due=OVERDUE', tone: alert(summary?.overdue) },
    ...(isOutboundWorker
      ? [
          { label: '1시간 넘게 방치된 피킹', count: stalled?.length, to: '/outbound/picking/manage', tone: alert(stalled?.length) },
          { label: '하루 넘은 부분 할당', count: partials?.length, to: '/outbound/picking/manage', tone: partials?.length ? 'warn' : undefined },
          { label: '덜 담아 실사할 재고', count: shortStocks?.length, to: '/outbound/picking/manage', tone: shortStocks?.length ? 'warn' : undefined },
        ]
      : []),
    { label: '입고 격리 처리 대기', count: holds, to: '/inbound/quality-holds', tone: alert(holds) },
    { label: '만료 재고', count: stock?.expiredRows, to: '/inventory?status=EXPIRED', tone: alert(stock?.expiredRows) },
    // 폐기 승인 화면이 없어 만료 재고 목록으로
    { label: '폐기 승인 대기', count: disposals, to: '/inventory?status=EXPIRED', tone: disposals ? 'warn' : undefined },
    { label: '처리 중인 인수인계', count: open?.totalElements, to: '/board/handovers' },
  ]

  return (
    <div className="cd">
      <header className="cd-head">
        <div>
          <h1>콜드체인 운영 현황</h1>
          <p>
            {user.organizationName} · {today()}
          </p>
        </div>
        <p className="cd-today">
          오늘 출고 예정 <strong>{show(summary?.todayScheduled)}</strong>건
          <span>
            긴급 대기 {show(summary?.urgentPending)}건 · 오늘 피킹 완료 {show(summary?.todayPickingCompleted)}건
          </span>
        </p>
      </header>

      {failed.length > 0 && (
        <p className="form-error cd-error" role="alert">
          {failed.join(', ')} 데이터를 불러오지 못했습니다.
        </p>
      )}

      <h2 className="ch-title">전체 현황</h2>
      <section className="kpis cd-kpis" aria-label="전체 요약">
        {kpis.map((kpi) => (
          <Kpi key={kpi.label} {...kpi} />
        ))}
      </section>

      <h2 className="ch-title">확인할 일</h2>
      <section className="kpis cd-kpis cd-checks" aria-label="확인할 일">
        {checks.map(({ count, ...check }) => (
          <Kpi key={check.label} {...check} value={show(count, '건')} />
        ))}
      </section>

      <div className="cd-grid">
        <AreaPanel title="입고" unit="건" stages={inboundFlow} inProgress />
        <AreaPanel title="출고" unit="건" stages={outboundFlow} inProgress />
        <AreaPanel title="재고" unit="개" stages={stockStages(stock)} share extra={fillRate != null && `창고 사용률 ${fillRate}%`} />
        <AreaPanel title="반품" unit="건" stages={returnStages(returns)} />
      </div>

      <RecentWork
        inbound={recentInbound}
        outbound={recentOutbound}
        emptyText={(list, name, text) => listNote(list, failed.includes(name), text)}
      />

      <DashboardCharts summary={summary} summaryFailed={failed.includes('출고 현황')} />

      <div className="cd-grid cd-grid-3">
        <SubscriptionPanel subscription={subscription} />
        <section className="cd-panel">
          <div className="cd-panel-head">
            <h2>공지</h2>
            <Link to="/board/notices">전체 보기</Link>
          </div>
          <ul className="cd-list">
            {noticeRows?.map((post) => (
              <li key={post.id}>
                <Link to={`/board/notices/${post.id}`}>
                  {post.pinned && <span className="cd-pin" role="img" aria-label="고정" />}
                  <span className="cd-tag">{targetLabel(post, true)}</span>
                  {post.title}
                </Link>
              </li>
            ))}
            {!noticeRows?.length && (
              <li className="cd-empty">{listNote(noticeRows, failed.includes('공지'), '등록된 공지가 없습니다.')}</li>
            )}
          </ul>
        </section>
        <section className="cd-panel">
          <div className="cd-panel-head">
            <h2>처리 중인 인수인계</h2>
            <Link to="/board/handovers">전체 보기</Link>
          </div>
          <ul className="cd-list">
            {open?.content.slice(0, 4).map((post) => (
              <li key={post.id}>
                <Link to={`/board/handovers/${post.id}`}>
                  <span className="cd-tag">{targetLabel(post, false)}</span>
                  {post.title}
                </Link>
              </li>
            ))}
            {!open?.content.length && (
              <li className="cd-empty">{listNote(open, failed.includes('인수인계'), '처리 중인 인수인계가 없습니다.')}</li>
            )}
          </ul>
        </section>
      </div>
    </div>
  )
}

export default DashboardPage
