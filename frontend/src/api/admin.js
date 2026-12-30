import http from './http'

export const fetchAdminUsers = (params) => http.get('/admin/users', { params })
export const updateAdminUser = (id, data) => http.patch(`/admin/users/${id}`, data)
export const resetAdminUserPassword = (id, data) => http.post(`/admin/users/${id}/reset-password`, data)
export const fetchAdminResources = () => http.get('/admin/resources')