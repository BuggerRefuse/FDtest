import http from './http'

export const login = (data) => http.post('/auth/login', data)
export const register = (data) => http.post('/auth/register', data)
export const fetchMe = () => http.get('/auth/me')
export const changePassword = (data) => http.post('/auth/password', data)
