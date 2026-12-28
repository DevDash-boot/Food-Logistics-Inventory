import { get, request, post } from './client.js'

const base = '/api/returns'
export const fetchReturns = (query) => get(base, query)
export const fetchReturn = (id) => get(`${base}/${id}`)
export const createReturn = (body) => post(base, body)
export const inspectReturn = (id, body) => post(`${base}/${id}/inspection`, body)
// 같은 처리 시도를 재전송할 때는 동일한 요청 키를 사용한다.
export const processReturn = async (id, type, body, key) => {
  const { data } = await request(`${base}/${id}/${type}`, {
    method: 'POST', body, headers: { 'Idempotency-Key': key },
  })
  return data
}
