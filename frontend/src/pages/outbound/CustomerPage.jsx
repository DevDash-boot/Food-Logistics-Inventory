import { useCallback, useEffect, useState } from 'react'
import { errorMessage } from '../../api/client.js'
import * as api from '../../api/outbound.js'
import { OUTBOUND_WORKERS, hasRole } from '../../auth/roles.js'
import { useAuth } from '../../auth/useAuth.js'
import { Empty, ErrorText, Loading } from '../../components/PageState.jsx'
import './outbound.css'
import { confirmDialog } from '../../components/feedback.js'

const FILTERS = [
  { value: 'true', label: '사용 중' },
  { value: 'false', label: '사용 중지' },
  { value: '', label: '전체' },
]
const BLANK = { code: '', name: '', address: '' }

// 출고처 목록, 등록, 수정, 사용 중지
function CustomerPage() {
  const { user } = useAuth()
  const canWork = hasRole(user, OUTBOUND_WORKERS)
  const [active, setActive] = useState('true')
  const [typed, setTyped] = useState('')
  const [keyword, setKeyword] = useState('')
  const [page, setPage] = useState(0)
  const [result, setResult] = useState(null)
  const [error, setError] = useState('')
  // 등록이나 수정 중인 값. id가 있으면 수정이다
  const [form, setForm] = useState(null)
  const [formError, setFormError] = useState('')
  const [rowError, setRowError] = useState(null)
  const [busy, setBusy] = useState(false)

  const load = useCallback(() => api.searchCustomers({ active, keyword, page, size: 10, sort: 'name' }), [active, keyword, page])

  const show = useCallback((data) => {
    setResult(data)
    setError('')
    // 줄이 사라져 없어진 쪽에서 마지막 쪽으로 옮긴다
    setPage((current) => Math.min(current, Math.max(data.totalPages - 1, 0)))
  }, [])

  useEffect(() => {
    let ignore = false
    load()
      .then((data) => !ignore && show(data))
      .catch((e) => !ignore && setError(e.message))
    return () => {
      ignore = true
    }
  }, [load, show])

  async function run(action, onError) {
    setBusy(true)
    setFormError('')
    setRowError(null)
    try {
      await action()
      setForm(null)
    } catch (e) {
      onError(errorMessage(e))
      setBusy(false)
      return
    }
    try {
      show(await load())
    } catch (e) {
      setError(e.message)
    }
    setBusy(false)
  }

  function handleSubmit(event) {
    event.preventDefault()
    const name = form.name.trim()
    const address = form.address.trim() || null
    run(
      () => (form.id ? api.updateCustomer(form.id, { name, address }) : api.createCustomer({ code: form.code.trim(), name, address })),
      setFormError,
    )
  }

  async function toggleActive(customer) {
    const message = customer.active
      ? `${customer.name}을(를) 사용 중지할까요? 새 출고 요청에서 고를 수 없게 됩니다.`
      : `${customer.name}을(를) 다시 사용할까요?`
    if (await confirmDialog(message, { danger: customer.active })) {
      run(
        () => (customer.active ? api.deactivateCustomer(customer.id) : api.activateCustomer(customer.id)),
        (text) => setRowError({ id: customer.id, text }),
      )
    }
  }

  function openForm(values) {
    setFormError('')
    setForm(values)
  }

  const field = (name, label, options = {}) => (
    <div className="ob-field">
      <label htmlFor={`customer-${name}`}>{label}</label>
      <input
        id={`customer-${name}`}
        className="ob-input"
        value={form[name]}
        onChange={(e) => setForm({ ...form, [name]: e.target.value })}
        {...options}
      />
    </div>
  )

  return (
    <div className="ol">
      <div className="ob-head">
        <div>
          <h1>출고처</h1>
        </div>
        {canWork && !form && (
          <button type="button" className="ob-btn ob-btn-primary" onClick={() => openForm(BLANK)}>
            + 출고처
          </button>
        )}
      </div>

      {form && (
        <form className="ob-card ob-section ob-edit" onSubmit={handleSubmit}>
          <h2>{form.id ? `${form.code} 수정` : '출고처 등록'}</h2>
          <div className="ob-edit-grid">
            {!form.id && field('code', '코드', { maxLength: 50, required: true, placeholder: '예: MART-01' })}
            {field('name', '이름', { maxLength: 100, required: true })}
            {field('address', '주소', { maxLength: 255 })}
          </div>
          <ErrorText>{formError}</ErrorText>
          <div className="ob-form-actions">
            <button type="button" className="ob-btn" disabled={busy} onClick={() => setForm(null)}>
              닫기
            </button>
            <button type="submit" className="ob-btn ob-btn-primary" disabled={busy || !form.name.trim() || (!form.id && !form.code.trim())}>
              {form.id ? '수정 저장' : '등록'}
            </button>
          </div>
        </form>
      )}

      <div className="ob-panel">
        <div className="ob-chips" role="group" aria-label="사용 여부">
          {FILTERS.map((item) => (
            <button
              key={item.label}
              type="button"
              className="ob-chip"
              aria-pressed={active === item.value}
              onClick={() => {
                setActive(item.value)
                setPage(0)
              }}
            >
              {item.label}
            </button>
          ))}
        </div>
        <form
          className="ob-filter"
          role="search"
          onSubmit={(e) => {
            e.preventDefault()
            setKeyword(typed.trim())
            setPage(0)
          }}
        >
          <input type="search" aria-label="출고처 검색" placeholder="이름이나 코드" value={typed} onChange={(e) => setTyped(e.target.value)} />
          <button type="submit" className="ob-btn">
            검색
          </button>
        </form>
      </div>

      <ErrorText>{error}</ErrorText>
      {!result ? (
        !error && <Loading />
      ) : result.content.length === 0 ? (
        <Empty>조건에 맞는 출고처가 없습니다.</Empty>
      ) : (
        <div className="ob-table-wrap">
          <table className="ob-table ob-table-cards">
            <thead>
              <tr>
                <th>코드</th>
                <th>이름</th>
                <th>주소</th>
                <th>상태</th>
                {canWork && <th>관리</th>}
              </tr>
            </thead>
            <tbody>
              {result.content.map((customer) => (
                <tr key={customer.id}>
                  <td data-label="코드">{customer.code}</td>
                  <td data-label="이름" className="ob-wrap">
                    {customer.name}
                  </td>
                  <td data-label="주소" className="ob-wrap">
                    {customer.address || '-'}
                  </td>
                  <td data-label="상태">
                    <span className="badge" data-tone={customer.active ? 'ok' : undefined}>
                      {customer.active ? '사용 중' : '사용 중지'}
                    </span>
                  </td>
                  {canWork && (
                    <td data-label="관리">
                      <div className="ob-row-actions">
                        <button
                          type="button"
                          className="ob-btn"
                          disabled={busy}
                          aria-label={`${customer.name} 수정`}
                          onClick={() => {
                            openForm({ id: customer.id, code: customer.code, name: customer.name, address: customer.address ?? '' })
                            window.scrollTo({ top: 0 })
                          }}
                        >
                          수정
                        </button>
                        <button
                          type="button"
                          className={`ob-btn ${customer.active ? 'ob-btn-danger' : ''}`}
                          disabled={busy}
                          aria-label={`${customer.name} ${customer.active ? '사용 중지' : '다시 사용'}`}
                          onClick={() => toggleActive(customer)}
                        >
                          {customer.active ? '사용 중지' : '다시 사용'}
                        </button>
                      </div>
                      {rowError?.id === customer.id && <ErrorText>{rowError.text}</ErrorText>}
                    </td>
                  )}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {result && result.totalPages > 1 && (
        <div className="ob-pager">
          <button type="button" className="ob-btn" disabled={page === 0} onClick={() => setPage(page - 1)}>
            이전
          </button>
          <span>
            {page + 1} / {result.totalPages}
          </span>
          <button type="button" className="ob-btn" disabled={page + 1 >= result.totalPages} onClick={() => setPage(page + 1)}>
            다음
          </button>
        </div>
      )}
    </div>
  )
}

export default CustomerPage
