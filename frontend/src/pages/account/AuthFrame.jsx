import { Link } from 'react-router'
import brandMark from '../../assets/brand-mark.svg'
import './account.css'

export default function AuthFrame({ title, description, children }) {
  return (
    <div className="login">
      <section className="login-intro">
        <Link to="/" className="brand">
          <img src={brandMark} alt="" className="brand-mark" />
          <span>
            <b>Food Logistics WMS</b>
            <small>식품 물류센터 관리 시스템</small>
          </span>
        </Link>
        <div className="login-copy">
          <h2>
            입고부터 출고, 반품까지
            <br />
            하나의 기준으로.
          </h2>
          <p>
            LOT와 유통기한을 기준으로 재고를 관리하고,
            <br />
            기한이 빠른 상품부터 출고합니다.
          </p>
        </div>
      </section>
      <div className="login-form">
        <Link to="/" className="account-home">
          ← 메인 화면으로
        </Link>
        <section className="auth-card">
          <h1>{title}</h1>
          <p>{description}</p>
          {children}
        </section>
      </div>
    </div>
  )
}
