import http from './http'

export const chatAssistant = (data) => http.post('/assistant/chat', data)
export const getAssistantHint = (data) => http.post('/assistant/hint', data)
export const getAssistantHintState = (sceneId) => http.get('/assistant/hint-state', { params: { sceneId } })
export const completeAssistant = (data) => http.post('/assistant/complete', data)