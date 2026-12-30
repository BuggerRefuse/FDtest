<template>
  <div class="scenarios">
    <div class="page-head">
      <div>
        <h2>场景大厅</h2>
        <p>共 {{ scenarios.length }} 个漏洞场景，已通关 {{ progress?.solvedCount ?? 0 }} 个</p>
      </div>
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
    </div>

    <el-alert
      v-if="!loading && !scenarios.length"
      title="还没有可展示的漏洞场景"
      description="请确认 challenges 目录下存在符合规范的 meta.json 文件。"
      type="info"
      :closable="false"
      show-icon
    />

    <el-row :gutter="16">
      <el-col v-for="scene in scenarios" :key="scene.id" :xs="24" :sm="12" :lg="8">
        <el-card shadow="never" class="scene-card">
          <div class="scene-top">
            <div>
              <div class="scene-name">{{ scene.name }}</div>
              <div class="scene-id">{{ scene.id }}</div>
            </div>
            <el-tag v-if="scene.solved" type="success" effect="dark">已通关</el-tag>
            <el-tag v-else-if="!scene.ready" type="info" effect="plain">待接入</el-tag>
            <el-tag v-else type="primary" effect="plain">可启动</el-tag>
          </div>

          <div class="tag-row">
            <el-tag size="small" effect="plain">{{ scene.category }}</el-tag>
            <el-tag size="small" effect="plain">{{ scene.owasp }}</el-tag>
            <el-tag size="small" :type="difficultyType(scene.difficulty)" effect="plain">
              {{ difficultyText(scene.difficulty) }}
            </el-tag>
          </div>

          <div class="scene-meta">
            <span>{{ scene.techStack?.language }} / {{ scene.techStack?.framework }}</span>
            <span>端口 {{ scene.appPort }}</span>
            <span>内存 {{ scene.memoryLimit }}</span>
          </div>
          <p class="scene-hint">{{ scene.hint }}</p>

          <div class="scene-actions">
            <el-button type="primary" @click="openDetail(scene)">查看详情</el-button>
            <el-button @click="openDetail(scene)">开始挑战</el-button>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <el-dialog v-model="dialogVisible" :title="current?.name || '场景详情'" width="680px">
      <template v-if="current">
        <el-alert
          v-if="!current.ready"
          title="漏洞内容尚未接入"
          description="该场景已有元数据，但还缺少 docker-compose.yml / Dockerfile，补齐后即可启动。"
          type="warning"
          :closable="false"
          show-icon
          class="dialog-alert"
        />

        <el-descriptions :column="2" border>
          <el-descriptions-item label="场景 ID">{{ current.id }}</el-descriptions-item>
          <el-descriptions-item label="分类">{{ current.category }}</el-descriptions-item>
          <el-descriptions-item label="OWASP">{{ current.owasp }}</el-descriptions-item>
          <el-descriptions-item label="难度">{{ difficultyText(current.difficulty) }}</el-descriptions-item>
          <el-descriptions-item label="技术栈">
            {{ current.techStack?.language }} / {{ current.techStack?.framework }} / {{ current.techStack?.server }}
          </el-descriptions-item>
          <el-descriptions-item label="资源">
            {{ current.appPort }} 端口 / {{ current.memoryLimit }}
          </el-descriptions-item>
          <el-descriptions-item label="超时时间">{{ current.timeoutMinutes }} 分钟</el-descriptions-item>
          <el-descriptions-item label="校验路径">{{ current.verifyPath }}</el-descriptions-item>
        </el-descriptions>

        <div class="hint-box">
          <span class="hint-label">提示：</span>{{ current.hint }}
        </div>

        <el-divider content-position="left">实例</el-divider>
        <div v-if="currentInstances.length">
          <div v-for="inst in currentInstances" :key="inst.instanceId" class="instance-row">
            <div>
              <div class="instance-id">{{ inst.instanceId }}</div>
              <div class="instance-sub">状态：{{ inst.status }} · 创建时间：{{ formatTime(inst.createdAt) }}</div>
            </div>
            <div class="instance-actions">
              <el-button size="small" type="success" :disabled="inst.status !== 'running'" @click="enterInstance(inst)">
                进入靶场
              </el-button>
              <el-button size="small" @click="refreshInstances">刷新</el-button>
              <el-button size="small" type="danger" plain @click="release(inst)">释放</el-button>
            </div>
          </div>
        </div>
        <el-empty v-else description="当前没有运行中的实例" :image-size="60" />

        <div class="start-row">
          <el-button
            type="primary"
            :icon="VideoPlay"
            :loading="launching"
            :disabled="!current.ready"
            @click="launch(current)"
          >
            申请启动实例
          </el-button>
          <span class="start-tip">启动后可获取专属访问入口，实例空闲超时会自动回收。</span>
        </div>

        <el-divider content-position="left">提交 Flag</el-divider>
        <div v-if="currentInstances.length" class="flag-row">
          <el-input v-model="flag" placeholder="输入获取到的 flag" clearable @keyup.enter="submit" />
          <el-button type="primary" :loading="submitting" @click="submit">提交</el-button>
        </div>
        <el-alert
          v-else
          title="请先启动一个实例，再提交 Flag"
          type="info"
          :closable="false"
          show-icon
        />
        <el-alert
          v-if="submitResult !== null"
          :title="submitResult ? '通关成功，记录已保存' : 'Flag 不正确，请继续尝试'"
          :type="submitResult ? 'success' : 'error'"
          :closable="false"
          show-icon
          class="submit-result"
        />
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh, VideoPlay } from '@element-plus/icons-vue'
import {
  fetchScenarios,
  fetchProgress,
  fetchInstances,
  launchScenario,
  releaseInstance,
  prepareInstanceAccess,
  submitFlag,
  recordPageView
} from '../api/scenarios'

