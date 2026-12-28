import { Link } from 'react-router'
import brandMark from '../../assets/brand-mark.svg'

const FEATURES = [
  { title: '입고·검수', text: '검수 결과와 적치 위치를 입고 건마다 남깁니다.' },
  { title: 'LOT·유통기한 재고', text: '같은 상품도 LOT와 유통기한별로 나눠 봅니다.' },
  { title: 'FEFO 출고', text: '기한이 빠른 LOT부터 할당하고 만료된 LOT는 뺍니다.' },
  { title: '반품·품질', text: '반품은 검수를 마친 뒤에만 재고로 돌아갑니다.' },
]

// 로그인 전 소개 화면. 물류센터 외관 사진은 hub.css에서 배경으로 깐다
function HubIntro() {
  return (
    <div className="intro">
      <div className="intro-hero">
        <p className="brand">
          <img src={brandMark} alt="" className="brand-mark" />
          <span>
            <b>Food Logistics WMS</b>
            <small>식품 물류센터 관리 시스템</small>
          </span>
        </p>
        <div className="intro-copy">
          <h1>유통기한까지 관리하는 식품 물류센터 시스템</h1>
          <p>입고 검수부터 보관, 출고, 반품까지 LOT 단위로 기록하고 기한이 빠른 상품부터 출고합니다.</p>
          <Link to="/login" className="hub-login">
            로그인
          </Link>
          <Link to="/signup" className="account-signup-link">조직 가입</Link>
        </div>
      </div>
      <ul className="intro-features">
        {FEATURES.map((item) => (
          <li key={item.title}>
            <b>{item.title}</b>
            {item.text}
          </li>
        ))}
      </ul>
    </div>
  )
}

export default HubIntro
