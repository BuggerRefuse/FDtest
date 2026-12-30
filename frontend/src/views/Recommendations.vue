<template>
  <div class="recommend-page">
    <div class="page-head">
      <div>
        <h2>推荐列表</h2>
        <p>根据你的学习画像与历史日志，推荐接下来最适合练习的漏洞场景</p>
      </div>
      <div class="head-actions">
        <el-select v-model="topK" size="default" class="topk-select" @change="load">
          <el-option :value="3" label="推荐 3 个" />
          <el-option :value="5" label="推荐 5 个" />
        </el-select>
        <el-button :icon="Refresh" :loading="loading" @click="load">刷新推荐</el-button>
      </div>
    </div>

    <el-alert
      v-if="error"
      type="warning"
      :closable="false"
      show-icon
      title="暂时无法获取推荐结果"
      :description="error"
    />

    <div v-loading="loading" class="recommend-body">
      <div v-if="meta.model || meta.generatedAt" class="meta-line">
        <span v-if="meta.model">推荐模型：{{ meta.model }}</span>
        <span v-if="meta.generatedAt">生成时间：{{ formatTime(meta.generatedAt) }}</span>
      </div>

      <el-row v-if="items.length" :gutter="16">
        <el-col v-for="(item, index) in items" :key="item.sceneId || index" :xs="24" :md="12" :xl="8">
          <el-card shadow="never" class="recommend-card">
            <div class="card-top">
              <div class="rank-badge">{{ item.rank ?? index + 1 }}</div>
              <div class="card-title">
                <div class="scene-name">{{ item.sceneName || item.sceneId }}</div>
                <div class="scene-id">{{ item.sceneId }}</div>
              </div>
              <el-tag v-if="item.score !== undefined && item.score !== null" type="primary" effect="plain">
                {{ Number(item.score).toFixed(2) }}
              </el-tag>
            </div>

            <div v-if="item.difficulty" class="difficulty-row">
              <el-tag size="small" :type="difficultyType(item.difficulty)" effect="plain">
                {{ difficultyText(item.difficulty) }}
              </el-tag>
            </div>

            <p class="reason">{{ item.reason || '结合当前学习进度推荐' }}</p>

            <div class="card-actions">
              <el-button type="primary" @click="goScenarios">去场景大厅</el-button>
            </div>
          </el-card>
        </el-col>
      </el-row>

      <el-empty
        v-else-if="!loading && !error"
        description="暂无推荐结果，完成更多挑战后再来看看"
      />
    </div>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Refresh } from '@element-plus/icons-vue'
import { fetchRecommendations } from '../api/algo'
import { useUserStore } from '../store/user'

const router = useRouter()
const userStore = useUserStore()
const topK = ref(3)
const items = ref([])
const loading = ref(false)
const error = ref('')
const meta = reactive({ model: '', generatedAt: '' })

const difficultyText = (value) => ({ easy: '简单', medium: '中等', hard: '困难' }[value] || value)
const difficultyType = (value) => ({ easy: 'success', medium: 'warning', hard: 'danger' }[value] || 'info')
const formatTime = (value) => {
  if (!value) return '-'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString('zh-CN', { hour12: false })
}

const load = async () => {
  loading.value = true
  error.value = ''
  try {
    if (!userStore.user?.id) {
      await userStore.loadMe()
    }
    const userId = userStore.user?.id
    if (!userId) {
      throw new Error('无法获取当前用户 ID')
    }
    const data = await fetchRecommendations(userId, topK.value)
    if (Array.isArray(data)) {
      items.value = data
      meta.model = ''
      meta.generatedAt = ''
    } else {
      items.value = data?.items || data?.recommendations || []
      meta.model = data?.model || ''
      meta.generatedAt = data?.generatedAt || ''
    }
  } catch (e) {
    items.value = []
    error.value = '请确认 algo-service 已启动，或稍后重试。'
  } finally {
    loading.value = false
  }
}

const goScenarios = () => router.push('/scenarios')

onMounted(load)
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
  gap: 10px;
}

.topk-select {
  width: 130px;
}

.recommend-body {
  min-height: 200px;
}

.meta-line {
  display: flex;
  gap: 18px;
  margin-bottom: 12px;
  font-size: 12px;
  color: #9aa3af;
}

.recommend-card {
  border-radius: 10px;
  margin-bottom: 16px;
}

.card-top {
  display: flex;
  align-items: center;
  gap: 12px;
}

.rank-badge {
  width: 32px;
  height: 32px;
  border-radius: 8px;
  background: #1f4e79;
  color: #fff;
  font-weight: 600;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.card-title {
  flex: 1;
  min-width: 0;
}

.scene-name {
  font-size: 15px;
  font-weight: 600;
  color: #2b2f36;
}

.scene-id {
  margin-top: 2px;
  font-size: 12px;
  color: #9aa3af;
  word-break: break-all;
}

.difficulty-row {
  margin-top: 12px;
}

.reason {
  margin: 10px 0 16px;
  min-height: 44px;
  font-size: 13px;
  line-height: 1.7;
  color: #4b5563;
}

.card-actions {
  display: flex;
  justify-content: flex-end;
}
</style>