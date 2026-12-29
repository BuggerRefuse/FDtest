import { defineStore } from 'pinia'
import { login as loginApi, register as registerApi, fetchMe } from '../api/auth'

export const useUserStore = defineStore('user', {
  state: () => ({
    token: localStorage.getItem('fdtest_token') || '',
    user: JSON.parse(localStorage.getItem('fdtest_user') || 'null')
  }),
  getters: {
    isLoggedIn: (state) => !!state.token,
    isAdmin: (state) => state.user?.role === 'ADMIN',
    displayName: (state) => state.user?.nickname || state.user?.username || ''
  },
  actions: {
    async login(form) {
      const data = await loginApi(form)
      this.token = data.token
      this.user = data.user
      localStorage.setItem('fdtest_token', data.token)
      localStorage.setItem('fdtest_user', JSON.stringify(data.user))
    },
    async register(form) {
      return registerApi(form)
    },
    async loadMe() {
      const me = await fetchMe()
      this.user = me
      localStorage.setItem('fdtest_user', JSON.stringify(me))
    },
    logout() {
      this.token = ''
      this.user = null
      localStorage.removeItem('fdtest_token')
      localStorage.removeItem('fdtest_user')
    }
  }
})
