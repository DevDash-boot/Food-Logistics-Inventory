import { useEffect, useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { errorMessage } from '../../api/client.js'
import { createCustomer, createOrder, fetchCustomers, fetchProducts } from '../../api/outbound.js'
import DesignSwitcher from '../../components/DesignSwitcher.jsx'
import { useDesign } from '../../components/useDesign.js'
import { OUTBOUND_DESIGNS } from './designs.js'
import './outbound.css'
import './outbound-views.css'
import './outbound-detail-views.css'

const newLine = () => ({ key: crypto.randomUUID(), productId: '', quantity: '' })

function OutboundCreatePage() {
  const navigate = useNavigate()
  const [design, setDesign] = useDesign('outbound', OUTBOUND_DESIGNS)
  const [customers, setCustomers] = useState([])
  const [products, setProducts] = useState([])
  const [customerId, setCustomerId] = useState('')
  const [requestedDate, setRequestedDate] = useState('')
  const [lines, setLines] = useState(() => [newLine()])
  const [adding, setAdding] = useState(false)
  const [newCode, setNewCode] = useState('')
  const [newName, setNewName] = useState('')
  const [error, setError] = useState('')
  const [submitting, setSubmitting] = useState(false)

  useEffect(() => {
    Promise.all([fetchCustomers(), fetchProducts()])
      .then(([customerList, productList]) => {
        setCustomers(customerList)
        setProducts(productList)
      })
      .catch((e) => setError(e.message))
  }, [])

  function updateLine(key, patch) {
    setLines(lines.map((line) => (line.key === key ? { ...line, ...patch } : line)))
  }

  async function addCustomer() {
    setError('')
    try {
      const created = await createCustomer({ code: newCode.trim(), name: newName.trim() })
      setCustomers([...customers, created])
      setCustomerId(String(created.id))
      setAdding(false)
      setNewCode('')
      setNewName('')
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  async function handleSubmit(event) {
    event.preventDefault()
    setError('')
    setSubmitting(true)
    try {
      const order = await createOrder({
        customerId: Number(customerId),
        requestedDate,
        lines: lines.map((line) => ({
          productId: Number(line.productId),
          requestedQuantity: Number(line.quantity),
        })),
      })
      navigate(`/outbound/orders/${order.id}`, { replace: true })
    } catch (e) {
      setError(errorMessage(e))
      setSubmitting(false)
    }
  }

  return (
    <div className="ol" data-design={design}>
    <div className="ob-create">
      <div className="ob-head">
        <div>
          <h1>출고 요청 등록</h1>
          <p className="ob-muted">출고처와 출고일, 내보낼 상품을 입력합니다.</p>
        </div>
      </div>

      <form className="ob-form" onSubmit={handleSubmit}>
        <section className="ob-card" aria-labelledby="basic-title">
        <h2 id="basic-title">
          <span className="ob-card-num" aria-hidden="true">1</span>기본 정보
        </h2>
        <div className="ob-field">
          <label htmlFor="customer">출고처</label>
          <div className="ob-row">
            <select
              id="customer"
              className="ob-input"
              value={customerId}
              onChange={(e) => setCustomerId(e.target.value)}
              required
            >
              <option value="">선택하세요</option>
              {customers.map((customer) => (
                <option key={customer.id} value={customer.id}>
                  {customer.name} ({customer.code})
                </option>
              ))}
            </select>
            <button type="button" className="ob-btn" onClick={() => setAdding(!adding)}>
              {adding ? '닫기' : '+ 새 출고처'}
            </button>
          </div>
          {adding && (
            <div className="ob-row">
              <input
                className="ob-input"
                placeholder="코드 (예: MART-01)"
                aria-label="새 출고처 코드"
                value={newCode}
                maxLength={50}
                onChange={(e) => setNewCode(e.target.value)}
              />
              <input
                className="ob-input"
                placeholder="이름 (예: 가나마트)"
                aria-label="새 출고처 이름"
                value={newName}
                maxLength={100}
                onChange={(e) => setNewName(e.target.value)}
              />
              <button
                type="button"
                className="ob-btn"
                disabled={!newCode.trim() || !newName.trim()}
                onClick={addCustomer}
              >
                출고처 등록
              </button>
            </div>
          )}
        </div>

        <div className="ob-field">
          <label htmlFor="requestedDate">출고일</label>
          <input
            id="requestedDate"
            className="ob-input"
            type="datetime-local"
            value={requestedDate}
            onChange={(e) => setRequestedDate(e.target.value)}
            required
          />
        </div>
        </section>

        <section className="ob-card" aria-labelledby="lines-title">
          <h2 id="lines-title">
            <span className="ob-card-num" aria-hidden="true">2</span>출고 상품
          </h2>
          {lines.map((line, index) => (
            <div key={line.key} className="ob-row ob-line">
              <select
                className="ob-input"
                aria-label={`상품 ${index + 1}`}
                value={line.productId}
                onChange={(e) => updateLine(line.key, { productId: e.target.value })}
                required
              >
                <option value="">상품 선택</option>
                {products.map((product) => (
                  <option
                    key={product.id}
                    value={product.id}
                    disabled={lines.some(
                      (other) => other.key !== line.key && other.productId === String(product.id),
                    )}
                  >
                    {product.name} ({product.sku})
                  </option>
                ))}
              </select>
              <input
                className="ob-input"
                type="number"
                min="1"
                placeholder="수량"
                aria-label={`상품 ${index + 1} 수량`}
                value={line.quantity}
                onChange={(e) => updateLine(line.key, { quantity: e.target.value })}
                required
              />
              <button
                type="button"
                className="ob-btn ob-line-remove"
                aria-label={`상품 ${index + 1} 삭제`}
                title="삭제"
                disabled={lines.length === 1}
                onClick={() => setLines(lines.filter((other) => other.key !== line.key))}
              >
                <span aria-hidden="true">✕</span>
              </button>
            </div>
          ))}
          <button type="button" className="ob-btn ob-btn-add" onClick={() => setLines([...lines, newLine()])}>
            + 상품 추가
          </button>
        </section>

        {error && (
          <p className="form-error" role="alert">
            {error}
          </p>
        )}

        <div className="ob-form-actions">
          <Link to="/outbound" className="ob-btn">
            취소
          </Link>
          <button type="submit" className="ob-btn ob-btn-primary" disabled={submitting}>
            {submitting ? '등록 중...' : '등록'}
          </button>
        </div>
      </form>
    </div>
      <DesignSwitcher options={OUTBOUND_DESIGNS} value={design} onChange={setDesign} />
    </div>
  )
}

export default OutboundCreatePage
