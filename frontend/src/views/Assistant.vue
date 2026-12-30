<template>
  <div class="assistant-page">
    <div class="page-head">
      <div>
        <h2>AI 助手</h2>
        <p>结合你的场景进度与提交日志，分级提示、定位 payload 问题并生成讲解报告</p>
      </div>
      <el-button :icon="Refresh" :loading="scenarioLoading" @click="loadScenarios">刷新场景</el-button>
    </div>

    <el-empty v-if="!scenarioLoading && !scenarios.length" description="暂无可用的漏洞场景" />

    <div v-else class="assistant-grid">
      <el-card shadow="never" class="side-card">
        <template #header>
          <span class="card-title">当前场景</span>
        </template>

        <el-select
          v-model="sceneId"
          placeholder="请选择场景"
          filterable
          class="scene-select"
          @change="onSceneChange"
        >
          <el-option
            v-for="scene in scenarios"
            :key="scene.id"
            :label="scene.name"
            :value="scene.id"
          />
        </el-select>

        <template v-if="currentScene">
          <div class="scene-tags">
            <el-tag size="small" effect="plain">{{ currentScene.category }}</el-tag>
            <el-tag size="small" effect="plain">{{ difficultyText(currentScene.difficulty) }}</el-tag>
            <el-tag v-if="currentScene.solved" size="small" type="success" effect="plain">已通关</el-tag>
          </div>
          <p class="scene-hint">{{ currentScene.hint }}</p>
          <div class="scene-meta">
            <span>场景 ID：{{ currentScene.id }}</span>
            <span>技术栈：{{ currentScene.techStack?.language }} / {{ currentScene.techStack?.framework }}</span>
          </div>
        </template>

        <el-divider content-position="left">分级提示</el-divider>
        <div class="hint-status">
          <span>已使用提示</span>
          <el-tag :type="hintCount >= 3 ? 'warning' : 'info'" effect="plain">
            {{ hintCount }} 次
          </el-tag>
        </div>
        <el-button
          type="warning"
          plain
          :icon="Opportunity"
          :loading="hintLoading"
          :disabled="!sceneId"
          class="side-action"
          @click="requestHint"
        >
          获取下一级提示
        </el-button>
        <el-button
          type="danger"
          :icon="Finished"
          :loading="completeLoading"
          :disabled="!sceneId || hintCount < 3"
          class="side-action"
          @click="completeScene"
        >
          查看代完成讲解
        </el-button>
        <p class="side-tip">提示累计 3 次后可查看完整利用步骤与 payload 分析。</p>
      </el-card>

      <el-card shadow="never" class="chat-card">
        <template #header>
          <div class="chat-header">
            <span class="card-title">对话与提示</span>
            <el-tag v-if="sessionId" size="small" type="info" effect="plain">会话 {{ sessionId.slice(0, 8) }}</el-tag>
          </div>
        </template>

        <div ref="messageBox" class="message-list">
          <div v-if="!messages.length" class="message-empty">
            <el-icon :size="30"><ChatDotRound /></el-icon>
            <p>选择场景后输入你的问题，例如：为什么 UNION SELECT 一直报错？</p>
          </div>
          <div
            v-for="(msg, index) in messages"
            :key="index"
            class="message-item"
            :class="msg.role"
          >
            <div class="message-role">{{ roleLabel(msg.role) }}</div>
            <div class="message-bubble">
              <div class="message-text">{{ msg.content }}</div>
              <div v-if="msg.meta" class="message-meta">{{ msg.meta }}</div>
            </div>
          </div>
        </div>

        <div class="composer">
          <el-input
            v-model="input"
            type="textarea"
            :rows="3"
            resize="none"
            maxlength="2000"
            show-word-limit
            placeholder="描述你遇到的问题，Shift + Enter 换行，Enter 发送"
            @keydown.enter.exact.prevent="sendMessage"
          />
          <div class="composer-actions">
            <el-button :icon="Delete" @click="clearMessages">清空对话</el-button>
            <el-button
              type="primary"
              :icon="Promotion"
              :loading="sending"
              :disabled="!sceneId || !input.trim()"
              @click="sendMessage"
            >
              发送
            </el-button>
          </div>
        </div>
      </el-card>
    </div>

    <el-dialog v-model="reportVisible" title="代完成讲解报告" width="760px">
      <div v-if="report">
        <el-alert
          type="warning"
          :closable="false"
          show-icon
          title="已使用代完成功能，本次场景成绩会按规则扣分"
          class="report-alert"
        />
        <pre class="report-text">{{ report }}</pre>
      </div>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, nextTick, onMounted, ref } from 'vue'
