<template>
  <div>
    <el-row :gutter="16">
      <el-col :span="12">
        <el-card>
          <template #header>被扫收款（商户建单 → 持卡人确认）</template>
          <el-form label-width="100px">
            <el-form-item label="终端号">
              <el-input v-model="order.terminalNo" placeholder="例如 T0001" />
            </el-form-item>
            <el-form-item label="持卡人卡号">
              <el-input v-model="order.cardNo" placeholder="16 位卡号或 CARD0001" />
            </el-form-item>
            <el-form-item label="金额（元）">
              <el-input v-model="order.amountYuan" placeholder="例如 12.50" />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="loading" @click="createOrder">建单</el-button>
            </el-form-item>
          </el-form>
          <el-alert
            v-if="created"
            :title="`订单 ${created.orderNo} 已创建，金额 ${(created.amountCent / 100).toFixed(2)} 元`"
            :description="created.needPassword ? '超过 50 元，持卡人确认时需输入支付密码' : '≤50 元，持卡人可免密确认'"
            type="success"
            :closable="false"
            show-icon
          />
        </el-card>

        <el-card class="mt">
          <template #header>主扫扣款（扫持卡人付款码）</template>
          <el-form label-width="100px">
            <el-form-item label="终端号">
              <el-input v-model="scan.terminalNo" placeholder="例如 T0001" />
            </el-form-item>
            <el-form-item label="付款码">
              <el-input v-model="scan.payCode" placeholder="持卡人页面上显示的 6 位码" />
            </el-form-item>
            <el-form-item label="金额（元）">
              <el-input v-model="scan.amountYuan" placeholder="例如 8.00" />
            </el-form-item>
            <el-form-item>
              <el-button type="success" :loading="loading" @click="mainScan">扣款</el-button>
            </el-form-item>
          </el-form>
          <el-alert
            type="warning"
            :closable="false"
            title="签名说明"
            description="页面固定发送 X-Term-Sign: sign=demo。v1.0 只判 sign 非空即可通过；v1.1 必须用终端真实密钥做 HMAC-SHA256 签名，请用 scripts/attack-v5-signature.sh 演示。"
            show-icon
          />
        </el-card>
      </el-col>

      <el-col :span="12">
        <el-card>
          <template #header>本次会话操作记录</template>
          <el-empty v-if="!logs.length" description="尚无操作" />
          <el-timeline v-else>
            <el-timeline-item
              v-for="(l, i) in logs"
              :key="i"
              :type="l.ok ? 'success' : 'danger'"
              :timestamp="l.time"
            >
              <div class="log-title">{{ l.action }}</div>
              <div class="log-body">{{ l.detail }}</div>
            </el-timeline-item>
          </el-timeline>
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import http from '../api/http'

const order = ref({ terminalNo: 'T0001', cardNo: '', amountYuan: '' })
const scan = ref({ terminalNo: 'T0001', payCode: '', amountYuan: '' })
const created = ref(null)
const loading = ref(false)
const logs = ref([])

const toCent = (v) => {
  const n = Number(v)
  return Number.isFinite(n) ? Math.round(n * 100) : NaN
}
const now = () => new Date().toLocaleTimeString()
const push = (ok, action, detail) => logs.value.unshift({ ok, action, detail, time: now() })

const createOrder = async () => {
  const cent = toCent(order.value.amountYuan)
  if (!order.value.cardNo || !Number.isFinite(cent)) {
    ElMessage.warning('请填写卡号与金额')
    return
  }
  loading.value = true
  try {
    const res = await http.post('/api/merchant/orders', {
      cardNo: order.value.cardNo,
      amountCent: cent,
      terminalNo: order.value.terminalNo
    })
    created.value = res.data
    push(true, '建单成功', `${res.data.orderNo} · ${(res.data.amountCent / 100).toFixed(2)} 元`)
    ElMessage.success('建单成功，请让持卡人确认')
  } catch (e) {
    const msg = e?.response?.data?.message || e?.message || '建单失败'
    push(false, '建单失败', msg)
    ElMessage.error(msg)
  } finally {
    loading.value = false
  }
}

const mainScan = async () => {
  const cent = toCent(scan.value.amountYuan)
  if (!scan.value.payCode || !Number.isFinite(cent)) {
    ElMessage.warning('请填写付款码与金额')
    return
  }
  loading.value = true
  try {
    const res = await http.post(
      '/api/merchant/pay/main-scan',
      {
        payCode: scan.value.payCode,
        amountCent: cent,
        terminalNo: scan.value.terminalNo
      },
      { headers: { 'X-Term-Sign': 'sign=demo' } }
    )
    push(true, '主扫扣款成功', `${res.data.orderNo} · ${(res.data.amountCent / 100).toFixed(2)} 元`)
    ElMessage.success('扣款成功')
  } catch (e) {
    const msg = e?.response?.data?.message || e?.message || '扣款失败'
    push(false, '主扫扣款失败', msg)
    ElMessage.error(msg)
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.mt { margin-top: 16px; }
.log-title { font-weight: 600; font-size: 13px; }
.log-body { font-size: 12px; color: #909399; margin-top: 2px; }
</style>