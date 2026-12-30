<template>
  <div class="report-page">
    <div class="page-head">
      <div>
        <h2>学习画像报告</h2>
        <p>根据你的做题记录、尝试日志和提示使用情况生成的个性化报告</p>
      </div>
      <div class="head-actions">
        <el-button :disabled="!report?.markdown" @click="exportReport">导出报告</el-button>
        <el-button :icon="Refresh" :loading="loading" @click="load">刷新报告</el-button>
      </div>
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
              <template #header><span class="card-title">能力雷达</span></template>
              <div v-if="radarView" class="radar-wrap">
                <svg class="radar-svg" viewBox="0 0 420 320" role="img" aria-label="六维能力雷达图">
                  <polygon
                    v-for="(ring, ringIndex) in radarView.rings"
                    :key="`ring-${ringIndex}`"
                    :points="ring"
                    class="radar-grid"
                  />
                  <line
                    v-for="(axis, axisIndex) in radarView.axes"
                    :key="`axis-${axisIndex}`"
                    :x1="radarView.cx"
                    :y1="radarView.cy"
                    :x2="axis.x"
                    :y2="axis.y"
                    class="radar-axis"
                  />
                  <polygon :points="radarView.polygon" class="radar-area" />
                  <circle
                    v-for="(dot, dotIndex) in radarView.dots"
                    :key="`dot-${dotIndex}`"
                    :cx="dot.x"
                    :cy="dot.y"
                    r="3.5"
                    class="radar-dot"
                  />
                  <text
                    v-for="(label, labelIndex) in radarView.labels"
                    :key="`label-${labelIndex}`"
                    :x="label.x"
                    :y="label.y"
                    :text-anchor="label.anchor"
                    class="radar-label"
                  >
                    <tspan :x="label.x">{{ label.text }}</tspan>
                    <tspan :x="label.x" dy="15" class="radar-score">{{ label.score }}</tspan>
                  </text>
                </svg>
                <ul class="radar-evidence">
                  <li v-for="item in report.abilityRadar" :key="item.dimension">
                    <strong>{{ item.dimension }}（{{ item.score }}）</strong>：{{ item.evidence || '暂无依据' }}
                  </li>
                </ul>
              </div>
              <el-empty v-else description="暂无能力雷达数据" :image-size="56" />
            </el-card>
          </el-col>

          <el-col :xs="24" :lg="12">
            <el-card shadow="never" class="detail-card">
              <template #header><span class="card-title">学习特征</span></template>
              <div class="trait-list">
                <div class="trait-item">
                  <div class="trait-head">
                    <span class="trait-label">难度偏好</span>
                    <el-tag effect="plain">{{ difficultyInfo.label }}</el-tag>
                  </div>
                  <div v-if="difficultyInfo.distribution.length" class="trait-tags">
                    <el-tag
                      v-for="item in difficultyInfo.distribution"
                      :key="item"
                      size="small"
                      type="info"
                      effect="plain"
                    >
                      {{ item }}
                    </el-tag>
                  </div>
                  <div class="trait-desc">{{ difficultyInfo.rationale || '暂无足够练习数据判断难度偏好' }}</div>
                </div>

                <div class="trait-item">
                  <div class="trait-head">
                    <span class="trait-label">求助倾向</span>
                    <el-tag :type="helpInfo.tagType" effect="plain">{{ helpInfo.label }}</el-tag>
                  </div>
                  <div class="trait-tags">
                    <el-tag size="small" type="info" effect="plain">提示 {{ helpInfo.hintCount }} 次</el-tag>
                    <el-tag size="small" type="info" effect="plain">AI 对话 {{ helpInfo.chatCount }} 次</el-tag>
                    <el-tag size="small" type="info" effect="plain">代完成 {{ helpInfo.completeCount }} 次</el-tag>
                  </div>
                  <div class="trait-desc">{{ helpInfo.rationale || '暂无求助行为数据' }}</div>
                </div>

                <div class="trait-item">
                  <div class="trait-head">
                    <span class="trait-label">常见错误模式</span>
                    <span class="trait-count">{{ errorPatterns.length }} 项</span>
                  </div>
                  <div v-if="errorPatterns.length" class="error-list">
                    <div v-for="(item, index) in errorPatterns" :key="index" class="error-item">
                      <el-tag size="small" :type="severityType(item.severity)" effect="plain">
                        {{ severityLabel(item.severity) }}
                      </el-tag>
                      <div>
                        <div class="error-pattern">{{ item.pattern }}</div>
                        <div v-if="item.evidence" class="error-evidence">{{ item.evidence }}</div>
                      </div>
                    </div>
                  </div>
                  <div v-else class="trait-desc">暂未识别到明显错误模式</div>
                </div>
              </div>
            </el-card>
          </el-col>
        </el-row>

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
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import { fetchLearningReport } from '../api/algo'
import { useUserStore } from '../store/user'

const userStore = useUserStore()
const report = ref(null)
const loading = ref(false)
const error = ref('')

const DIFFICULTY_LABELS = { easy: '简单', medium: '中等', hard: '困难', unknown: '暂未判断' }
const HELP_LABELS = {
  independent: '自主学习',
  moderate: '适度求助',
  dependent: '依赖帮助',
  unknown: '暂未判断'
}

