<template>
  <div class="report-page">
    <div class="page-head">
      <div>
        <h2>学习画像报告</h2>
        <p>根据你的做题记录、尝试日志和提示使用情况生成的个性化报告</p>
      </div>
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新报告</el-button>
    </div>

    <el-alert
      v-if="error"
      type="warning"
      :closable="false"
      show-icon
      title="暂时无法获取画像报告"
      :description="error"
    />

    <div v-loading="loading" class="report-body">
      <template v-if="report">
        <el-card shadow="never" class="summary-card">
          <div class="summary-top">
            <div>
              <div class="summary-label">学习总结</div>
              <p class="summary-text">{{ report.summary || '暂无总结' }}</p>
            </div>
            <div class="summary-meta">
              <span>用户 ID：{{ report.userId }}</span>
              <span>生成时间：{{ formatTime(report.generatedAt) }}</span>
            </div>
          </div>

          <el-row v-if="report.progress" :gutter="12" class="progress-row">
            <el-col :xs="8" :sm="8">
              <div class="mini-stat">
                <div class="mini-value">{{ report.progress.solved ?? '-' }}</div>
                <div class="mini-label">已解决场景</div>
              </div>
            </el-col>
            <el-col :xs="8" :sm="8">
              <div class="mini-stat">
                <div class="mini-value">{{ report.progress.attempts ?? '-' }}</div>
                <div class="mini-label">总尝试次数</div>
              </div>
            </el-col>
            <el-col :xs="8" :sm="8">
              <div class="mini-stat">
                <div class="mini-value">{{ report.progress.hintCount ?? '-' }}</div>
                <div class="mini-label">提示使用次数</div>
              </div>
            </el-col>
          </el-row>
        </el-card>

        <el-row :gutter="16">
          <el-col :xs="24" :lg="12">
            <el-card shadow="never" class="detail-card">
              <template #header><span class="card-title">优势</span></template>
              <ul v-if="report.strengths?.length" class="bullet-list good">
                <li v-for="(item, index) in report.strengths" :key="index">{{ formatItem(item) }}</li>
              </ul>
              <el-empty v-else description="暂无优势分析" :image-size="56" />
            </el-card>
          </el-col>
          <el-col :xs="24" :lg="12">
            <el-card shadow="never" class="detail-card">
              <template #header><span class="card-title">待提升</span></template>
              <ul v-if="report.weaknesses?.length" class="bullet-list warn">
                <li v-for="(item, index) in report.weaknesses" :key="index">{{ formatItem(item) }}</li>
              </ul>
              <el-empty v-else description="暂无薄弱项分析" :image-size="56" />
            </el-card>
          </el-col>
        </el-row>

        <el-row :gutter="16">
          <el-col :xs="24" :lg="8">
            <el-card shadow="never" class="detail-card">
              <template #header><span class="card-title">时间投入分析</span></template>
              <div class="text-block">{{ formatItem(report.timeAnalysis) || '暂无数据' }}</div>
            </el-card>
          </el-col>
          <el-col :xs="24" :lg="8">
            <el-card shadow="never" class="detail-card">
              <template #header><span class="card-title">提示依赖分析</span></template>
              <div class="text-block">{{ formatItem(report.hintAnalysis) || '暂无数据' }}</div>
            </el-card>
          </el-col>
          <el-col :xs="24" :lg="8">
            <el-card shadow="never" class="detail-card">
              <template #header><span class="card-title">学习建议</span></template>
              <ul v-if="report.suggestions?.length" class="bullet-list">
                <li v-for="(item, index) in report.suggestions" :key="index">{{ formatItem(item) }}</li>
              </ul>
              <el-empty v-else description="暂无建议" :image-size="56" />
            </el-card>
          </el-col>
        </el-row>

        <el-card v-if="report.markdown" shadow="never" class="detail-card">
          <template #header><span class="card-title">完整报告</span></template>
          <pre class="markdown-text">{{ report.markdown }}</pre>
        </el-card>
      </template>

      <el-empty
        v-else-if="!loading && !error"
        description="暂无画像报告，完成一次挑战或使用助手后再来查看"
      />
    </div>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { Refresh } from '@element-plus/icons-vue'
import { fetchLearningReport } from '../api/algo'
import { useUserStore } from '../store/user'

const userStore = useUserStore()
const report = ref(null)
const loading = ref(false)
const error = ref('')

const formatItem = (item) => {
  if (item === null || item === undefined || item === '') return ''
  if (typeof item === 'object') {
    return item.description || item.text || item.name || JSON.stringify(item)
  }
  return String(item)
}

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
    report.value = await fetchLearningReport(userId)
  } catch (e) {
    report.value = null
    error.value = '请确认 algo-service 已启动，或稍后重试。'
  } finally {
    loading.value = false
  }
}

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

.report-body {
  min-height: 200px;
}

.summary-card,
.detail-card {
  border-radius: 10px;
  margin-bottom: 16px;
}

.summary-top {
  display: flex;
  justify-content: space-between;
  gap: 20px;
}

.summary-label {
  font-size: 13px;
  color: #6b7280;
  margin-bottom: 6px;
}

.summary-text {
  margin: 0;
  font-size: 15px;
  line-height: 1.8;
  color: #2b2f36;
}

.summary-meta {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 180px;
  text-align: right;
  font-size: 12px;
  color: #9aa3af;
}

.progress-row {
  margin-top: 18px;
}

.mini-stat {
  text-align: center;
  padding: 12px 8px;
  border-radius: 8px;
  background: #f5f8fb;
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

.card-title {
  font-weight: 600;
  color: #2b2f36;
}

.bullet-list {
  margin: 0;
  padding-left: 20px;
  font-size: 14px;
  line-height: 1.8;
  color: #374151;
}

.bullet-list.good li::marker {
  color: #2e8b8b;
}

.bullet-list.warn li::marker {
  color: #d97706;
}

.text-block {
  font-size: 14px;
  line-height: 1.8;
  color: #374151;
  white-space: pre-wrap;
}

.markdown-text {
  margin: 0;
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

@media (max-width: 700px) {
  .summary-top {
    flex-direction: column;
  }

  .summary-meta {
    text-align: left;
  }
}
</style>