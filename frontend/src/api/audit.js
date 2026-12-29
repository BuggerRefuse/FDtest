import http from './http'

export const fetchAuditLogs = (params) => http.get('/audit/logs', { params })