import { Refresh, Opportunity, Finished, Delete, Promotion } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { fetchScenarios } from '../api/scenarios'
import { chatAssistant, getAssistantHint, getAssistantHintState, completeAssistant } from '../api/assistant'

const scenarios = ref([])
const sceneId = ref('')
const scenarioLoading = ref(false)
const sending = ref(false)
const hintLoading = ref(false)
const completeLoading = ref(false)
const input = ref('')
const sessionId = ref('')
const messages = ref([])
const hintCount = ref(0)
const report = ref('')
const reportVisible = ref(false)
const messageBox = ref(null)

const currentScene = computed(() => scenarios.value.find((item) => item.id === sceneId.value) || null)

const difficultyText = (value) => ({ easy: '简单', medium: '中等', hard: '困难' }[value] || value || '-')
const roleLabel = (role) => ({ user: '我', assistant: '助手', system: '系统' }[role] || role)
const timeNow = () => new Date().toLocaleTimeString('zh-CN', { hour12: false })

const scrollToBottom = async () => {
  await nextTick()
  if (messageBox.value) {
    messageBox.value.scrollTop = messageBox.value.scrollHeight
  }
}

const pushMessage = (role, content, meta = '') => {
  messages.value.push({ role, content, meta })
  scrollToBottom()
}

const loadScenarios = async () => {
  scenarioLoading.value = true
  try {
    scenarios.value = (await fetchScenarios()) || []
    if (scenarios.value.length && !scenarios.value.some((item) => item.id === sceneId.value)) {
      sceneId.value = scenarios.value[0].id
      resetConversation()
    }
    if (sceneId.value) {
      await syncHintState()
    }
  } catch (e) {
    scenarios.value = []
  } finally {
    scenarioLoading.value = false
  }
}

const resetConversation = () => {
  messages.value = []
  sessionId.value = ''
  hintCount.value = 0
  input.value = ''
}

const syncHintState = async () => {
  const targetSceneId = sceneId.value
  if (!targetSceneId) {
    hintCount.value = 0
    return
  }
  try {
    const data = await getAssistantHintState(targetSceneId)
    if (sceneId.value === targetSceneId) {
      hintCount.value = Number(data?.hintCount || 0)
    }
  } catch (e) {
    if (sceneId.value === targetSceneId) {
      hintCount.value = 0
    }
  }
}

const onSceneChange = async () => {
  resetConversation()
  await syncHintState()
}

const clearMessages = () => {
  messages.value = []
  sessionId.value = ''
  input.value = ''
}

const sendMessage = async () => {
  const text = input.value.trim()
  if (!text || !sceneId.value || sending.value) {
    return
  }
  pushMessage('user', text)
  input.value = ''
  sending.value = true
  try {
    const data = await chatAssistant({
      sceneId: sceneId.value,
      message: text,
      sessionId: sessionId.value || null
    })
    if (data?.sessionId) {
      sessionId.value = data.sessionId
    }
    const meta = data?.toolCalls?.length ? `调用工具 ${data.toolCalls.length} 次` : ''
    pushMessage('assistant', data?.answer || '（助手没有返回内容）', meta)
  } catch (e) {
    pushMessage('system', '发送失败，请确认 agent-service 已启动后重试。')
  } finally {
    sending.value = false
  }
}