const scenarios = ref([])
const progress = ref(null)
const instances = ref([])
const loading = ref(false)
const dialogVisible = ref(false)
const current = ref(null)
const launching = ref(false)
const submitting = ref(false)
const flag = ref('')
const submitResult = ref(null)

const currentInstances = computed(() => {
  if (!current.value) return []
  return instances.value.filter((item) => item.sceneId === current.value.id)
})

const difficultyText = (value) => ({ easy: '简单', medium: '中等', hard: '困难' }[value] || value)
const difficultyType = (value) => ({ easy: 'success', medium: 'warning', hard: 'danger' }[value] || 'info')
const formatTime = (value) => (value ? String(value).replace('T', ' ').slice(0, 19) : '-')

const load = async () => {
  loading.value = true
  try {
    const [sceneList, progressData, instanceList] = await Promise.all([
      fetchScenarios(),
      fetchProgress().catch(() => null),
      fetchInstances({ silent: true }).catch(() => [])
    ])
    scenarios.value = sceneList
    progress.value = progressData
    instances.value = instanceList
    if (hasPendingInstance()) startPolling()
  } catch (e) {
    scenarios.value = []
  } finally {
    loading.value = false
  }
}

const loadInstances = async () => {
  try {
    instances.value = await fetchInstances()
  } catch (e) {
    instances.value = []
  }
}

const refreshInstances = async () => {
  await loadInstances()
}

const POLL_INTERVAL_MS = 2000
const POLL_MAX_ATTEMPTS = 90
const pollTimer = ref(null)

const hasPendingInstance = () => instances.value.some((item) => item.status === 'starting')

const stopPolling = () => {
  if (pollTimer.value) {
    clearInterval(pollTimer.value)
    pollTimer.value = null
  }
}

// scheduler starts docker compose asynchronously: status goes starting -> running/failed
const startPolling = () => {
  if (pollTimer.value) return
  let attempts = 0
  pollTimer.value = setInterval(async () => {
    attempts += 1
    await loadInstances()
    const failed = instances.value.find((item) => item.status === 'failed')
    if (failed) {
      ElMessage.error(`实例 ${failed.instanceId} 启动失败，请查看调度服务日志`)
      stopPolling()
      return
    }
    if (!hasPendingInstance() || attempts >= POLL_MAX_ATTEMPTS) {
      stopPolling()
    }
  }, POLL_INTERVAL_MS)
}

const openDetail = (scene) => {
  beginSceneVisit(scene)
  current.value = scene
  flag.value = ''
  submitResult.value = null
  dialogVisible.value = true
}

// 页面访问与停留埋点：打开场景详情时计时，关闭弹窗/切出标签页/离开页面时上报
let trackedSceneId = null
let trackedPath = ''
let visitStartedAt = 0
let accumulatedMs = 0

const pauseSceneVisit = () => {
  if (visitStartedAt) {
    accumulatedMs += Date.now() - visitStartedAt
    visitStartedAt = 0
  }
}

const resumeSceneVisit = () => {
  if (trackedSceneId && !visitStartedAt) {
    visitStartedAt = Date.now()
  }
}

const flushSceneVisit = () => {
  if (!trackedSceneId) return
  const elapsed = accumulatedMs + (visitStartedAt ? Date.now() - visitStartedAt : 0)
  const dwellSeconds = Math.max(0, Math.round(elapsed / 1000))
  recordPageView({
    sceneId: trackedSceneId,
    dwellSeconds,
    path: trackedPath || window.location.pathname
  })
  trackedSceneId = null
  trackedPath = ''
  visitStartedAt = 0
  accumulatedMs = 0
}

const beginSceneVisit = (scene) => {
  flushSceneVisit()
  trackedSceneId = scene?.id || null
  trackedPath = `${window.location.pathname}${window.location.search}`
  visitStartedAt = Date.now()
  accumulatedMs = 0
}

