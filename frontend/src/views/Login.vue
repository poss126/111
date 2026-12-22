<template>
  <div class="login-page">
    <el-card class="login-card">
      <template #header>
        <div class="title">安全编程实践脚手架</div>
        <div class="subtitle">按题目任务书替换账号与页面</div>
      </template>
      <el-form :model="form" label-width="64px" @submit.prevent="submit">
        <el-form-item label="账号">
          <el-input v-model="form.username" placeholder="demo" autocomplete="username" />
        </el-form-item>
        <el-form-item label="密码">
          <el-input
            v-model="form.password"
            type="password"
            show-password
            placeholder="demo123"
            autocomplete="current-password"
            @keyup.enter="submit"
          />
        </el-form-item>
        <el-button type="primary" :loading="loading" class="submit" @click="submit">登录</el-button>
      </el-form>
      <div class="hint">演示账号：demo / demo123</div>
    </el-card>
  </div>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import http from '../api/http'

const route = useRoute()
const router = useRouter()
const loading = ref(false)
const form = reactive({ username: '', password: '' })

const submit = async () => {
  if (!form.username || !form.password) {
    ElMessage.warning('请输入账号和密码')
    return
  }
  loading.value = true
  try {
    const result = await http.post('/api/auth/login', {
      username: form.username,
      password: form.password
    })
    localStorage.setItem('token', result.data.token)
    localStorage.setItem('user', JSON.stringify(result.data.user))
    router.replace(route.query.redirect || '/')
  } catch (e) {
    ElMessage.error(e?.response?.data?.message || e?.message || '登录失败')
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login-page {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 100vh;
  padding: 24px;
}
.login-card {
  width: 420px;
  max-width: 100%;
}
.title {
  font-size: 20px;
  font-weight: 600;
}
.subtitle {
  margin-top: 6px;
  color: #909399;
  font-size: 13px;
}
.submit {
  width: 100%;
}
.hint {
  margin-top: 12px;
  color: #909399;
  font-size: 12px;
}
</style>
