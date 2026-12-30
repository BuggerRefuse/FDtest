<template>
  <div class="admin-users-page">
    <div class="page-head">
      <div>
        <h2>用户管理</h2>
        <p>查看平台注册用户，调整角色与启用状态，或重置登录密码</p>
      </div>
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
    </div>

    <el-card shadow="never" class="filter-card">
      <div class="filter-row">
        <el-input
          v-model="filters.keyword"
          placeholder="搜索用户名或昵称"
          clearable
          class="filter-input"
          @keyup.enter="search"
        />
        <el-select v-model="filters.role" placeholder="全部角色" clearable class="filter-select">
          <el-option label="普通用户" value="USER" />
          <el-option label="管理员" value="ADMIN" />
        </el-select>
        <el-select v-model="filters.enabled" placeholder="全部状态" clearable class="filter-select">
          <el-option label="已启用" :value="true" />
          <el-option label="已停用" :value="false" />
        </el-select>
        <el-button type="primary" @click="search">查询</el-button>
        <el-button @click="resetFilters">重置</el-button>
      </div>
    </el-card>

    <el-card shadow="never" class="table-card">
      <el-table :data="users" v-loading="loading" stripe>
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="username" label="用户名" min-width="130" />
        <el-table-column prop="nickname" label="昵称" min-width="120">
          <template #default="{ row }">{{ row.nickname || '-' }}</template>
        </el-table-column>
        <el-table-column label="角色" width="140">
          <template #default="{ row }">
            <el-select
              v-model="row.role"
              size="small"
              :disabled="row.id === currentUserId || updatingId === row.id"
              @change="(value) => changeRole(row, value)"
            >
              <el-option label="普通用户" value="USER" />
              <el-option label="管理员" value="ADMIN" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="120">
          <template #default="{ row }">
            <el-switch
              v-model="row.enabled"
              :disabled="row.id === currentUserId || updatingId === row.id"
              @change="(value) => toggleEnabled(row, value)"
            />
          </template>
        </el-table-column>
        <el-table-column label="注册时间" min-width="170">
          <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="130" fixed="right">
          <template #default="{ row }">
            <el-button size="small" type="primary" plain @click="openReset(row)">重置密码</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-pagination
          v-model:current-page="page"
          v-model:page-size="size"
          :total="total"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next"
          @current-change="load"
          @size-change="onSizeChange"
        />
      </div>
    </el-card>

    <el-dialog v-model="resetVisible" title="重置用户密码" width="420px" @closed="resetForm">
      <p class="reset-tip">将为用户 <strong>{{ resetTarget?.username }}</strong> 设置新密码。</p>
      <el-form :model="resetData" label-width="80px">
        <el-form-item label="新密码">
          <el-input
            v-model="resetData.newPassword"
            type="password"
            show-password
            maxlength="64"
            placeholder="请输入 6-64 位新密码"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="resetVisible = false">取消</el-button>
        <el-button type="primary" :loading="resetting" @click="submitReset">确认重置</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { Refresh } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { fetchAdminUsers, updateAdminUser, resetAdminUserPassword } from '../api/admin'
import { useUserStore } from '../store/user'

const userStore = useUserStore()
const currentUserId = computed(() => userStore.user?.id)

const users = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(10)
const loading = ref(false)
const updatingId = ref(null)

const filters = reactive({
  keyword: '',
  role: '',
  enabled: ''
})

const resetVisible = ref(false)
const resetTarget = ref(null)
const resetData = reactive({ newPassword: '' })
const resetting = ref(false)

const formatTime = (value) => {
  if (!value) return '-'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString('zh-CN', { hour12: false })
}

const buildParams = () => {
  const params = { page: page.value - 1, size: size.value }
  if (filters.keyword.trim()) params.keyword = filters.keyword.trim()
  if (filters.role) params.role = filters.role
  if (filters.enabled !== '' && filters.enabled !== null && filters.enabled !== undefined) {
    params.enabled = filters.enabled
  }
  return params
}

const load = async () => {
  loading.value = true
  try {
    const data = await fetchAdminUsers(buildParams())
    users.value = data?.items || []
    total.value = Number(data?.total || 0)
  } catch (e) {
    users.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

const search = () => {
  page.value = 1
  load()
}

const resetFilters = () => {
  filters.keyword = ''
  filters.role = ''
  filters.enabled = ''
  search()
}

const onSizeChange = () => {
  page.value = 1
  load()
}

const toggleEnabled = async (row, value) => {
  updatingId.value = row.id
  try {
    await updateAdminUser(row.id, { enabled: value })
    ElMessage.success(value ? '用户已启用' : '用户已停用')
  } catch (e) {
    load()
  } finally {
    updatingId.value = null
  }
}

const changeRole = async (row, value) => {
  updatingId.value = row.id
  try {
    await updateAdminUser(row.id, { role: value })
    ElMessage.success('用户角色已更新')
  } catch (e) {
    load()
  } finally {
    updatingId.value = null
  }
}

const openReset = (row) => {
  resetTarget.value = row
  resetVisible.value = true
}

const resetForm = () => {
  resetTarget.value = null
  resetData.newPassword = ''
}

const submitReset = async () => {
  if (!resetTarget.value) return
  const pwd = resetData.newPassword.trim()
  if (pwd.length < 6 || pwd.length > 64) {
    ElMessage.warning('新密码长度需为 6-64 位')
    return
  }
  try {
    await ElMessageBox.confirm(`确认重置 ${resetTarget.value.username} 的密码吗？`, '重置密码', {
      confirmButtonText: '确认',
      cancelButtonText: '取消',
      type: 'warning'
    })
  } catch (e) {
    return
  }
  resetting.value = true
  try {
    await resetAdminUserPassword(resetTarget.value.id, { newPassword: pwd })
    ElMessage.success('密码已重置')
    resetVisible.value = false
  } catch (e) {
    // http interceptor already shows the error message
  } finally {
    resetting.value = false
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

.filter-card,
.table-card {
  border-radius: 10px;
  margin-bottom: 16px;
}

.filter-card :deep(.el-card__body) {
  padding-bottom: 6px;
}

.filter-row {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
}

.filter-input {
  width: 220px;
}

.filter-select {
  width: 140px;
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 16px;
}

.reset-tip {
  margin: 0 0 16px;
  font-size: 13px;
  color: #4b5563;
}
</style>