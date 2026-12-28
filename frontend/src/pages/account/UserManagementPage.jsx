import { useEffect, useRef, useState } from 'react'
import { Link, useLocation } from 'react-router'
import { errorMessage } from '../../api/client.js'
import { changeRoles, changeStatus, fetchUsers } from '../../api/users.js'
import { ROLE_LABELS } from '../../auth/roleLabels.js'
import { useAuth } from '../../auth/useAuth.js'
import { roleNames, selectedRoles } from './accountForm.js'
import RoleFields from './RoleFields.jsx'
import './account.css'

const initial = { keyword: '', status: '', roleCode: '', page: 0, size: 10, sort: 'id,desc' }

export default function UserManagementPage() {
  const { user, logout } = useAuth()
  const { state } = useLocation()
  const [query, setQuery] = useState(initial)
  const [result, setResult] = useState(null)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState(state?.createdId ? state.createdId + ' 계정을 생성했습니다.' : '')
  const [editor, setEditor] = useState(null)

  useEffect(() => {
    let ignore = false
    fetchUsers(query).then((data) => {
      if (ignore) return
      const last = Math.max(0, data.totalPages - 1)
      if (query.page > last) setQuery({ ...query, page: last })
      else setResult(data)
    }).catch((e) => {
      if (!ignore) setError(errorMessage(e))
    })
    return () => { ignore = true }
  }, [query])

  function load(changes, message = '') {
    setNotice(message)
    setResult(null)
    setError('')
    setQuery({ ...query, ...changes })
  }

  function search(event) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    load({ keyword: form.get('keyword').trim(), status: form.get('status'), roleCode: form.get('roleCode'), page: 0 })
  }

  function saved() {
    const { member, mode } = editor
    setEditor(null)
    if (member.id === user.id) {
      logout()
      return
    }
    load({}, member.name + '님의 ' + (mode === 'roles' ? '역할을' : '계정 상태를') + ' 변경했습니다.')
  }

  return (
    <div className="account">
      <div className="account-toolbar">
        <h1>사용자 관리</h1>
        <Link className="account-primary" to="/users/new">+ 직원 계정 생성</Link>
      </div>
      <p>{user.organizationName} 소속 직원의 역할과 로그인 가능 여부를 관리합니다.</p>
      <form className="account-panel account-search" onSubmit={search} onReset={() => load(initial)}>
        <label>사용자<input name="keyword" type="search" placeholder="이름 또는 아이디" maxLength={255} /></label>
        <label>계정 상태
          <select name="status">
            <option value="">전체 상태</option>
            <option value="ACTIVE">활성</option>
            <option value="INACTIVE">비활성</option>
          </select>
        </label>
        <label>담당 역할
          <select name="roleCode">
            <option value="">전체 역할</option>
            {Object.entries(ROLE_LABELS).map(([code, label]) => <option key={code} value={code}>{label}</option>)}
          </select>
        </label>
        <div className="account-actions">
          <button type="submit" className="account-primary">검색</button>
          <button type="reset">초기화</button>
        </div>
      </form>
      {notice && <p className="account-notice" role="status">{notice}</p>}
      <div className="account-toolbar">
        <strong aria-live="polite">{result && '총 ' + result.totalElements.toLocaleString('ko-KR') + '명'}</strong>
        <select aria-label="정렬 기준" value={query.sort} onChange={(e) => load({ sort: e.target.value, page: 0 })}>
          <option value="id,desc">최근 등록순</option>
          <option value="id,asc">오래된 등록순</option>
        </select>
      </div>
      {error ? <div className="account-panel" role="alert">{error} <button onClick={() => load({})}>다시 시도</button></div>
        : !result ? <p role="status">사용자를 불러오는 중입니다.</p>
        : !result.content.length ? <p className="account-panel" role="status">조건에 맞는 사용자가 없습니다.</p>
        : <>
          <table aria-label="조직 사용자 목록">
            <thead><tr><th>이름 / 아이디</th><th>담당 역할</th><th>상태</th><th>계정 관리</th></tr></thead>
            <tbody>
              {result.content.map((member) => (
                <tr key={member.id}>
                  <td><strong>{member.name}{member.id === user.id && ' (나)'}</strong><small>{member.loginId}</small></td>
                  <td><div className="account-tags">
                    {member.roleCodes.map((code) => <span key={code}>{ROLE_LABELS[code] ?? code}</span>)}
                  </div></td>
                  <td><span className="badge" data-tone={member.status === 'ACTIVE' ? 'ok' : 'idle'}>
                    {member.status === 'ACTIVE' ? '활성' : '비활성'}
                  </span></td>
                  <td><div className="account-actions">
                    <button onClick={() => setEditor({ member, mode: 'roles' })}>역할 변경</button>
                    <button onClick={() => setEditor({ member, mode: 'status' })}>
                      {member.status === 'ACTIVE' ? '비활성화' : '활성화'}
                    </button>
                  </div></td>
                </tr>
              ))}
            </tbody>
          </table>
          {result.totalPages > 1 && <nav aria-label="사용자 목록 페이지" className="account-pages">
            <button disabled={!query.page} onClick={() => load({ page: query.page - 1 })}>이전</button>
            {query.page + 1} / {result.totalPages}
            <button disabled={query.page + 1 >= result.totalPages} onClick={() => load({ page: query.page + 1 })}>다음</button>
          </nav>}
        </>}
      {editor && <AccountEditor {...editor} self={editor.member.id === user.id} onClose={() => setEditor(null)} onSaved={saved} />}
    </div>
  )
}

