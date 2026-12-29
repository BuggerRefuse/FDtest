<template>
  <div>
    <div class="toolbar">
      <el-input v-model="keyword" placeholder="按用户名 / 操作 / 路径搜索" clearable
                style="width: 320px" @keyup.enter="search" @clear="search" />
      <div>
        <el-button type="primary" :icon="Search" @click="search">查询</el-button>
        <el-button :icon="Refresh" @click="load">刷新</el-button>
      </div>
    </div>

    <el-card shadow="never" class="table-card">
      <el-table :data="rows" v-loading="loading" stripe>
        <el-table-column prop="id" label="ID" width="60" />
        <el-table-column prop="username" label="用户" width="120" />
        <el-table-column prop="action" label="操作" width="150" />
        <el-table-column prop="resource" label="资源" width="80" />
        <el-table-column prop="method" label="方法" width="70" />
        <el-table-column prop="path" label="路径" min-width="160" show-overflow-tooltip />
        <el-table-column label="结果" width="80">
          <template #default="{ row }">
            <el-tag :type="row.success ? 'success' : 'danger'" size="small">
              {{ row.success ? '成功' : '失败' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="ip" label="IP" width="120" />
        <el-table-column prop="costMs" label="耗时(ms)" width="90" />
        <el-table-column label="时间" width="180">
          <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-pagination
          background
          layout="total, prev, pager, next, sizes"
          :total="total"
          :page-sizes="[10, 20, 50]"
          :current-page="page + 1"
          :page-size="size"
          @current-change="onPageChange"
          @size-change="onSizeChange"
        />
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { Refresh, Search } from '@element-plus/icons-vue'
import { fetchAuditLogs } from '../api/audit'

const rows = ref([])
const total = ref(0)
const page = ref(0)
const size = ref(10)
const keyword = ref('')
const loading = ref(false)

const formatTime = (value) => (value ? String(value).replace('T', ' ').slice(0, 19) : '-')

const load = async () => {
  loading.value = true
  try {
    const data = await fetchAuditLogs({ page: page.value, size: size.value, keyword: keyword.value || undefined })
    rows.value = data.items
    total.value = data.total
  } catch (e) {
    rows.value = []
  } finally {
    loading.value = false
  }
}

const search = () => {
  page.value = 0
  load()
}

const onPageChange = (current) => {
  page.value = current - 1
  load()
}

const onSizeChange = (newSize) => {
  size.value = newSize
  page.value = 0
  load()
}

onMounted(load)
</script>

<style scoped>
.toolbar {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
  flex-wrap: wrap;
}

.table-card {
  border-radius: 10px;
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 16px;
}
</style>
