import { get, patch, post, request } from './client.js'

export const signUp = (body) => request('/api/organizations', { method: 'POST', body, auth: false })
export const fetchUsers = (query) => get('/api/users', query)
export const createUser = (body) => post('/api/users', body)
export const changeRoles = (id, roleCodes, adminPassword) =>
  patch(`/api/users/${id}/roles`, { roleCodes, adminPassword })
export const changeStatus = (id, status, adminPassword) =>
  patch(`/api/users/${id}/status`, { status, adminPassword })
