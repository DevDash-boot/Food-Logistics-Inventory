import { useEffect, useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { errorMessage } from '../../api/client.js'
import { createCustomer, createOrder, fetchCustomers, fetchProducts } from '../../api/outbound.js'
import { types as STORAGE_LABELS } from '../inventory/model.js'
import { PRIORITY_LABELS, formatDateTime } from './status.js'
import './outbound.css'

const newLine = () => ({ key: crypto.randomUUID(), productId: '', quantity: '' })

// 시연에서 고르는 항목을 선택 칸 맨 위에 배치
const pinFirst = (items, isPinned) => [...items].sort((a, b) => isPinned(b) - isPinned(a))

function OutboundCreatePage() {
  const navigate = useNavigate()
  const [customers, setCustomers] = useState([])
  const [products, setProducts] = useState([])
  const [loading, setLoading] = useState(true)
  const [customerId, setCustomerId] = useState('')
  const [requestedDate, setRequestedDate] = useState('')
  const [priority, setPriority] = useState('NORMAL')
  const [lines, setLines] = useState(() => [newLine()])
  const [adding, setAdding] = useState(false)
  const [newCode, setNewCode] = useState('')
  const [newName, setNewName] = useState('')
  const [error, setError] = useState('')
  const [customerError, setCustomerError] = useState('')
  const [submitting, setSubmitting] = useState(false)

  useEffect(() => {
    Promise.all([fetchCustomers(), fetchProducts()])
      .then(([customerList, productList]) => {
        setCustomers(pinFirst(customerList, (item) => item.code === 'DEMO-MART'))
        setProducts(pinFirst(productList, (item) => item.sku === 'DEMO-MILK'))
      })
      .catch((e) => setError(errorMessage(e)))
      .finally(() => setLoading(false))
  }, [])

  function updateLine(key, patch) {
    setLines(lines.map((line) => (line.key === key ? { ...line, ...patch } : line)))
  }

  async function addCustomer() {
    setCustomerError('')
    try {
      const created = await createCustomer({ code: newCode.trim(), name: newName.trim() })
      setCustomers([...customers, created])
      setCustomerId(String(created.id))
      setAdding(false)
      setNewCode('')
      setNewName('')
    } catch (e) {
      setCustomerError(errorMessage(e))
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
        priority,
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

  const customer = customers.find((item) => String(item.id) === customerId)
  const productOf = (line) => products.find((item) => String(item.id) === line.productId)
  const picked = lines
    .filter((line) => line.productId)
    .map((line) => ({ ...line, name: productOf(line)?.name }))
  // 담은 상품의 보관 온도대
  const zones = [...new Set(lines.map((line) => STORAGE_LABELS[productOf(line)?.storageType]).filter(Boolean))]
  const total = picked.reduce((sum, line) => sum + Number(line.quantity || 0), 0)

  return (
    <div className="ol">
    <div className="ob-create">
      <Link to="/outbound" className="ob-back">
        ← 출고 요청 목록으로
      </Link>
      <div className="ob-head">
        <div>
          <h1>출고 요청 등록</h1>
        </div>
      </div>

      <form className="ob-form" onSubmit={handleSubmit}>
        <div className="ob-create-main">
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
              <option value="">
                {loading ? '불러오는 중...' : customers.length ? '선택하세요' : '등록된 출고처가 없습니다'}
              </option>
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
          {adding && customerError && (
            <p className="form-error" role="alert">
              {customerError}
            </p>
          )}
        </div>

        <div className="ob-when">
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
        <fieldset className="ob-field ob-priority">
          <legend>우선순위</legend>
          <div className="ob-segment">
            {Object.entries(PRIORITY_LABELS).map(([value, label]) => (
              <label key={value} data-value={value}>
                <input
                  type="radio"
                  name="priority"
                  value={value}
                  checked={priority === value}
                  onChange={() => setPriority(value)}
                />
                <span>{label}</span>
              </label>
            ))}
          </div>
        </fieldset>
        </div>
        </section>

        <section className="ob-card" aria-labelledby="lines-title">
          <h2 id="lines-title">
            <span className="ob-card-num" aria-hidden="true">2</span>출고 상품
          </h2>
          {lines.map((line, index) => (
            <div key={line.key} className="ob-line">
              <div className="ob-line-product">
                <div className="ob-line-meta">
                  {productOf(line) ? (
                    <>
                      <span className="ob-zone" data-zone={productOf(line).storageType}>
                        {STORAGE_LABELS[productOf(line).storageType]}
                      </span>
                      <span>{productOf(line).sku}</span>
                    </>
                  ) : (
                    <span>상품 {index + 1}</span>
                  )}
                </div>
              <select
                className="ob-input"
                aria-label={`상품 ${index + 1}`}
                value={line.productId}
                onChange={(e) => updateLine(line.key, { productId: e.target.value })}
                required
              >
                <option value="">
                  {loading ? '불러오는 중...' : products.length ? '상품 선택' : '등록된 상품이 없습니다'}
                </option>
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
              </div>
              <label className="ob-line-quantity">
                출고 수량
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
              </label>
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
        </div>

        <aside className="ob-slip" aria-label="등록할 내용">
        <div className="ob-slip-head">
          <h2>등록할 내용</h2>
          {priority === 'HIGH' && (
            <span className="badge" data-tone="error">
              긴급
            </span>
          )}
        </div>
        <dl>
          <dt>출고처</dt>
          <dd>{customer?.name ?? '-'}</dd>
          <dt>출고일</dt>
          <dd>{formatDateTime(requestedDate) || '-'}</dd>
          <dt>우선순위</dt>
          <dd data-urgent={priority === 'HIGH' || undefined}>{PRIORITY_LABELS[priority]}</dd>
          <dt>보관 온도대</dt>
          <dd>{zones.join(' + ') || '-'}</dd>
        </dl>
        {picked.length === 0 ? (
          <p className="ob-muted">상품을 고르면 여기에 담깁니다.</p>
        ) : (
          <ul>
            {picked.map((line) => (
              <li key={line.key}>
                <span>{line.name}</span>
                <b>{line.quantity ? `${Number(line.quantity).toLocaleString('ko-KR')}개` : '-'}</b>
              </li>
            ))}
          </ul>
        )}
        <p className="ob-slip-total">
          <span>상품 {picked.length}종</span>
          <strong>{total.toLocaleString('ko-KR')}개</strong>
        </p>

        {error && (
          <p className="form-error" role="alert">
            {error}
          </p>
        )}

        <div className="ob-slip-actions">
          <button type="submit" className="ob-btn ob-btn-primary" disabled={submitting}>
            {submitting ? '등록 중...' : '출고 요청 등록'}
          </button>
          <Link to="/outbound" className="ob-btn">
            취소
          </Link>
        </div>
        </aside>
      </form>
    </div>
    </div>
  )
}

export default OutboundCreatePage
