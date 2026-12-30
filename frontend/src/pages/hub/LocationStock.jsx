// 정보창에서 펼쳐 보는 보관 위치 한 곳의 재고
import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import { errorMessage } from '../../api/client.js'
import { fetchLocationStock } from '../../api/hub.js'

function LocationStock({ locationId }) {
  const [state, setState] = useState({ items: null, error: '' })

  useEffect(() => {
    let ignore = false
    fetchLocationStock(locationId)
      .then((page) => !ignore && setState({ items: page.content, error: '' }))
      .catch((error) => !ignore && setState({ items: null, error: errorMessage(error) }))
    return () => {
      ignore = true
    }
  }, [locationId])

  if (state.error) {
    return <p className="hub-info-note" role="alert">{state.error}</p>
  }
  if (!state.items) {
    return <p className="hub-info-note">재고를 불러오는 중입니다</p>
  }
  if (state.items.length === 0) {
    return <p className="hub-info-note">이 위치에는 재고가 없습니다</p>
  }
  return (
    <ul className="hub-stock">
      {state.items.map((item) => (
        <li key={item.inventoryBalanceId}>
          {/* 누르면 이 LOT로 검색한 재고 현황 */}
          <Link to={`/inventory?q=${encodeURIComponent(item.lotNumber)}`}>
            <b>{item.productName}</b>
            <span>
              {item.lotNumber} · 유통기한 {item.expirationDate ?? '-'}
            </span>
            <span>
              가용 {item.availableQuantity} · 할당 {item.allocatedQuantity} · 격리 {item.quarantinedQuantity} · 합계 {item.totalQuantity}
            </span>
            <em>자세히 보기 ›</em>
          </Link>
        </li>
      ))}
    </ul>
  )
}

export default LocationStock
