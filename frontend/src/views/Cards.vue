<template>
  <div>
    <el-row :gutter="16">
      <el-col :span="14">
        <el-card>
          <template #header>
            <div class="card-head">
              <span>我的卡</span>
              <div>
                <el-button size="small" @click="loadCards">刷新</el-button>
                <el-button size="small" type="primary" @click="openCard">开新卡</el-button>
              </div>
            </div>
          </template>
          <el-table :data="cards" size="small" empty-text="还没有卡，点「开新卡」创建">
            <el-table-column prop="cardNo" label="卡号" width="180" />
            <el-table-column label="余额（元）" width="110">
              <template #default="{ row }">{{ yuan(row.balanceCent) }}</template>
            </el-table-column>
            <el-table-column prop="status" label="状态" width="90" />
            <el-table-column label="操作" min-width="220">
              <template #default="{ row }">
                <el-button link type="primary" @click="selectCard(row)">查看流水</el-button>
                <el-button link type="success" @click="issueCode(row)">付款码</el-button>
                <el-button link type="warning" @click="reportLost(row)">挂失</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-card>

        <el-card class="mt">
          <template #header>
            <div class="card-head">
              <span>流水 {{ currentCard ? '· ' + currentCard.cardNo : '' }}</span>
              <el-pagination
                v-model:current-page="page"
                :page-size="size"
                :total="total"
                layout="prev, pager, next"
                small
                @current-change="loadLedger"
              />
            </div>
          </template>
          <el-table :data="ledger" size="small" empty-text="选择一张卡查看流水">
            <el-table-column prop="txnType" label="类型" width="90" />
            <el-table-column label="金额（元）" width="110">
              <template #default="{ row }">{{ yuan(row.amountCent) }}</template>
            </el-table-column>
            <el-table-column label="余额（元）" width="110">
              <template #default="{ row }">{{ yuan(row.balanceAfterCent) }}</template>
            </el-table-column>
            <el-table-column prop="bizDate" label="账期" width="110" />
            <el-table-column prop="createdAt" label="时间" min-width="160" />
            <el-table-column prop="remark" label="备注" min-width="120" />
          </el-table>
        </el-card>
      </el-col>

      <el-col :span="10">
        <el-card>
          <template #header>充值</template>
          <el-form label-width="90px">
            <el-form-item label="卡号">
              <el-select v-model="recharge.cardNo" placeholder="选择卡" style="width: 100%">
                <el-option v-for="c in cards" :key="c.cardNo" :label="c.cardNo" :value="c.cardNo" />
              </el-select>
            </el-form-item>
            <el-form-item label="金额（元）">
              <el-input v-model="recharge.amountYuan" placeholder="例如 50" />
            </el-form-item>
            <el-form-item label="渠道">
              <el-select v-model="recharge.channelCode" style="width: 100%">
                <el-option label="微信" value="WECHAT" />
                <el-option label="支付宝" value="ALIPAY" />
                <el-option label="银联" value="UNIONPAY" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="loading" @click="doRecharge">下单</el-button>
            </el-form-item>
          </el-form>
          <el-alert
            v-if="lastRecharge"
            :title="`订单 ${lastRecharge.rechargeNo} 已创建，${lastRecharge.amountYuan} 元`"
            type="success"
            :closable="false"
            show-icon
          />
          <el-divider />
          <div class="pay-code" v-if="payCode">
            <div class="code-label">付款码（60 秒有效，一次性）</div>
            <div class="code">{{ payCode }}</div>
            <div class="code-tip">商户在「商户终端」页输入此码完成扣款</div>
          </div>
        </el-card>

        <el-card class="mt">
          <template #header>确认付款（商户建单后）</template>
          <el-form label-width="90px">
            <el-form-item label="订单号">
              <el-input v-model="confirm.orderNo" placeholder="商户页面显示的 O 开头订单号" />
            </el-form-item>
            <el-form-item label="支付密码">
              <el-input v-model="confirm.payPassword" type="password" placeholder="≤50 元可留空" show-password />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="loading" @click="doConfirm">确认支付</el-button>
            </el-form-item>
          </el-form>
        </el-card>

        <el-card class="mt">
          <template #header>申请退款</template>
          <el-form label-width="90px">
            <el-form-item label="订单号">
              <el-input v-model="refund.orderNo" placeholder="消费订单号 O..." />
            </el-form-item>
            <el-form-item label="金额（元）">
              <el-input v-model="refund.amountYuan" placeholder="部分退款填小于原单的金额" />
            </el-form-item>
            <el-form-item>
              <el-button type="warning" :loading="loading" @click="doRefund">提交退款</el-button>
            </el-form-item>
          </el-form>
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import http from '../api/http'

