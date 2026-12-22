<template>
  <el-container class="layout">
    <el-header class="header">
      <div class="brand">
        <span class="dot"></span>
        <span class="name">AGT02-S2 校园一卡通</span>
        <el-tag size="small" :type="envType" class="env-tag">{{ envLabel }}</el-tag>
      </div>
      <div class="right">
        <span class="user">{{ user?.username }} · {{ roleLabel }}</span>
        <el-button link @click="logout">退出</el-button>
      </div>
    </el-header>
    <el-container>
      <el-aside width="196px" class="aside">
        <el-menu :default-active="route.path" router class="menu">
          <el-menu-item v-for="m in menus" :key="m.path" :index="m.path">
            <span>{{ m.label }}</span>
          </el-menu-item>
        </el-menu>
      </el-aside>
      <el-main class="main">
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>

<script setup>
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'

const route = useRoute()
const router = useRouter()
const user = JSON.parse(localStorage.getItem('user') || 'null')
const roles = user?.roles || []

const menus = computed(() => {
  const list = []
  if (roles.includes('STUDENT') || roles.includes('ADMIN')) {
    list.push({ path: '/cards', label: '我的卡与流水' })
  }
  if (roles.includes('MERCHANT') || roles.includes('ADMIN')) {
    list.push({ path: '/merchant', label: '商户终端' })
  }
  if (roles.includes('FINANCE') || roles.includes('ADMIN')) {
    list.push({ path: '/finance', label: '对账与差错' })
  }
  if (roles.includes('ADMIN')) {
    list.push({ path: '/admin', label: '平台管理' })
  }
  return list.length ? list : [{ path: '/cards', label: '我的卡与流水' }]
})

const roleLabel = computed(() => roles.join(' / ') || '无角色')

// 8080 为 vuln，8081/81 为 fixed；用端口粗略区分，便于演示对照
const isFixed = window.location.port === '81' || window.location.port === '8081'
const envLabel = isFixed ? 'v1.1 fixed' : 'v1.0 vuln'
const envType = isFixed ? 'success' : 'warning'

const logout = () => {
  localStorage.removeItem('token')
  localStorage.removeItem('user')
  router.replace('/login')
}
</script>

<style scoped>
.layout { height: 100vh; }
.header {
  display: flex; align-items: center; justify-content: space-between;
  background: #1f2d3d; color: #fff; height: 56px;
}
.brand { display: flex; align-items: center; gap: 8px; }
.dot { width: 8px; height: 8px; border-radius: 50%; background: #67c23a; display: inline-block; }
.name { font-weight: 600; letter-spacing: .5px; }
.env-tag { margin-left: 6px; }
.right { display: flex; align-items: center; gap: 12px; }
.user { font-size: 13px; opacity: .85; }
.aside { background: #fff; border-right: 1px solid #ebeef5; }
.menu { border-right: none; }
.main { background: #f5f7fa; padding: 16px; overflow: auto; }
</style>