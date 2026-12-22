<template>
  <div>
    <el-card>
      <template #header>对账文件导入</template>
      <el-form inline>
        <el-form-item label="渠道">
          <el-select v-model="form.channelCode" style="width: 140px">
            <el-option label="WECHAT" value="WECHAT" />
            <el-option label="ALIPAY" value="ALIPAY" />
            <el-option label="UNIONPAY" value="UNIONPAY" />
          </el-select>
        </el-form-item>
        <el-form-item label="账期">
          <el-date-picker v-model="form.bizDate" type="date" value-format="YYYY-MM-DD" style="width: 150px" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="loading" @click="doImport">导入并核对</el-button>
        </el-form-item>
      </el-form>
      <el-alert
        v-if="importResult"
        type="success"
        :closable="false"
        show-icon
        :title="`批次 ${importResult.batchNo}：渠道 ${importResult.totalCount} 笔 / 内部匹配 ${importResult.matchedCount} 笔 / 差错 ${importResult.diffCount} 笔 / 匹配率 ${importResult.matchRate} / 耗时 ${importResult.elapsedMillis}ms`"
      />
    </el-card>

    <el-card class="mt">
      <template #header>
        <div class="head">
          <span>对账批次</span>
          <el-button size="small" @click="loadBatches">刷新</el-button>
        </div>
      </template>
      <el-table :data="batches" size="small" empty-text="还没有批次">
        <el-table-column prop="batchNo" label="批次号" width="200" />
        <el-table-column prop="channelCode" label="渠道" width="100" />
        <el-table-column prop="bizDate" label="账期" width="110" />
        <el-table-column prop="totalCount" label="渠道笔数" width="100" />
        <el-table-column prop="matchedCount" label="内部匹配" width="100" />
        <el-table-column prop="diffCount" label="差错" width="80" />
        <el-table-column prop="status" label="状态" width="100" />
        <el-table-column label="操作" width="100">
          <template #default="{ row }">
            <el-button link type="primary" @click="viewDiffs(row)">看差错</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-card class="mt">
      <template #header>
        <div class="head">
          <span>差错明细 {{ currentBatch ? '· ' + currentBatch : '' }}</span>
          <el-select v-model="diffType" placeholder="全部类型" clearable size="small" style="width: 150px" @change="loadDiffs">
            <el-option label="仅渠道有" value="CHANNEL_ONLY" />
            <el-option label="仅内部有" value="INTERNAL_ONLY" />
            <el-option label="金额不符" value="AMOUNT_MISMATCH" />
            <el-option label="状态不符" value="STATUS_MISMATCH" />
          </el-select>
        </div>
      </template>
      <el-table :data="diffs" size="small" empty-text="无差错">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="channelTxnNo" label="渠道流水号" width="200" />
        <el-table-column prop="cardNo" label="卡号" width="150" />
        <el-table-column label="金额（元）" width="110">
          <template #default="{ row }">{{ row.amountCent == null ? '-' : (row.amountCent / 100).toFixed(2) }}</template>
        </el-table-column>
        <el-table-column prop="diffType" label="差错类型" width="140" />
        <el-table-column prop="status" label="状态" width="90" />
        <el-table-column label="操作" width="160">
          <template #default="{ row }">
            <el-button v-if="row.status !== 'CLOSED'" link type="primary" @click="closeDiff(row)">关闭</el-button>
            <span v-else class="done">已处理</span>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-card class="mt">
      <template #header>
        <div class="head">
          <span>试算平衡（全部科目 借方合计 = 贷方合计）</span>
          <el-button size="small" @click="loadTrial">重算</el-button>
        </div>
      </template>
      <el-table :data="trial" size="small" empty-text="暂无凭证" show-summary :summary-method="getSummaries">
        <el-table-column prop="accountCode" label="科目" width="100" />
        <el-table-column prop="accountName" label="名称" width="170" />
        <el-table-column label="借方（元）" width="110">
          <template #default="{ row }">{{ (Number(row.debitCent || row.debit || 0) / 100).toFixed(2) }}</template>
        </el-table-column>
        <el-table-column label="贷方（元）" width="110">
          <template #default="{ row }">{{ (Number(row.creditCent || row.credit || 0) / 100).toFixed(2) }}</template>
        </el-table-column>
        <el-table-column label="科目净额（元）">
          <template #default="{ row }">
            <span class="muted">{{ trialDiff(row) }}</span>
          </template>
        </el-table-column>
      </el-table>
      <div class="balance-line">
        借方合计 <b>{{ (sumDebit / 100).toFixed(2) }}</b> 元　贷方合计
        <b>{{ (sumCredit / 100).toFixed(2) }}</b> 元　差额
        <b :class="balanced ? 'ok' : 'bad'">{{ ((sumDebit - sumCredit) / 100).toFixed(2) }}</b> 元
        <span v-if="balanced" class="ok">（平衡）</span>
        <span v-else class="bad">（不平衡，检查分录）</span>
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import http from '../api/http'

