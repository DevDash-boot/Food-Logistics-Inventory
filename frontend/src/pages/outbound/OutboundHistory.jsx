import { Empty, ErrorText } from '../../components/PageState.jsx'
import { HISTORY_LABELS, formatDateTime, readableSummary } from './status.js'

// 출고 요청과 피킹 작업의 진행 이력. history가 null이면 읽지 못한 것이다
function OutboundHistory({ history }) {
  return (
    <section className="ob-section">
      <h2>진행 이력</h2>
      {!history ? (
        <ErrorText>진행 이력을 불러오지 못했습니다.</ErrorText>
      ) : history.length === 0 ? (
        <Empty>남은 이력이 없습니다.</Empty>
      ) : (
        <ol className="ob-history">
          {history.map((item) => (
            <li key={item.id}>
              <time>{formatDateTime(item.createdAt)}</time>
              <div>
                <b>{HISTORY_LABELS[item.action] ?? item.action}</b> <span className="ob-muted">{item.actorName}</span>
                <p>{readableSummary(item.summary)}</p>
              </div>
            </li>
          ))}
        </ol>
      )}
    </section>
  )
}

export default OutboundHistory
