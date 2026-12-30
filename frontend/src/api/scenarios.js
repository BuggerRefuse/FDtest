import http from './http'

export const fetchScenarios = () => http.get('/scenarios')
export const fetchScenario = (sceneId) => http.get(`/scenarios/${sceneId}`)
export const fetchProgress = () => http.get('/progress')
export const fetchInstances = (config = {}) => http.get('/instances', config)
export const launchScenario = (sceneId) => http.post(`/scenarios/${sceneId}/launch`)
export const releaseInstance = (instanceId) => http.delete(`/instances/${instanceId}`)
export const prepareInstanceAccess = (instanceId) => http.post(`/instances/${instanceId}/access`)
export const submitFlag = (sceneId, data) => http.post(`/scenarios/${sceneId}/submit`, data)

export function recordPageView(payload) {
  const token = localStorage.getItem('fdtest_token')
  const headers = { 'Content-Type': 'application/json' }
  if (token) headers.Authorization = `Bearer ${token}`
  return fetch('/api/logs/page-view', {
    method: 'POST',
    headers,
    body: JSON.stringify(payload || {}),
    keepalive: true,
  }).catch(() => null)
}