// 재고를 잡지 않고 계산한 FEFO 할당 예정
function AllocationPreview({ preview, lines }) {
  return (
    <section className="ob-section" aria-label="할당 미리보기">
      <h2>할당 미리보기</h2>
      <p role="status">
        {preview.fullyAllocatable ? '전량을 할당할 수 있습니다.' : '재고가 모자라 일부만 할당됩니다.'} 아직 재고는 잡지
        않았습니다.
      </p>
      <div className="ob-table-wrap">
        <table className="ob-table">
          <thead>
            <tr>
              <th>상품</th>
              <th>FEFO 순번</th>
              <th>유통기한</th>
              <th className="ob-num">출고일 기준 남은 일수</th>
              <th className="ob-num">할당 예정</th>
              <th className="ob-num">부족</th>
            </tr>
          </thead>
          <tbody>
            {preview.lines.map((line) => {
              const name = lines.find((item) => item.id === line.outboundLineId)?.productName ?? '-'
              const picks = line.picks.length ? line.picks : [null]
              return picks.map((pick, index) => (
                <tr key={`${line.outboundLineId}-${pick?.inventoryBalanceId ?? 'none'}`}>
                  <td>{name}</td>
                  <td>{pick?.fefoRank ?? '-'}</td>
                  <td>{pick?.expirationDate ?? '-'}</td>
                  <td className="ob-num">{pick?.remainingDays ?? '-'}</td>
                  <td className="ob-num">{pick?.quantity ?? 0}</td>
                  <td className="ob-num">{index === 0 ? line.shortage : ''}</td>
                </tr>
              ))
            })}
          </tbody>
        </table>
      </div>
    </section>
  )
}

export default AllocationPreview
