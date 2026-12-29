import { get } from './client.js'

export const fetchAuditLogs = (query) => get('/api/audit-logs', query)
