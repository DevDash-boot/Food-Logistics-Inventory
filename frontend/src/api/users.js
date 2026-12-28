import { get, patch, post, request } from './client.js'

export const signUp = (body) => request('/api/organizations', { method: 'POST', body, auth: false })
export const fetchUsers = (query) => get('/api/users', query)
export const createUser = (body) => post('/api/users', body)
export const changeRoles = (id, roleCodes) => patch(`/api/users/${id}/roles`, { roleCodes })
export const changeStatus = (id, status) => patch(`/api/users/${id}/status`, { status })