const form = ref({ channelCode: 'WECHAT', bizDate: '2026-12-16' })
const importResult = ref(null)
const batches = ref([])
const diffs = ref([])
const currentBatch = ref('')
const diffType = ref('')
const trial = ref([])
const loading = ref(false)

const err = (e, d) => e?.response?.data?.message || e?.message || d

const doImport = async () => {
  loading.value = true
  try {
    const res = await http.post('/api/finance/recon/import', form.value)
    importResult.value = res.data
    ElMessage.success('导入完成')
    loadBatches()
    if (res.data?.batchNo) {
      currentBatch.value = res.data.batchNo
      loadDiffs()
    }
  } catch (e) {
    ElMessage.error(err(e, '导入失败'))
  } finally {
    loading.value = false
  }
}

const loadBatches = async () => {
  try {
    const res = await http.get('/api/finance/recon/batches')
    batches.value = res.data || []
    // 默认选中最新批次，避免差错明细一片空白让人以为出错了
    if (!currentBatch.value && batches.value.length) {
      currentBatch.value = batches.value[0].batchNo
      loadDiffs()
    }
  } catch (e) {
    ElMessage.error(err(e, '加载批次失败'))
  }
}

const viewDiffs = (row) => {
  currentBatch.value = row.batchNo
  loadDiffs()
}

const loadDiffs = async () => {
  try {
    const res = await http.get('/api/finance/recon/diffs', {
      params: { batchNo: currentBatch.value || undefined, diffType: diffType.value || undefined }
    })
    diffs.value = res.data || []
  } catch (e) {
    ElMessage.error(err(e, '加载差错失败'))
  }
}

const closeDiff = async (row) => {
  try {
    const { value } = await ElMessageBox.prompt('填写处理方式：SUPPLEMENT 补单 / REVERSE 冲正 / HANG 挂账 / CLOSE 关闭', '处理差错', {
      inputValue: 'CLOSE'
    })
    await http.post(`/api/finance/recon/diffs/${row.id}/close`, { handleType: value, remark: '页面处理' })
    ElMessage.success('已处理')
    loadDiffs()
  } catch (e) {
    if (e !== 'cancel') ElMessage.error(err(e, '处理失败'))
  }
}

const loadTrial = async () => {
  try {
    const res = await http.get('/api/finance/trial-balance')
    // 后端为 jdbc 原生查询，字段是下划线风格；统一转成驼峰供表格使用
    trial.value = (res.data || []).map((r) => ({
      accountCode: r.account_code ?? r.accountCode ?? r.account,
      accountName: r.account_name ?? r.accountName ?? '',
      debitCent: r.debit_cent ?? r.debitCent ?? 0,
      creditCent: r.credit_cent ?? r.creditCent ?? 0,
    }))
  } catch (e) {
    ElMessage.error(err(e, '加载试算平衡失败'))
  }
}

const trialDiff = (row) => {
  const d = Number(row.debitCent || row.debit_cent || row.debit || 0)
  const c = Number(row.creditCent || row.credit_cent || row.credit || 0)
  return ((d - c) / 100).toFixed(2)
}

// 试算平衡的判据是"全表借方合计 = 贷方合计"，不是每个科目净额为 0
const sumDebit = computed(() => trial.value.reduce((s, r) => s + Number(r.debitCent || 0), 0))
const sumCredit = computed(() => trial.value.reduce((s, r) => s + Number(r.creditCent || 0), 0))
const balanced = computed(() => sumDebit.value === sumCredit.value)

const getSummaries = ({ columns }) =>
  columns.map((_, i) => {
    if (i === 0) return '合计'
    if (i === 1) return ''
    if (i === 2) return (sumDebit.value / 100).toFixed(2)
    if (i === 3) return (sumCredit.value / 100).toFixed(2)
    return ((sumDebit.value - sumCredit.value) / 100).toFixed(2)
  })
const diffClass = (row) => (trialDiff(row) === '0.00' ? 'ok' : 'bad')

onMounted(() => {
  loadBatches()
  loadTrial()
})
</script>

<style scoped>
.mt { margin-top: 16px; }
.head { display: flex; align-items: center; justify-content: space-between; }
.ok { color: #67c23a; }
.bad { color: #f56c6c; font-weight: 700; }
.done { color: #909399; font-size: 12px; }
.muted { color: #606266; }
.balance-line { margin-top: 10px; font-size: 13px; color: #303133; }
.balance-line b { margin: 0 2px; }
</style>