const requestHint = async () => {
  if (!sceneId.value || hintLoading.value) {
    return
  }
  hintLoading.value = true
  try {
    const lastUser = [...messages.value].reverse().find((item) => item.role === 'user')
    const data = await getAssistantHint({
      sceneId: sceneId.value,
      message: lastUser?.content || ''
    })
    hintCount.value = Number(data?.hintCount || hintCount.value + 1)
    pushMessage('assistant', data?.hint || '（暂无提示）', `第 ${data?.level ?? hintCount.value} 级提示 · 已用 ${hintCount.value} 次`)
    if (data?.shouldComplete) {
      ElMessage.info('已开启代完成讲解，可点击左侧按钮查看完整报告')
    }
  } catch (e) {
    // http interceptor already shows the error message
  } finally {
    hintLoading.value = false
  }
}

const completeScene = async () => {
  if (!sceneId.value || completeLoading.value) {
    return
  }
  completeLoading.value = true
  try {
    const data = await completeAssistant({
      sceneId: sceneId.value
    })
    report.value = data?.report || ''
    reportVisible.value = true
    pushMessage('system', '已生成本场景代完成讲解报告，可在弹窗中查看完整步骤。', `评分影响：${data?.scorePenalty ? '扣分' : '无'}`)
  } catch (e) {
    // http interceptor already shows the error message
  } finally {
    completeLoading.value = false
  }
}

onMounted(loadScenarios)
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

.assistant-grid {
  display: grid;
  grid-template-columns: 320px minmax(0, 1fr);
  gap: 16px;
}

.side-card,
.chat-card {
  border-radius: 10px;
}

.card-title {
  font-weight: 600;
  color: #2b2f36;
}

.scene-select {
  width: 100%;
}

.scene-tags {
  margin: 12px 0 8px;
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.scene-hint {
  margin: 0 0 10px;
  font-size: 13px;
  line-height: 1.6;
  color: #4b5563;
}

.scene-meta {
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: 12px;
  color: #8993a4;
  word-break: break-all;
}

.hint-status {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 10px;
  font-size: 13px;
  color: #4b5563;
}

.side-action {
  width: 100%;
  margin: 0 0 10px;
}

.side-tip {
  margin: 4px 0 0;
  font-size: 12px;
  line-height: 1.5;
  color: #9aa3af;
}

.chat-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.chat-card :deep(.el-card__body) {
  display: flex;
  flex-direction: column;
  height: calc(100vh - 220px);
  min-height: 480px;
}

.message-list {
  flex: 1;
  overflow-y: auto;
  padding: 4px 6px 12px;
}

.message-empty {
  height: 100%;
  min-height: 260px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  color: #9aa3af;
  font-size: 13px;
  text-align: center;
}

.message-item {
  display: flex;
  flex-direction: column;
  margin-bottom: 14px;
}

.message-item.user {
  align-items: flex-end;
}

.message-role {
  font-size: 12px;
  color: #9aa3af;
  margin-bottom: 4px;
}

.message-bubble {
  max-width: 82%;
  padding: 10px 12px;
  border-radius: 10px;
  background: #f3f6fa;
  border: 1px solid #e6eaf0;
}

.message-item.user .message-bubble {
  background: #1f4e79;
  border-color: #1f4e79;
  color: #fff;
}

.message-item.system .message-bubble {
  background: #fff7e8;
  border-color: #f4d8a8;
}

.message-text {
  font-size: 14px;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
}

.message-meta {
  margin-top: 6px;
  font-size: 11px;
  color: #9aa3af;
}

.message-item.user .message-meta {
  color: rgba(255, 255, 255, 0.75);
}

.composer {
  border-top: 1px solid #eef1f5;
  padding-top: 12px;
}

.composer-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  margin-top: 10px;
}

.report-alert {
  margin-bottom: 12px;
}

.report-text {
  margin: 0;
  max-height: 460px;
  overflow-y: auto;
  padding: 14px;
  border-radius: 8px;
  background: #f7f9fc;
  border: 1px solid #e6eaf0;
  font-family: inherit;
  font-size: 13px;
  line-height: 1.8;
  white-space: pre-wrap;
  word-break: break-word;
}

@media (max-width: 900px) {
  .assistant-grid {
    grid-template-columns: 1fr;
  }

  .chat-card :deep(.el-card__body) {
    height: 560px;
  }
}
</style>
