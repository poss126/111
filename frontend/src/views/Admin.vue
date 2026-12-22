<template>
  <div>
    <el-tabs v-model="tab">
      <el-tab-pane label="商户" name="merchant">
        <el-table :data="merchants" size="small" empty-text="无数据">
          <el-table-column prop="merchantNo" label="商户号" width="140" />
          <el-table-column prop="name" label="名称" min-width="180" />
          <el-table-column prop="feeRateBp" label="费率(bp)" width="100" />
          <el-table-column prop="status" label="状态" width="90" />
          <el-table-column prop="createdAt" label="创建时间" width="170" />
        </el-table>
      </el-tab-pane>

      <el-tab-pane label="终端" name="terminal">
        <el-table :data="terminals" size="small" empty-text="无数据">
          <el-table-column prop="terminalNo" label="终端号" width="140" />
          <el-table-column prop="merchantNo" label="所属商户" width="140" />
          <el-table-column prop="currentKeyVersion" label="密钥版本" width="100" />
          <el-table-column prop="status" label="状态" width="100" />
        </el-table>
      </el-tab-pane>

      <el-tab-pane label="用户" name="user">
        <div class="bar">
          <el-input v-model="userKeyword" placeholder="按用户名过滤" size="small" style="width: 200px" @change="loadUsers" />
          <el-pagination
            v-model:current-page="userPage"
            :page-size="userSize"
            :total="userTotal"
            layout="prev, pager, next, total"
            small
            @current-change="loadUsers"
          />
        </div>
        <el-table :data="users" size="small" empty-text="无数据">
          <el-table-column prop="id" label="ID" width="100" />
          <el-table-column prop="username" label="用户名" width="140" />
          <el-table-column prop="realName" label="姓名" width="120" />
          <el-table-column prop="role" label="角色" width="110" />
          <el-table-column prop="status" label="状态" width="90" />
          <el-table-column label="锁定至" width="170">
            <template #default="{ row }">{{ row.lockedUntil || '-' }}</template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <el-tab-pane label="卡管理" name="card">
        <el-form inline>
          <el-form-item label="卡号">
            <el-input v-model="cardNo" size="small" style="width: 200px" placeholder="CARD0001" />
          </el-form-item>
          <el-form-item>
            <el-button size="small" type="danger" @click="freeze(true)">冻结</el-button>
            <el-button size="small" type="success" @click="freeze(false)">解冻</el-button>
          </el-form-item>
        </el-form>
      </el-tab-pane>

      <el-tab-pane label="审计日志" name="audit">
        <div class="bar">
          <span class="tip">最近 100 条关键操作</span>
          <el-button size="small" @click="loadAudit">刷新</el-button>
        </div>
        <el-table :data="audits" size="small" empty-text="无日志">
          <el-table-column prop="id" label="ID" width="80" />
          <el-table-column prop="action" label="动作" width="160" />
          <el-table-column prop="targetType" label="对象类型" width="130" />
          <el-table-column prop="targetId" label="对象ID" width="120" />
          <el-table-column prop="detail" label="详情" min-width="220" />
          <el-table-column prop="operator" label="操作人" width="120" />
          <el-table-column prop="createdAt" label="时间" width="170" />
        </el-table>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup>
import { ref, onMounted, watch } from 'vue'
import { ElMessage } from 'element-plus'
import http from '../api/http'

const tab = ref('merchant')
const merchants = ref([])
const terminals = ref([])
const users = ref([])
const audits = ref([])
const userPage = ref(1)
const userSize = 10
const userTotal = ref(0)
const userKeyword = ref('')
const cardNo = ref('')

const err = (e, d) => e?.response?.data?.message || e?.message || d

const loadMerchants = async () => {
  try {
    const res = await http.get('/api/admin/merchants')
    merchants.value = res.data || []
  } catch (e) {
    ElMessage.error(err(e, '加载商户失败'))
  }
}
const loadTerminals = async () => {
  try {
    const res = await http.get('/api/admin/terminals')
    terminals.value = res.data || []
  } catch (e) {
    ElMessage.error(err(e, '加载终端失败'))
  }
}
const loadUsers = async () => {
  try {
    const res = await http.get('/api/admin/users', {
      params: { page: userPage.value, size: userSize, keyword: userKeyword.value || undefined }
    })
    users.value = res.data.records || res.data.list || []
    userTotal.value = res.data.total || 0
  } catch (e) {
    ElMessage.error(err(e, '加载用户失败'))
  }
}
const loadAudit = async () => {
  try {
    const res = await http.get('/api/admin/audit-logs', { params: { limit: 100 } })
    audits.value = res.data || []
  } catch (e) {
    ElMessage.error(err(e, '加载审计失败'))
  }
}
const freeze = async (on) => {
  if (!cardNo.value) {
    ElMessage.warning('请输入卡号')
    return
  }
  try {
    await http.post(`/api/admin/cards/${cardNo.value}/${on ? 'freeze' : 'unfreeze'}`)
    ElMessage.success(on ? '已冻结' : '已解冻')
  } catch (e) {
    ElMessage.error(err(e, '操作失败'))
  }
}

watch(tab, (v) => {
  if (v === 'merchant' && !merchants.value.length) loadMerchants()
  if (v === 'terminal' && !terminals.value.length) loadTerminals()
  if (v === 'user' && !users.value.length) loadUsers()
  if (v === 'audit' && !audits.value.length) loadAudit()
})

onMounted(() => {
  loadMerchants()
  loadTerminals()
  loadUsers()
  loadAudit()
})
</script>

<style scoped>
.bar { display: flex; align-items: center; justify-content: space-between; margin-bottom: 12px; }
.tip { font-size: 12px; color: #909399; }
</style>