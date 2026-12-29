<template>
  <div class="dashboard">
    <div class="welcome">
      <div>
        <h2 class="welcome-title">欢迎回来，{{ userStore.displayName }}</h2>
        <p class="welcome-sub">FDtest 安全实训平台 · 基础平台已就绪</p>
      </div>
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新状态</el-button>
    </div>

    <el-row :gutter="16" class="stat-row">
      <el-col :xs="24" :sm="12" :lg="6">
        <div class="stat-card">
          <div class="stat-label">后端服务</div>
          <div class="stat-value" :class="status ? 'ok' : 'bad'">{{ status ? '运行中' : '不可用' }}</div>
          <div class="stat-hint">version {{ status?.version || '-' }}</div>
        </div>
      </el-col>
      <el-col :xs="24" :sm="12" :lg="6">
        <div class="stat-card">
          <div class="stat-label">MySQL 数据库</div>
          <div class="stat-value" :class="status?.database ? 'ok' : 'bad'">
            {{ status?.database ? '已连接' : '未连接' }}
          </div>
          <div class="stat-hint">主数据存储</div>
        </div>
      </el-col>
      <el-col :xs="24" :sm="12" :lg="6">
        <div class="stat-card">
          <div class="stat-label">Redis</div>
          <div class="stat-value" :class="status?.redis ? 'ok' : 'bad'">
            {{ status?.redis ? '已连接' : '未连接' }}
          </div>
          <div class="stat-hint">缓存与会话辅助</div>
        </div>
      </el-col>
      <el-col :xs="24" :sm="12" :lg="6">
        <div class="stat-card">
          <div class="stat-label">平台数据</div>
          <div class="stat-value neutral">{{ status?.userCount ?? '-' }} <span class="unit">用户</span></div>
          <div class="stat-hint">累计审计事件 {{ status?.auditCount ?? '-' }} 条</div>
        </div>
      </el-col>
    </el-row>

    <el-card shadow="never" class="info-card">
      <template #header>
        <span class="card-title">平台说明</span>
      </template>
      <el-steps :active="1" align-center finish-status="success">
        <el-step title="基础平台" description="认证会话、权限控制、审计日志、前端框架" />
        <el-step title="靶场场景" description="Web 漏洞场景与调度服务（后续接入）" />
        <el-step title="智能助手" description="大模型问答、RAG 与安全护栏（后续接入）" />
      </el-steps>
      <p class="server-time">服务器时间：{{ status?.time || '-' }}</p>
    </el-card>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { Refresh } from '@element-plus/icons-vue'
import { fetchStatus } from '../api/platform'
import { useUserStore } from '../store/user'

const userStore = useUserStore()
const status = ref(null)
const loading = ref(false)

const load = async () => {
  loading.value = true
  try {
    status.value = await fetchStatus()
  } catch (e) {
    status.value = null
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.welcome {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 20px;
}

.welcome-title {
  margin: 0 0 4px;
  font-size: 22px;
  color: #1f4e79;
}

.welcome-sub {
  margin: 0;
  color: #6b7280;
  font-size: 14px;
}

.stat-row {
  margin-bottom: 4px;
}

.stat-card {
  background: #fff;
  border-radius: 10px;
  padding: 20px;
  margin-bottom: 16px;
  border: 1px solid #e6eaf0;
}

.stat-label {
  font-size: 13px;
  color: #6b7280;
  margin-bottom: 10px;
}

.stat-value {
  font-size: 24px;
  font-weight: 600;
  margin-bottom: 8px;
}

.stat-value.ok {
  color: #2e8b8b;
}

.stat-value.bad {
  color: #b85c5c;
}

.stat-value.neutral {
  color: #1f4e79;
}

.unit {
  font-size: 14px;
  font-weight: 400;
  color: #6b7280;
}

.stat-hint {
  font-size: 12px;
  color: #9aa3af;
}

.info-card {
  border-radius: 10px;
}

.card-title {
  font-weight: 600;
  color: #2b2f36;
}

.server-time {
  margin: 20px 0 0;
  text-align: center;
  color: #9aa3af;
  font-size: 13px;
}
</style>