const radarView = computed(() => {
  const raw = Array.isArray(report.value?.abilityRadar) ? report.value.abilityRadar : []
  if (!raw.length) return null
  const cx = 210
  const cy = 148
  const radius = 88
  const count = raw.length
  const point = (index, ratio) => {
    const angle = -Math.PI / 2 + (index * 2 * Math.PI) / count
    return {
      x: cx + Math.cos(angle) * radius * ratio,
      y: cy + Math.sin(angle) * radius * ratio
    }
  }
  const polygonOf = (ratios) =>
    ratios
      .map((ratio, index) => {
        const p = point(index, ratio)
        return `${p.x.toFixed(1)},${p.y.toFixed(1)}`
      })
      .join(' ')
  const ratios = raw.map((item) => Math.max(0, Math.min(100, Number(item.score) || 0)) / 100)
  const rings = [0.25, 0.5, 0.75, 1].map((ratio) => polygonOf(raw.map(() => ratio)))
  const axes = raw.map((_, index) => point(index, 1))
  const dots = raw.map((_, index) => point(index, ratios[index]))
  const labels = raw.map((item, index) => {
    const p = point(index, 1.28)
    return {
      x: Number(p.x.toFixed(1)),
      y: Number((p.y + 4).toFixed(1)),
      anchor: Math.abs(p.x - cx) < 12 ? 'middle' : p.x > cx ? 'start' : 'end',
      text: item.dimension || '维度',
      score: Math.round(Number(item.score) || 0)
    }
  })
  return {
    cx,
    cy,
    rings,
    axes,
    dots,
    labels,
    polygon: polygonOf(ratios)
  }
})

const difficultyInfo = computed(() => {
  const data = report.value?.difficultyPreference || {}
  const preferred = data.preferred || 'unknown'
  const distribution =
    data.distribution && typeof data.distribution === 'object'
      ? Object.entries(data.distribution).map(
          ([key, value]) => `${DIFFICULTY_LABELS[key] || key} ${value} 个`
        )
      : []
  return {
    label: DIFFICULTY_LABELS[preferred] || preferred,
    distribution,
    rationale: data.rationale || ''
  }
})

const helpInfo = computed(() => {
  const data = report.value?.helpTendency || {}
  const level = data.level || 'unknown'
  const tagType =
    level === 'dependent' ? 'danger' : level === 'moderate' ? 'warning' : level === 'independent' ? 'success' : 'info'
  return {
    label: HELP_LABELS[level] || level,
    tagType,
    hintCount: data.hintCount ?? 0,
    chatCount: data.chatCount ?? 0,
    completeCount: data.completeCount ?? 0,
    rationale: data.rationale || ''
  }
})

const errorPatterns = computed(() => {
  const list = Array.isArray(report.value?.errorPatterns) ? report.value.errorPatterns : []
  return list.map((item) => {
    if (typeof item === 'string') {
      return { pattern: item, severity: 'low', evidence: '' }
    }
    return {
      pattern: item?.pattern || '未知错误模式',
      severity: item?.severity || 'low',
      evidence: item?.evidence || ''
    }
  })
})

const severityLabel = (severity) => ({ high: '高', medium: '中', low: '低' }[severity] || severity)
const severityType = (severity) => ({ high: 'danger', medium: 'warning', low: 'info' }[severity] || 'info')

const exportReport = () => {
  const markdown = report.value?.markdown
  if (!markdown) {
    ElMessage.warning('暂无可导出的报告内容')
    return
  }
  const blob = new Blob([markdown], { type: 'text/markdown;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = `学习画像报告-${report.value?.userId ?? userStore.user?.id ?? 'user'}.md`
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  URL.revokeObjectURL(url)
}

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

.head-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.radar-wrap {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.radar-svg {
  width: 100%;
  max-width: 420px;
  margin: 0 auto;
  display: block;
}

.radar-grid {
  fill: none;
  stroke: #dbe4ee;
  stroke-width: 1;
}

.radar-axis {
  stroke: #dbe4ee;
  stroke-width: 1;
}

.radar-area {
  fill: rgba(31, 78, 121, 0.22);
  stroke: #1f4e79;
  stroke-width: 2;
}

.radar-dot {
  fill: #1f4e79;
}

.radar-label {
  font-size: 11px;
  fill: #4b5563;
}

.radar-score {
  font-size: 11px;
  font-weight: 600;
  fill: #1f4e79;
}

.radar-evidence {
  margin: 0;
  padding-left: 18px;
  font-size: 12px;
  line-height: 1.7;
  color: #6b7280;
}

.trait-list {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.trait-item {
  padding-bottom: 12px;
  border-bottom: 1px solid #eef2f7;
}

.trait-item:last-child {
  padding-bottom: 0;
  border-bottom: none;
}

.trait-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8px;
}

.trait-label {
  font-size: 14px;
  font-weight: 600;
  color: #2b2f36;
}

.trait-count {
  font-size: 12px;
  color: #9aa3af;
}

.trait-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 8px;
}

.trait-desc {
  font-size: 13px;
  line-height: 1.7;
  color: #6b7280;
  white-space: pre-wrap;
}

.error-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.error-item {
  display: flex;
  align-items: flex-start;
  gap: 8px;
}

.error-pattern {
  font-size: 13px;
  color: #374151;
  line-height: 1.6;
}

.error-evidence {
  margin-top: 2px;
  font-size: 12px;
  color: #9aa3af;
  line-height: 1.6;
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