const cards = ref([])
const currentCard = ref(null)
const ledger = ref([])
const total = ref(0)
const page = ref(1)
const size = 10
const loading = ref(false)
const lastRecharge = ref(null)
const payCode = ref('')

const recharge = ref({ cardNo: '', amountYuan: '', channelCode: 'WECHAT' })
const refund = ref({ orderNo: '', amountYuan: '' })
const confirm = ref({ orderNo: '', payPassword: '' })

const yuan = (cent) => (Number(cent || 0) / 100).toFixed(2)
const toCent = (v) => {
  const n = Number(v)
  return Number.isFinite(n) ? Math.round(n * 100) : NaN
}

const loadCards = async () => {
  try {
    const res = await http.get('/api/cards')
    cards.value = res.data || []
    if (!recharge.value.cardNo && cards.value.length) {
      recharge.value.cardNo = cards.value[0].cardNo
    }
  } catch (e) {
    ElMessage.error(e?.response?.data?.message || e?.message || '加载失败')
  }
}

const openCard = async () => {
  try {
    await http.post('/api/cards/open', {})
    ElMessage.success('开卡成功')
    loadCards()
  } catch (e) {
    ElMessage.error(e?.response?.data?.message || e?.message || '开卡失败')
  }
}

const selectCard = (row) => {
  currentCard.value = row
  page.value = 1
  loadLedger()
}

const loadLedger = async () => {
  if (!currentCard.value) return
  try {
    const res = await http.get(`/api/cards/${currentCard.value.cardNo}/ledger`, {
      params: { page: page.value, size }
    })
    ledger.value = res.data.records || []
    total.value = res.data.total || 0
  } catch (e) {
    ElMessage.error(e?.response?.data?.message || e?.message || '加载流水失败')
  }
}

const issueCode = async (row) => {
  try {
    const res = await http.get(`/api/cards/${row.cardNo}/pay-code`)
    payCode.value = res.data.payCode
    ElMessage.success('付款码已生成，60 秒内有效')
  } catch (e) {
    ElMessage.error(e?.response?.data?.message || e?.message || '生成失败')
  }
}

const reportLost = async (row) => {
  try {
    await http.post(`/api/cards/${row.cardNo}/report-lost`)
    ElMessage.success('已挂失')
    loadCards()
  } catch (e) {
    ElMessage.error(e?.response?.data?.message || e?.message || '挂失失败')
  }
}

const doRecharge = async () => {
  const cent = toCent(recharge.value.amountYuan)
  if (!recharge.value.cardNo || !Number.isFinite(cent)) {
    ElMessage.warning('请选择卡并填写金额')
    return
  }
  loading.value = true
  try {
    const res = await http.post('/api/recharge/orders', {
      cardNo: recharge.value.cardNo,
      amountCent: cent,
      channelCode: recharge.value.channelCode
    })
    lastRecharge.value = res.data
    ElMessage.success('下单成功，等待渠道回调')
  } catch (e) {
    ElMessage.error(e?.response?.data?.message || e?.message || '下单失败')
  } finally {
    loading.value = false
  }
}

const doConfirm = async () => {
  if (!confirm.value.orderNo) {
    ElMessage.warning('请填写订单号')
    return
  }
  loading.value = true
  try {
    const res = await http.post('/api/pay/confirm', {
      orderNo: confirm.value.orderNo,
      payPassword: confirm.value.payPassword || null
    })
    ElMessage.success(`支付成功，扣款 ${yuan(res.data.amountCent)} 元`)
    confirm.value = { orderNo: '', payPassword: '' }
    loadCards()
    if (currentCard.value) loadLedger()
  } catch (e) {
    ElMessage.error(e?.response?.data?.message || e?.message || '支付失败')
  } finally {
    loading.value = false
  }
}

const doRefund = async () => {
  const cent = toCent(refund.value.amountYuan)
  if (!refund.value.orderNo || !Number.isFinite(cent)) {
    ElMessage.warning('请填写订单号与金额')
    return
  }
  loading.value = true
  try {
    const res = await http.post('/api/refunds', {
      orderNo: refund.value.orderNo,
      amountCent: cent,
      reason: '持卡人申请'
    })
    ElMessage.success(`退款成功，退款单 ${res.data.refundNo}`)
    loadCards()
  } catch (e) {
    ElMessage.error(e?.response?.data?.message || e?.message || '退款失败')
  } finally {
    loading.value = false
  }
}

onMounted(loadCards)
</script>

<style scoped>
.card-head { display: flex; align-items: center; justify-content: space-between; }
.mt { margin-top: 16px; }
.pay-code { text-align: center; }
.code-label { font-size: 13px; color: #909399; }
.code { font-size: 32px; font-weight: 700; letter-spacing: 6px; color: #409eff; margin: 8px 0; }
.code-tip { font-size: 12px; color: #c0c4cc; }
</style>