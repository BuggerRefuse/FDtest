import axios from 'axios'
import { ElMessage } from 'element-plus'

const http = axios.create({
  baseURL: '/api',
  timeout: 180000
})

http.interceptors.request.use((config) => {
  const token = localStorage.getItem('fdtest_token')
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

http.interceptors.response.use(
  (response) => {
    const body = response.data
    if (body && typeof body === 'object' && 'code' in body) {
      if (body.code === 0) {
        return body.data
      }
      ElMessage.error(body.message || 'Request failed')
      return Promise.reject(new Error(body.message || 'request failed'))
    }
    return body
  },
  (error) => {
    if (error.config?.silent) {
      return Promise.reject(error)
    }
    const status = error.response?.status
    const message = error.response?.data?.message
    if (status === 401) {
      localStorage.removeItem('fdtest_token')
      localStorage.removeItem('fdtest_user')
      if (window.location.pathname !== '/login') {
        window.location.assign('/login')
      }
      ElMessage.error('Login expired, please sign in again')
    } else if (status === 403) {
      ElMessage.error('No permission for this operation')
    } else {
      ElMessage.error(message || 'Network error, please try again later')
    }
    return Promise.reject(error)
  }
)

export default http
