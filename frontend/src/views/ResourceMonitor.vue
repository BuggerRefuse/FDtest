<template>
  <div class="monitor-page">
    <div class="page-head">
      <div>
        <h2>资源监控</h2>
        <p>查看平台依赖健康状态、用户与学习数据规模，以及调度器实例和容器资源占用</p>
      </div>
      <div class="head-actions">
        <span class="last-updated">最近刷新：{{ lastUpdated || '-' }}</span>
        <el-switch v-model="autoRefresh" active-text="自动刷新" class="auto-switch" />
        <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
      </div>
    </div>

    <el-alert
      v-if="error"
      type="error"
      :closable="false"
      show-icon
      title="资源监控数据加载失败"
      :description="error"
    />

    <div v-loading="loading" class="monitor-body">
      <template v-if="data">
        <el-row :gutter="16">
          <el-col :xs="24" :sm="12" :xl="6">
            <div class="stat-card">
              <div class="stat-label">MySQL 数据库</div>
              <div class="stat-value" :class="serviceUp(data.database) ? 'ok' : 'bad'">
                {{ serviceUp(data.database) ? '已连接' : '异常' }}
              </div>
              <div class="stat-hint">主数据存储与业务表</div>
            </div>
          </el-col>
          <el-col :xs="24" :sm="12" :xl="6">
            <div class="stat-card">
              <div class="stat-label">Redis</div>
              <div class="stat-value" :class="serviceUp(data.redis) ? 'ok' : 'bad'">
                {{ serviceUp(data.redis) ? '已连接' : '异常' }}
              </div>
              <div class="stat-hint">会话缓存与提示计数</div>
            </div>
          </el-col>
          <el-col :xs="24" :sm="12" :xl="6">
            <div class="stat-card">
              <div class="stat-label">注册用户</div>
              <div class="stat-value neutral">{{ data.users?.total ?? 0 }}</div>
              <div class="stat-hint">其中管理员 {{ data.users?.admins ?? 0 }} 人</div>
            </div>
          </el-col>
          <el-col :xs="24" :sm="12" :xl="6">
            <div class="stat-card">
              <div class="stat-label">学习事件</div>
              <div class="stat-value neutral">{{ data.events?.total ?? 0 }}</div>
              <div class="stat-hint">审计日志 {{ data.auditLogs?.total ?? 0 }} 条</div>
            </div>
          </el-col>
        </el-row>

        <el-row :gutter="16">
          <el-col :xs="24" :xl="12">
            <el-card shadow="never" class="panel-card">
              <template #header>
                <div class="panel-header">
                  <span class="card-title">调度器状态</span>
                  <el-tag :type="data.scheduler?.available ? 'success' : 'danger'" effect="plain">
                    {{ data.scheduler?.available ? '运行中' : '不可用' }}
                  </el-tag>
                </div>
              </template>
              <template v-if="data.scheduler?.available">
                <el-row :gutter="12">
                  <el-col :span="8">
                    <div class="mini-stat">
                      <div class="mini-value">{{ data.scheduler.activeInstances ?? 0 }}</div>
                      <div class="mini-label">活跃实例</div>
                    </div>
                  </el-col>
                  <el-col :span="8">
                    <div class="mini-stat">
                      <div class="mini-value">{{ data.scheduler.maxInstancesTotal ?? '-' }}</div>
                      <div class="mini-label">全局实例上限</div>
                    </div>
                  </el-col>
                  <el-col :span="8">
                    <div class="mini-stat">
                      <div class="mini-value">{{ data.scheduler.maxInstancesPerUser ?? '-' }}</div>
                      <div class="mini-label">单用户实例上限</div>
                    </div>
                  </el-col>
                </el-row>
                <div class="quota-bar">
                  <span>全局配额占用率</span>
                  <el-progress
                    :percentage="quotaPercent"
                    :stroke-width="10"
                    :status="quotaPercent >= 90 ? 'exception' : quotaPercent >= 60 ? 'warning' : undefined"
                  />
                </div>
              </template>
              <el-alert
                v-else
                type="warning"
                :closable="false"
                show-icon
                title="调度服务连接失败"
                :description="data.scheduler?.error || '请确认 scheduler-service 已启动'"
              />
            </el-card>
          </el-col>

          <el-col :xs="24" :xl="12">
            <el-card shadow="never" class="panel-card">
              <template #header><span class="card-title">平台数据占用</span></template>
              <el-row :gutter="12">
                <el-col :span="8">
                  <div class="mini-stat">
                    <div class="mini-value">{{ data.progress?.records ?? 0 }}</div>
                    <div class="mini-label">进度记录</div>
                  </div>
                </el-col>
                <el-col :span="8">
                  <div class="mini-stat">
                    <div class="mini-value">{{ data.progress?.solved ?? 0 }}</div>
                    <div class="mini-label">已通关记录</div>
                  </div>
                </el-col>
                <el-col :span="8">
                  <div class="mini-stat">
                    <div class="mini-value">{{ data.instances?.localTotal ?? 0 }}</div>
                    <div class="mini-label">本地实例记录</div>
                  </div>
                </el-col>
              </el-row>
              <div class="status-tags">
                <el-tag
                  v-for="(count, status) in (data.instances?.byStatus || {})"
                  :key="status"
                  size="small"
                  effect="plain"
                  :type="statusTagType(status)"
                >
                  {{ status }}: {{ count }}
                </el-tag>
              </div>
            </el-card>
          </el-col>
        </el-row>

        <el-card shadow="never" class="panel-card">
          <template #header>
            <div class="panel-header">
              <span class="card-title">容器资源占用</span>
              <el-tag size="small" type="info" effect="plain">
                {{ data.scheduler?.containers?.length || 0 }} 个 fdtest 容器
              </el-tag>
            </div>
          </template>
          <el-table v-if="data.scheduler?.containers?.length" :data="data.scheduler.containers" stripe>
            <el-table-column prop="name" label="容器名称" min-width="220" />
            <el-table-column label="CPU 使用率" min-width="170">
              <template #default="{ row }">
                <div class="usage-cell">
                  <el-progress
                    :percentage="Math.min(100, Number(row.cpuPercent || 0))"
                    :stroke-width="8"
                    :show-text="false"
                  />
                  <span>{{ Number(row.cpuPercent || 0).toFixed(1) }}%</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column prop="memoryUsage" label="内存占用" min-width="180" />
            <el-table-column label="内存使用率" min-width="170">
              <template #default="{ row }">
                <div class="usage-cell">
                  <el-progress
                    :percentage="Math.min(100, Number(row.memoryPercent || 0))"
                    :stroke-width="8"
                    :show-text="false"
                    :status="Number(row.memoryPercent || 0) >= 85 ? 'exception' : undefined"
                  />
                  <span>{{ Number(row.memoryPercent || 0).toFixed(1) }}%</span>
                </div>
              </template>
            </el-table-column>
          </el-table>
          <el-empty v-else description="当前没有可采集的运行中容器" :image-size="60" />
        </el-card>

        <el-card shadow="never" class="panel-card">
          <template #header>
            <div class="panel-header">
              <span class="card-title">调度器实例列表</span>
              <el-tag size="small" type="info" effect="plain">
                {{ data.scheduler?.instances?.length || 0 }} 条记录
              </el-tag>
            </div>
          </template>
          <el-table v-if="data.scheduler?.instances?.length" :data="data.scheduler.instances" stripe>
            <el-table-column prop="instance_id" label="实例 ID" min-width="180" />
            <el-table-column prop="owner_username" label="所属用户" width="130">
              <template #default="{ row }">{{ row.owner_username || `#${row.owner_id ?? '-'}` }}</template>
            </el-table-column>
            <el-table-column prop="scene_id" label="场景" min-width="170" />
            <el-table-column label="状态" width="110">
              <template #default="{ row }">
                <el-tag size="small" :type="instanceStatusType(row.status)" effect="plain">
                  {{ row.status }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="host_port" label="宿主端口" width="100">
              <template #default="{ row }">{{ row.host_port ?? '-' }}</template>
            </el-table-column>
            <el-table-column label="创建时间" min-width="170">
              <template #default="{ row }">{{ formatTime(row.created_at) }}</template>
            </el-table-column>
            <el-table-column label="过期时间" min-width="170">
              <template #default="{ row }">{{ formatTime(row.expires_at) }}</template>
            </el-table-column>
          </el-table>
          <el-empty v-else description="调度器中暂无实例记录" :image-size="60" />
        </el-card>
      </template>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { Refresh } from '@element-plus/icons-vue'
import { fetchAdminResources } from '../api/admin'

const data = ref(null)
const loading = ref(false)
const error = ref('')
const lastUpdated = ref('')
const autoRefresh = ref(true)
let timer = null

const serviceUp = (item) => item?.status === 'UP'

const quotaPercent = computed(() => {
  const active = Number(data.value?.scheduler?.activeInstances || 0)
  const max = Number(data.value?.scheduler?.maxInstancesTotal || 0)
  if (!max) return 0
  return Math.min(100, Math.round((active / max) * 100))
})

const statusTagType = (status) => {
  if (status === 'running') return 'success'
  if (status === 'starting') return 'warning'
  if (status === 'failed' || status === 'expired') return 'danger'
  return 'info'
}

const instanceStatusType = (status) => statusTagType(status)

const formatTime = (value) => {
  if (!value) return '-'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString('zh-CN', { hour12: false })
}

const load = async () => {
  loading.value = true
  error.value = ''
  try {
    data.value = await fetchAdminResources()
    lastUpdated.value = new Date().toLocaleTimeString('zh-CN', { hour12: false })
  } catch (e) {
    error.value = '请确认 web-backend 与 scheduler-service 正常运行，然后重试。'
  } finally {
    loading.value = false
  }
}

const startTimer = () => {
  stopTimer()
  if (autoRefresh.value) {
    timer = setInterval(load, 10000)
  }
}

const stopTimer = () => {
  if (timer) {
    clearInterval(timer)
    timer = null
  }
}

watch(autoRefresh, () => {
  if (autoRefresh.value) {
    startTimer()
  } else {
    stopTimer()
  }
})

onMounted(() => {
  load()
  startTimer()
})

onUnmounted(stopTimer)
</script>

<style scoped>
.page-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 16px;
}

