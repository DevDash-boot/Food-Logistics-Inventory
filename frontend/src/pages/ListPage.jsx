// 목록 화면의 틀. API 를 연결하기 전이라 버튼과 검색은 비활성화해 둔다.
function ListPage({ label, description, action, search, columns, expiryLegend }) {
  return (
    <>
      <title>{`${label} - Food Logistics WMS`}</title>

      <div className="mb-6 flex flex-wrap items-end justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold">{label}</h1>
          <p className="mt-1 text-base-content/70">{description}</p>
        </div>
        <button type="button" className="btn btn-primary" disabled>
          {action}
        </button>
      </div>

      <section className="rounded-box border border-base-300 bg-base-100">
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-base-300 p-3">
          <input type="search" className="input input-sm w-full max-w-xs" placeholder={search} aria-label={search} disabled />
          {expiryLegend && (
            <ul className="flex gap-2 text-sm" aria-label="유통기한 상태">
              <li className="badge badge-soft badge-success">정상</li>
              <li className="badge badge-soft badge-warning">임박</li>
              <li className="badge badge-soft badge-error">만료(출고 불가)</li>
            </ul>
          )}
        </div>

        <div className="overflow-x-auto">
          <table className="table">
            <thead>
              <tr>
                {columns.map((column) => (
                  <th key={column} className="whitespace-nowrap">
                    {column}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              <tr>
                <td colSpan={columns.length} className="py-16 text-center text-base-content/60">
                  아직 연결된 데이터가 없습니다. API를 연결하면 목록이 표시됩니다.
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
    </>
  )
}

export default ListPage
