import { createRouter, createWebHistory } from 'vue-router'

const routes = [
  {
    path: '/login',
    name: 'login',
    component: () => import('../views/Login.vue'),
    meta: { title: '登录', guestOnly: true }
  },
  {
    path: '/register',
    name: 'register',
    component: () => import('../views/Register.vue'),
    meta: { title: '注册', guestOnly: true }
  },
  {
    path: '/',
    component: () => import('../layouts/MainLayout.vue'),
    meta: { requiresAuth: true },
    children: [
      {
        path: '',
        name: 'dashboard',
        component: () => import('../views/Dashboard.vue'),
        meta: { title: '平台概览' }
      },
      {
        path: 'scenarios',
        name: 'scenarios',
        component: () => import('../views/Scenarios.vue'),
        meta: { title: '场景大厅' }
      },
      {
        path: 'progress',
        name: 'progress',
        component: () => import('../views/Progress.vue'),
        meta: { title: '我的进度' }
      },
      {
        path: 'audit',
        name: 'audit',
        component: () => import('../views/AuditLogs.vue'),
        meta: { title: '审计日志', admin: true }
      },
      {
        path: 'profile',
        name: 'profile',
        component: () => import('../views/Profile.vue'),
        meta: { title: '个人中心' }
      }
    ]
  },
  {
    path: '/:pathMatch(.*)*',
    name: 'not-found',
    component: () => import('../views/NotFound.vue'),
    meta: { title: '页面不存在' }
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

router.beforeEach((to) => {
  const token = localStorage.getItem('fdtest_token')
  const user = JSON.parse(localStorage.getItem('fdtest_user') || 'null')

  if (to.meta.requiresAuth && !token) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  if (to.meta.guestOnly && token) {
    return { path: '/' }
  }
  if (to.meta.admin && user?.role !== 'ADMIN') {
    return { path: '/' }
  }
  return true
})

router.afterEach((to) => {
  document.title = to.meta.title ? `${to.meta.title} - FDtest 安全实训平台` : 'FDtest 安全实训平台'
})

export default router