function AccountEditor({ member, mode, self, onClose, onSaved }) {
  const ref = useRef(null)
  const [busy, setBusy] = useState(false)
  const [failure, setFailure] = useState('')
  const editingRoles = mode === 'roles'
  const active = member.status === 'ACTIVE'
  const title = editingRoles ? '역할 변경' : active ? '계정 비활성화' : '계정 활성화'

  useEffect(() => {
    const dialog = ref.current
    dialog.showModal()
    return () => dialog.close()
  }, [])

  async function save(event) {
    event.preventDefault()
    if (busy) return
    try {
      setFailure('')
      if (editingRoles) {
        const roles = selectedRoles(new FormData(event.currentTarget))
        if (roles.length === member.roleCodes.length && roles.every((code) => member.roleCodes.includes(code))) {
          throw new Error('변경할 역할을 선택하세요.')
        }
        if (!window.confirm(member.name + '님의 역할을 다음과 같이 변경할까요?\n' + roleNames(roles))) return
        setBusy(true)
        await changeRoles(member.id, roles)
      } else {
        setBusy(true)
        await changeStatus(member.id, active ? 'INACTIVE' : 'ACTIVE')
      }
      onSaved()
    } catch (e) {
      setFailure(errorMessage(e))
      setBusy(false)
    }
  }

  return (
    <dialog ref={ref} className="account-panel" aria-labelledby="account-editor-title" onCancel={(e) => {
      e.preventDefault()
      if (!busy) onClose()
    }}>
      <h2 id="account-editor-title">{title}</h2>
      <p><strong>{member.name}</strong> · {member.loginId}</p>
      <form onSubmit={save}>
        {editingRoles ? <RoleFields roles={member.roleCodes} disabled={busy} />
          : <p>{active ? '비활성화하면 이 계정으로 로그인할 수 없습니다.' : '활성화하면 이 계정으로 다시 로그인할 수 있습니다.'}</p>}
        {member.roleCodes.includes('ORG_ADMIN') && active && <p>조직에는 활성 관리자가 한 명 이상 있어야 합니다.</p>}
        {self && <p className="account-notice">내 계정을 변경하면 로그아웃됩니다.</p>}
        {failure && <p role="alert" className="form-error">{failure}</p>}
        <div className="account-actions">
          <button type="button" onClick={onClose} disabled={busy}>취소</button>
          <button className="account-primary" type="submit" disabled={busy}>
            {busy ? '처리 중…' : editingRoles ? '역할 저장' : title}
          </button>
        </div>
      </form>
    </dialog>
  )
}
