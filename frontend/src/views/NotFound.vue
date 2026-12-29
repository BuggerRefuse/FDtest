<template>
  <div class="not-found">
    <div class="code">404</div>
    <p class="tip">页面不存在或已被移除</p>
    <el-button type="primary" @click="router.push('/')">返回首页</el-button>
  </div>
</template>

<script setup>
import { useRouter } from 'vue-router'

const router = useRouter()
</script>

<style scoped>
.not-found {
  height: 100%;
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 12px;
  background: #f4f6f9;
}

.code {
  font-size: 72px;
  font-weight: 700;
  color: #1f4e79;
}

.tip {
  margin: 0 0 8px;
  color: #6b7280;
}
</style>
