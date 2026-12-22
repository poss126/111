<template>
  <div class="home-page">
    <el-card class="home-card">
      <template #header>
        <div class="header">
          <span class="title">脚手架已跑通</span>
          <el-button @click="logout">退出登录</el-button>
        </div>
      </template>
      <p v-if="user" class="user">
        当前用户：{{ user.username }}（{{ (user.roles || []).join(', ') }}）
      </p>
      <p>后端健康检查：<code>GET /actuator/health</code></p>
      <p>示例受保护接口：<code>GET /api/auth/me</code>、<code>GET /api/demo/whoami</code></p>
      <p class="next">
        下一步：按题目任务书在 <code>backend/src/main/java/com/agtxx/app/module/</code> 下新增业务模块，
        并在 <code>frontend/src/views/</code> 增加页面。
      </p>
      <div class="actions">
        <el-button type="primary" @click="loadMe">调用 /api/auth/me</el-button>
        <el-button @click="loadWhoami">调用 /api/demo/whoami</el-button>
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import http from '../api/http'

const router = useRouter()
const user = ref(JSON.parse(localStorage.getItem('user') || 'null'))

const loadMe = async () => {
  try {
    const result = await http.get('/api/auth/me')
    ElMessage.success(`当前用户：${result.data.username}`)
  } catch (e) {
    ElMessage.error(e?.response?.data?.message || e?.message || '调用失败')
  }
}

const loadWhoami = async () => {
  try {
    const result = await http.get('/api/demo/whoami')
    ElMessage.success(`whoami：${result.data.username}`)
  } catch (e) {
    ElMessage.error(e?.response?.data?.message || e?.message || '调用失败')
  }
}

const logout = () => {
  localStorage.removeItem('token')
  localStorage.removeItem('user')
  router.replace('/login')
}
</script>

<style scoped>
.home-page {
  display: flex;
  justify-content: center;
  padding: 48px 24px;
}
.home-card {
  width: 720px;
  max-width: 100%;
}
.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.title {
  font-size: 18px;
  font-weight: 600;
}
.user {
  font-weight: 600;
}
.next {
  color: #606266;
}
.actions {
  margin-top: 16px;
}
code {
  padding: 2px 5px;
  border-radius: 3px;
  background: #f0f2f5;
  font-size: 13px;
}
</style>
