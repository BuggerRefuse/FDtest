import http from './http'

export const fetchStatus = () => http.get('/platform/status')
