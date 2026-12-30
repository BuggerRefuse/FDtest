<template>
  <div class="progress-page">
    <div class="page-head">
      <div>
        <h2>我的进度</h2>
        <p>已通关 {{ progress?.solvedCount ?? 0 }} / {{ progress?.totalScenarios ?? 0 }} 个场景</p>
      </div>
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
    </div>

    <el-card shadow="never" class="progress-card">
      <el-table :data="rows" v-loading="loading" empty-text="还没有挑战记录">
        <el-table-column prop="name" label="场景" min-width="220" />
        <el-table-column prop="category" label="分类" width="120" />
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag v-if="row.solved" type="success" effect="plain">已通关</el-tag>
            <el-tag v-else-if="row.attempts > 0" type="warning" effect="plain">尝试中</el-tag>
            <el-tag v-else type="info" effect="plain">未开始</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="attempts" label="提交次数" width="100" />
        <el-table-column label="场景得分" width="100">
          <template #default="{ row }">
            <span v-if="row.score !== null" :class="{ 'score-penalized': row.agentCompleted }">
              {{ row.score }}
            </span>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="场景用时" width="120">
          <template #default="{ row }">{{ formatDuration(row.timeSpentSeconds) }}</template>
        </el-table-column>
        <el-table-column label="AI 代完成" width="110">
          <template #default="{ row }">
            <el-tag v-if="row.agentCompleted" type="danger" effect="plain">
              已扣 {{ row.agentPenalty }} 分
            </el-tag>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="首次通关时间" min-width="180">
          <template #default="{ row }">{{ formatTime(row.firstSolvedAt) }}</template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { Refresh } from '@element-plus/icons-vue'
import { fetchProgress, fetchScenarios } from '../api/scenarios'

const loading = ref(false)
const progress = ref(null)
const scenarios = ref([])

const rows = computed(() => {
  const map = new Map((progress.value?.items || []).map((item) => [item.sceneId, item]))
  return scenarios.value.map((scene) => {
    const item = map.get(scene.id)
    return {
      sceneId: scene.id,
      name: scene.name,
      category: scene.category,
      solved: !!item?.solved,
      attempts: item?.attempts || 0,
      score: item?.score ?? null,
      agentCompleted: !!item?.agentCompleted,
      agentPenalty: item?.agentPenalty || 0,
      timeSpentSeconds: item?.timeSpentSeconds || 0,
      firstSolvedAt: item?.firstSolvedAt
    }
  })
})

const formatTime = (value) => (value ? String(value).replace('T', ' ').slice(0, 19) : '-')
const formatDuration = (seconds) => {
  const total = Math.max(0, Math.round(Number(seconds) || 0))
  if (total < 60) return total > 0 ? `${total} 秒` : '-'
  const minutes = Math.floor(total / 60)
  const remain = total % 60
  if (minutes < 60) return remain ? `${minutes} 分 ${remain} 秒` : `${minutes} 分钟`
  const hours = Math.floor(minutes / 60)
  const restMinutes = minutes % 60
  return restMinutes ? `${hours} 小时 ${restMinutes} 分` : `${hours} 小时`
}

const load = async () => {
  loading.value = true
  try {
    const [progressData, sceneList] = await Promise.all([fetchProgress(), fetchScenarios()])
    progress.value = progressData
    scenarios.value = sceneList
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

.progress-card {
  border-radius: 10px;
}

.score-penalized {
  color: #d9534f;
  font-weight: 600;
}
</style>