const handleVisibilityChange = () => {
  if (document.hidden) {
    pauseSceneVisit()
  } else {
    resumeSceneVisit()
  }
}

const handlePageHide = () => {
  pauseSceneVisit()
  flushSceneVisit()
}

watch(dialogVisible, (visible) => {
  if (!visible) flushSceneVisit()
})

const launch = async (scene) => {
  launching.value = true
  try {
    const instance = await launchScenario(scene.id)
    ElMessage.success('实例已启动，正在等待服务就绪')
    instances.value = [instance, ...instances.value.filter((item) => item.instanceId !== instance.instanceId)]
    if (instance.status !== 'running') startPolling()
  } catch (e) {
    // error already shown by interceptor
  } finally {
    launching.value = false
  }
}

const enterInstance = async (instance) => {
  try {
    const data = await prepareInstanceAccess(instance.instanceId)
    window.open(data.accessUrl, '_blank', 'noopener')
  } catch (e) {
    // error already shown by interceptor
  }
}

const release = async (instance) => {
  try {
    await ElMessageBox.confirm('确定释放这个实例吗？释放后需要重新申请。', '释放实例', {
      confirmButtonText: '释放',
      cancelButtonText: '取消',
      type: 'warning'
    })
  } catch (e) {
    return
  }
  try {
    await releaseInstance(instance.instanceId)
    ElMessage.success('实例已释放')
    instances.value = instances.value.filter((item) => item.instanceId !== instance.instanceId)
    if (!hasPendingInstance()) stopPolling()
    await loadInstances()
  } catch (e) {
    // error already shown by interceptor
  }
}

const submit = async () => {
  if (!flag.value.trim()) {
    ElMessage.warning('请输入 flag')
    return
  }
  const instance = currentInstances.value.find((item) => item.status === 'running')
  if (!instance) {
    ElMessage.warning('请先启动一个运行中的实例')
    return
  }
  submitting.value = true
  submitResult.value = null
  try {
    const result = await submitFlag(current.value.id, {
      instanceId: instance.instanceId,
      flag: flag.value.trim()
    })
    submitResult.value = result.passed
    if (result.passed) {
      ElMessage.success('通关成功')
      await load()
      current.value = scenarios.value.find((item) => item.id === current.value.id) || current.value
    }
  } catch (e) {
    // error already shown by interceptor
  } finally {
    submitting.value = false
  }
}

onMounted(() => {
  load()
  document.addEventListener('visibilitychange', handleVisibilityChange)
  window.addEventListener('pagehide', handlePageHide)
})
onUnmounted(() => {
  document.removeEventListener('visibilitychange', handleVisibilityChange)
  window.removeEventListener('pagehide', handlePageHide)
  flushSceneVisit()
  stopPolling()
})
</script>

<style scoped>
.page-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 20px;
}

.page-head h2 {
  margin: 0 0 6px;
  font-size: 22px;
  color: #1f4e79;
}

.page-head p {
  margin: 0;
  color: #6b7280;
  font-size: 14px;
}

.scene-card {
  border-radius: 10px;
  margin-bottom: 16px;
  min-height: 260px;
}

.scene-top {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}

.scene-name {
  font-size: 16px;
  font-weight: 600;
  color: #2b2f36;
  margin-bottom: 4px;
}

.scene-id {
  font-size: 12px;
  color: #9aa3af;
}

.tag-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 12px;
}

.scene-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  color: #6b7280;
  font-size: 12px;
  margin-bottom: 10px;
}

.scene-hint {
  min-height: 40px;
  color: #4b5563;
  font-size: 13px;
  line-height: 1.6;
  margin: 0 0 14px;
}

.scene-actions {
  display: flex;
  gap: 8px;
}

.dialog-alert {
  margin-bottom: 16px;
}

.hint-box {
  margin-top: 16px;
  padding: 12px 14px;
  background: #f4f8fb;
  border-radius: 8px;
  color: #4b5563;
  font-size: 13px;
  line-height: 1.6;
}

.hint-label {
  font-weight: 600;
  color: #1f4e79;
}

.instance-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  padding: 10px 12px;
  border: 1px solid #e6eaf0;
  border-radius: 8px;
  margin-bottom: 8px;
}

.instance-id {
  font-size: 13px;
  font-weight: 600;
  color: #2b2f36;
  word-break: break-all;
}

.instance-sub {
  font-size: 12px;
  color: #6b7280;
  margin-top: 4px;
}

.instance-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  justify-content: flex-end;
}

.start-row {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 12px;
}

.start-tip {
  font-size: 12px;
  color: #9aa3af;
}

.flag-row {
  display: flex;
  gap: 10px;
}

.submit-result {
  margin-top: 12px;
}
</style>