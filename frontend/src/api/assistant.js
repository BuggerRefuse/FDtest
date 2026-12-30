import http from './http'

export const chatAssistant = (data) => http.post('/assistant/chat', data)
export const getAssistantHint = (data) => http.post('/assistant/hint', data)
export const completeAssistant = (data) => http.post('/assistant/complete', data)