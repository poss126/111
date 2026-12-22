import { createRouter, createWebHistory } from 'vue-router'
import Login from '../views/Login.vue'
import Layout from '../views/Layout.vue'
import Cards from '../views/Cards.vue'
import Merchant from '../views/Merchant.vue'
import Finance from '../views/Finance.vue'
import Admin from '../views/Admin.vue'

const routes = [
  { path: '/login', name: 'Login', component: Login },
  {
    path: '/',
    component: Layout,
    meta: { requiresAuth: true },
    children: [
      { path: '', redirect: '/cards' },
      { path: 'cards', name: 'Cards', component: Cards },
      { path: 'merchant', name: 'Merchant', component: Merchant, meta: { roles: ['MERCHANT', 'ADMIN'] } },
      { path: 'finance', name: 'Finance', component: Finance, meta: { roles: ['FINANCE', 'ADMIN'] } },
      { path: 'admin', name: 'Admin', component: Admin, meta: { roles: ['ADMIN'] } }
    ]
  },
  { path: '/:pathMatch(.*)*', redirect: '/cards' }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

router.beforeEach((to) => {
  const token = localStorage.getItem('token')
  if (to.meta.requiresAuth && !token) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  if (to.path === '/login' && token) {
    return '/cards'
  }
  // meta.roles 仅控制前端菜单与路由可见性；真正的数据权限必须在后端 Service/Mapper 校验
  const required = to.meta.roles
  if (required) {
    const user = JSON.parse(localStorage.getItem('user') || 'null')
    const roles = user?.roles || []
    if (!required.some((r) => roles.includes(r))) {
      return '/cards'
    }
  }
  return true
})

export default router