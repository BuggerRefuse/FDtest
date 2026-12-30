import axios from 'axios'
import { ElMessage } from 'element-plus'

const algoHttp = axios.create({
  baseURL: '/algo',
  timeout: 180000
})

algoHttp.interceptors.request.use((config) => {
  const token = localStorage.getItem('fdtest_token')
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

algoHttp.interceptors.response.use(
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
    const status = error.response?.status
    const message = error.response?.data?.message || error.response?.data?.detail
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
      ElMessage.error(message || '算法服务暂时不可用，请稍后重试')
    }
    return Promise.reject(error)
  }
)

export const fetchRecommendations = (userId, topK = 3) =>
  algoHttp.get('/recommendations', { params: { userId, topK } })

export const fetchLearningReport = (userId) => algoHttp.get(`/report/${userId}`)