.page-head h2 {
  margin: 0 0 4px;
  font-size: 20px;
  color: #1f4e79;
}

.page-head p {
  margin: 0;
  font-size: 13px;
  color: #6b7280;
}

.head-actions {
  display: flex;
  align-items: center;
  gap: 12px;
}

.last-updated {
  font-size: 12px;
  color: #9aa3af;
}

.auto-switch {
  --el-switch-on-color: #2e8b8b;
}

.monitor-body {
  min-height: 240px;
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

.stat-hint {
  font-size: 12px;
  color: #9aa3af;
}

.panel-card {
  border-radius: 10px;
  margin-bottom: 16px;
}

.panel-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.card-title {
  font-weight: 600;
  color: #2b2f36;
}

.mini-stat {
  text-align: center;
  padding: 12px 8px;
  border-radius: 8px;
  background: #f5f8fb;
  margin-bottom: 12px;
}

.mini-value {
  font-size: 22px;
  font-weight: 600;
  color: #1f4e79;
}

.mini-label {
  margin-top: 4px;
  font-size: 12px;
  color: #6b7280;
}

.quota-bar {
  margin-top: 6px;
  font-size: 12px;
  color: #6b7280;
}

.quota-bar .el-progress {
  margin-top: 8px;
}

.status-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 4px;
}

.usage-cell {
  display: flex;
  align-items: center;
  gap: 10px;
}

.usage-cell .el-progress {
  flex: 1;
  min-width: 70px;
}

.usage-cell span {
  width: 46px;
  text-align: right;
  font-size: 12px;
  color: #6b7280;
}
</style>