<template>
  <div class="profile">
    <el-card shadow="never" class="profile-card">
      <template #header>
        <span class="card-title">账号信息</span>
      </template>
      <div class="profile-top">
        <el-avatar :size="64" class="avatar">{{ initials }}</el-avatar>
        <div>
          <div class="name">{{ userStore.displayName }}</div>
          <div class="role">
            <el-tag :type="userStore.isAdmin ? 'warning' : 'info'" effect="plain" size="small">
              {{ userStore.isAdmin ? '管理员' : '普通用户' }}
            </el-tag>
          </div>
        </div>
      </div>
      <el-descriptions :column="2" border>
        <el-descriptions-item label="用户 ID">{{ user?.id ?? '-' }}</el-descriptions-item>
        <el-descriptions-item label="用户名">{{ user?.username ?? '-' }}</el-descriptions-item>
        <el-descriptions-item label="昵称">{{ user?.nickname ?? '-' }}</el-descriptions-item>
        <el-descriptions-item label="状态">{{ user?.enabled ? '启用' : '停用' }}</el-descriptions-item>
        <el-descriptions-item label="角色">{{ user?.role ?? '-' }}</el-descriptions-item>
        <el-descriptions-item label="注册时间">{{ formatTime(user?.createdAt) }}</el-descriptions-item>
      </el-descriptions>
    </el-card>

    <el-card shadow="never" class="profile-card">
      <template #header>
        <span class="card-title">修改密码</span>
      </template>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="96px" class="pwd-form">
        <el-form-item label="当前密码" prop="oldPassword">
          <el-input v-model="form.oldPassword" type="password" show-password placeholder="请输入当前密码" />
        </el-form-item>
        <el-form-item label="新密码" prop="newPassword">
          <el-input v-model="form.newPassword" type="password" show-password placeholder="6-64 位新密码" />
        </el-form-item>
        <el-form-item label="确认新密码" prop="confirmPassword">
          <el-input v-model="form.confirmPassword" type="password" show-password placeholder="再次输入新密码" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="saving" @click="submit">保存修改</el-button>
          <el-button @click="reset">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { changePassword } from '../api/auth'
import { useUserStore } from '../store/user'

const userStore = useUserStore()
const user = computed(() => userStore.user)
const formatTime = (value) => (value ? String(value).replace('T', ' ').slice(0, 19) : '-')
const initials = computed(() => (userStore.displayName || 'U').slice(0, 1).toUpperCase())

const formRef = ref(null)
const saving = ref(false)
const form = reactive({ oldPassword: '', newPassword: '', confirmPassword: '' })

const validateConfirm = (rule, value, callback) => {
  if (!value) {
    callback(new Error('请再次输入新密码'))
  } else if (value !== form.newPassword) {
    callback(new Error('两次输入的新密码不一致'))
  } else {
    callback()
  }
}

const rules = {
  oldPassword: [{ required: true, message: '请输入当前密码', trigger: 'blur' }],
  newPassword: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { min: 6, max: 64, message: '密码长度为 6-64 位', trigger: 'blur' }
  ],
  confirmPassword: [{ validator: validateConfirm, trigger: 'blur' }]
}

const reset = () => {
  form.oldPassword = ''
  form.newPassword = ''
  form.confirmPassword = ''
  formRef.value?.clearValidate()
}

const submit = async () => {
  if (!formRef.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  saving.value = true
  try {
    await changePassword({ oldPassword: form.oldPassword, newPassword: form.newPassword })
    ElMessage.success('密码修改成功，请重新登录')
    userStore.logout()
    window.location.assign('/login')
  } catch (e) {
    // error already shown by interceptor
  } finally {
    saving.value = false
  }
}

onMounted(() => {
  userStore.loadMe().catch(() => {})
})
</script>

<style scoped>
.profile {
  max-width: 880px;
}

.profile-card {
  border-radius: 10px;
  margin-bottom: 16px;
}

.card-title {
  font-weight: 600;
  color: #2b2f36;
}

.profile-top {
  display: flex;
  align-items: center;
  gap: 16px;
  margin-bottom: 20px;
}

.avatar {
  background: #1f4e79;
  color: #fff;
  font-size: 24px;
  font-weight: 600;
}

.name {
  font-size: 18px;
  font-weight: 600;
  margin-bottom: 6px;
}

.pwd-form {
  max-width: 460px;
}
</style>
