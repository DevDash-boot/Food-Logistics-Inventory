import { Fragment } from 'react'
import { Link } from 'react-router'
import ShortReasonField from './ShortReasonField.jsx'
import { stockPlace } from './status.js'

// 묶음 한 장. 창고·위치·LOT별로 합친 순서대로 보여 주고 입력은 출고 요청별로 받는다.
function PickingWaveCard({ wave, canWork, busy, failure, pickOf, setPick, onStart, onComplete, onRemove }) {
  const editing = wave.status === 'IN_PROGRESS' && canWork

  return (
    <article className="ob-card pk-task">
      <header className="pk-task-head">
        <h2>묶음 #{wave.id}</h2>
        <span className="badge">작업 {wave.tasks.length}건</span>
      </header>

      <ul className="pk-wave-tasks">
        {wave.tasks.map((task) => (
          <li key={task.id}>
            작업 #{task.id} · <Link to={`/outbound/orders/${task.outboundOrderId}`}>출고 #{task.outboundOrderId}</Link>
            {canWork && wave.status === 'PENDING' && (
              <button type="button" className="ob-btn" disabled={busy} onClick={() => onRemove(task)}>
                묶음에서 빼기
              </button>
            )}
          </li>
        ))}
      </ul>

      <div className="ob-table-wrap">
        <table className="ob-table">
          <thead>
            <tr>
              <th>동선 순서</th>
              <th>위치</th>
              <th>상품</th>
              <th>LOT</th>
              <th>유통기한</th>
              <th>합계</th>
              <th>출고</th>
              <th>할당</th>
              <th>피킹</th>
              <th>부족 사유</th>
            </tr>
          </thead>
          <tbody>
            {wave.walkLines.map((walk) => (
              <Fragment key={walk.pickSequence}>
                {walk.items.map((item, index) => {
                  const line = { id: item.pickingLineId, allocatedQuantity: item.allocatedQuantity }
                  const label = `출고 ${item.outboundOrderId} ${stockPlace(walk) ?? line.id}`
                  return (
                    <tr key={line.id}>
                      {index === 0 && (
                        <>
                          <td rowSpan={walk.items.length}>{walk.pickSequence}</td>
                          <td rowSpan={walk.items.length}>{stockPlace(walk) ?? '-'}</td>
                          <td rowSpan={walk.items.length}>{walk.productName}</td>
                          <td rowSpan={walk.items.length}>{walk.lotNumber ?? '-'}</td>
                          <td rowSpan={walk.items.length}>{walk.expirationDate ?? '-'}</td>
                          <td rowSpan={walk.items.length}>{walk.totalQuantity}</td>
                        </>
                      )}
                      <td>#{item.outboundOrderId}</td>
                      <td>{item.allocatedQuantity}</td>
                      {editing ? (
                        <>
                          <td>
                            <input
                              className="ob-input pk-qty"
                              type="number"
                              min="0"
                              max={item.allocatedQuantity}
                              aria-label={`${label} 피킹 수량`}
                              value={pickOf(line).quantity}
                              onChange={(e) => setPick(line, { quantity: e.target.value })}
                            />
                          </td>
                          <td className="ob-reason">
                            {Number(pickOf(line).quantity) < item.allocatedQuantity && (
                              <ShortReasonField
                                label={label}
                                value={pickOf(line).shortReason}
                                onChange={(shortReason) => setPick(line, { shortReason })}
                              />
                            )}
                          </td>
                        </>
                      ) : (
                        <>
                          <td>{item.quantity ?? '-'}</td>
                          <td>{item.shortReason ?? ''}</td>
                        </>
                      )}
                    </tr>
                  )
                })}
              </Fragment>
            ))}
          </tbody>
        </table>
      </div>

      {canWork && wave.status !== 'COMPLETED' && (
        <div className="ob-actions">
          {failure}
          <button
            type="button"
            className="ob-btn ob-btn-primary"
            disabled={busy}
            onClick={wave.status === 'PENDING' ? onStart : onComplete}
          >
            {wave.status === 'PENDING' ? '묶음 피킹 시작' : '묶음 피킹 완료'}
          </button>
        </div>
      )}
    </article>
  )
}

export default PickingWaveCard
