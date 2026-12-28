import { useEffect, useRef, useState } from 'react'
import { errorMessage } from '../../api/client.js'
import { hasRole, ADMIN } from '../../auth/roles.js'
import { useAuth } from '../../auth/useAuth.js'

export const types = { AMBIENT: '상온', CHILLED: '냉장', FROZEN: '냉동' }
export const groups = { AGRICULTURE: '농산물', LIVESTOCK: '축산물', SEAFOOD: '수산물', DAIRY: '유제품', PROCESSED_FOOD: '가공식품', UNCATEGORIZED: '미분류' }
export const states = { ACTIVE: '사용 중', INACTIVE: '미사용' }
export const phases = { REQUESTED: '요청', IN_PROGRESS: '진행 중', COMPLETED: '완료', CANCELLED: '취소' }
export const dateTime = value => value?.replace('T', ' ').slice(0, 16) || '—'
export const signed = n => n > 0 ? '+' + n : String(n)
export const today = () => new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul' }).format(new Date())
export const pair = rows => Object.fromEntries(rows.map(r => [r.id, r.name ?? r.code]))

export function useAccess() {
  const { user } = useAuth()
  const write = hasRole(user, ['INVENTORY_STAFF', ...ADMIN])
  return { write, admin: hasRole(user, ADMIN), request: write || hasRole(user, ['INBOUND_STAFF']) }
}

// 조회 조건이 바뀌면 이전 응답을 숨기고 늦게 도착한 결과를 무시한다.
export function useRead(load, ...args) {
  const [version, refresh] = useState(0)
  const [result, set] = useState(null)
  const key = JSON.stringify([version, ...args])
  useEffect(() => {
    if (!load) return
    let current = true
    load(...JSON.parse(key).slice(1)).then(data => {
      if (current) set({ load, key, data })
    }).catch(err => {
      if (current) set({ load, key, error: errorMessage(err) })
    })
    return () => { current = false }
  }, [load, key])
  return { ...(result?.key === key && result.load === load ? result : {}),
    refresh: () => refresh(v => v + 1) }
}

export async function allPages(load, query) {
  const first = await load({ ...query, page: 0 })
  const rows = [...first.content]
  for (let page = 1; page < first.totalPages; page++) {
    rows.push(...(await load({ ...query, page })).content)
  }
  return rows
}

export function useAction() {
  const lock = useRef(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  async function run(action, success, failed) {
    if (lock.current) return
    lock.current = true
    setBusy(true)
    setError('')
    try {
      success(await action())
    } catch (err) {
      setError(errorMessage(err))
      failed?.(err)
    } finally {
      lock.current = false
      setBusy(false)
    }
  }
  return { busy, error, run, clear: () => setError('') }
}
