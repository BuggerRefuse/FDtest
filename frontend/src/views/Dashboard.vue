<template>
  <div class="dashboard">
    <section class="hero">
      <div class="hero-main">
        <div class="hero-eyebrow">PROJECT OVERVIEW · MIRRORRANGE</div>
        <div class="hero-slogan">
          <span class="slogan-text">于镜像内试错，于边界外无恙</span>
        </div>
        <h2 class="welcome-title">欢迎回来，{{ userStore.displayName }}</h2>
        <p class="welcome-sub">基于大语言模型的交互式 Web 安全靶场平台</p>
        <p class="hero-desc">
          从漏洞场景选择、Docker 实例调度、在线漏洞实战，到 AI 三级提示、学习画像与个性化推荐，平台主链路已全部就绪。
        </p>
        <div class="hero-tags">
          <span>15 个漏洞场景</span>
          <span>4 种后端语言</span>
          <span>ReAct 工具调用</span>
          <span>SASRec 推荐</span>
        </div>
      </div>

      <div class="hero-side">
        <div class="hero-actions">
          <el-button type="primary" size="large" :icon="Grid" @click="go('/scenarios')">
            进入场景大厅
          </el-button>
          <el-button class="ghost-btn" size="large" :icon="ChatDotRound" @click="go('/assistant')">
            AI 助手
          </el-button>
        </div>
        <div class="hero-links">
          <span @click="go('/progress')">我的进度</span>
          <span @click="go('/report')">学习画像</span>
          <span @click="go('/recommendations')">推荐列表</span>
          <span v-if="userStore.isAdmin" @click="go('/admin/resources')">资源监控</span>
        </div>
        <div class="server-time">服务器时间：{{ formatTime(status?.time) }}</div>
      </div>
    </section>

    <el-row :gutter="16" class="stat-row">
      <el-col :xs="24" :sm="12" :lg="6">
        <div class="stat-card">
          <div class="stat-label">后端服务</div>
          <div class="stat-value" :class="status ? 'ok' : 'bad'">{{ status ? '运行中' : '不可用' }}</div>
          <div class="stat-hint">version {{ status?.version || '-' }}</div>
        </div>
      </el-col>
      <el-col :xs="24" :sm="12" :lg="6">
        <div class="stat-card">
          <div class="stat-label">MySQL 数据库</div>
          <div class="stat-value" :class="status?.database ? 'ok' : 'bad'">
            {{ status?.database ? '已连接' : '未连接' }}
          </div>
          <div class="stat-hint">主数据存储</div>
        </div>
      </el-col>
      <el-col :xs="24" :sm="12" :lg="6">
        <div class="stat-card">
          <div class="stat-label">Redis</div>
          <div class="stat-value" :class="status?.redis ? 'ok' : 'bad'">
            {{ status?.redis ? '已连接' : '未连接' }}
          </div>
          <div class="stat-hint">提示状态、会话与画像缓存</div>
        </div>
      </el-col>
      <el-col :xs="24" :sm="12" :lg="6">
        <div class="stat-card">
          <div class="stat-label">平台数据</div>
          <div class="stat-value neutral">{{ status?.userCount ?? '-' }} <span class="unit">用户</span></div>
          <div class="stat-hint">累计审计事件 {{ status?.auditCount ?? '-' }} 条</div>
        </div>
      </el-col>
    </el-row>

    <div class="section-head">
      <div>
        <h3>项目模块</h3>
        <p>平台已完成的核心能力与实现概览</p>
      </div>
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新状态</el-button>
    </div>

    <el-row :gutter="16" class="module-row">
      <el-col v-for="item in modules" :key="item.title" :xs="24" :sm="12" :lg="8">
        <div class="module-card" :class="{ clickable: item.path }" @click="item.path && go(item.path)">
          <div class="module-top">
            <div class="module-icon">
              <el-icon :size="20"><component :is="item.icon" /></el-icon>
            </div>
            <span v-if="item.tag" class="module-tag">{{ item.tag }}</span>
          </div>
          <h4 class="module-title">{{ item.title }}</h4>
          <p class="module-desc">{{ item.desc }}</p>
          <div v-if="item.path" class="module-link">
            进入查看 <el-icon><ArrowRight /></el-icon>
          </div>
        </div>
      </el-col>
    </el-row>

    <section class="flow-card">
      <div class="flow-head">
        <div>
          <h3>学习闭环</h3>
          <p>从选择场景到画像推荐的完整主链路</p>
        </div>
        <span class="flow-badge">全链路已打通</span>
      </div>
      <div class="flow-list">
        <div v-for="(step, index) in flowSteps" :key="step.title" class="flow-item">
          <div class="flow-index">{{ index + 1 }}</div>
          <div>
            <div class="flow-title">{{ step.title }}</div>
            <div class="flow-desc">{{ step.desc }}</div>
          </div>
        </div>
      </div>
    </section>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  ArrowRight,
  ChatDotRound,
  DataAnalysis,
  Document,
  Grid,
  Monitor,
  Refresh,
  Star
} from '@element-plus/icons-vue'
import { fetchStatus } from '../api/platform'
import { useUserStore } from '../store/user'

const router = useRouter()
const userStore = useUserStore()
const status = ref(null)
const loading = ref(false)

const modules = [
  {
    title: '多语言漏洞靶场',
    tag: '15 个场景',
    icon: Grid,
    path: '/scenarios',
    desc: '覆盖 SQL 注入、XSS、SSRF、XXE、文件上传、反序列化、命令注入等漏洞场景，使用 Java、Python、Node.js、Go 四种语言实现。'
  },
  {
    title: 'Docker 实例调度',
    tag: '按需启停',
    icon: Monitor,
    path: '/progress',
    desc: '自动发现场景元数据，按需启动和回收靶场实例，分配访问端口并通过 /instance/** 反向代理进入容器。'
  },
  {
    title: 'ReAct AI 助手',
    tag: '三级提示',
    icon: ChatDotRound,
    path: '/assistant',
    desc: '多轮工具调用读取学习进度与行为日志，按方向引导、关键点纠错、引导代完成三级规则提示，达标后生成学习报告。'
  },
  {
    title: '学习画像',
    tag: '双路径生成',
    icon: DataAnalysis,
    path: '/report',
    desc: 'DeepSeek 生成画像为主路径，异常时自动降级规则画像，输出六维能力雷达、错误模式、求助倾向与数据完整度。'
  },
  {
    title: 'SASRec 推荐',
    tag: '可解释 Top-K',
    icon: Star,
    path: '/recommendations',
    desc: '基于最近学习行为序列进行序列建模，结合薄弱维度、难度偏好和未通关场景，输出带推荐理由的 Top-K 场景。'
  },
  {
    title: '平台安全与部署',
    tag: '统一网关',
    icon: Document,
    path: '',
    desc: '网关统一 JWT 鉴权与路由，内部接口使用 Token 隔离；MySQL、Redis 与平台服务通过 Docker Compose 一体化部署。'
  }
]

const flowSteps = [
  { title: '选择场景', desc: '15 个 Web 漏洞靶场' },
  { title: '启动实例', desc: 'Docker 调度与端口分配' },
  { title: '漏洞实战', desc: '通过实例代理在线操作' },
  { title: '提交 Flag', desc: '后端校验并记录事件' },
  { title: 'AI 提示', desc: 'ReAct 读取进度与日志' },
  { title: '画像推荐', desc: '能力雷达与 SASRec Top-K' }
]

const load = async () => {
  loading.value = true
  try {
    status.value = await fetchStatus()
  } catch (e) {
    status.value = null
  } finally {
    loading.value = false
  }
}

const go = (path) => router.push(path)

const formatTime = (value) => {
  if (!value) return '-'
  return String(value).replace('T', ' ').slice(0, 19)
}

onMounted(load)
</script>

<style scoped>
.dashboard {
  max-width: 1600px;
  margin: 0 auto;
}

.hero {
  position: relative;
  overflow: hidden;
  display: flex;
  justify-content: space-between;
  gap: 32px;
  padding: 28px 32px;
  margin-bottom: 18px;
  border-radius: 14px;
  color: #fff;
  background: linear-gradient(120deg, #16375a 0%, #1f4e79 58%, #2e8b8b 100%);
  box-shadow: 0 10px 24px rgba(22, 55, 90, 0.16);
}

.hero::before,
.hero::after {
  content: "";
  position: absolute;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.07);
  pointer-events: none;
}

.hero::before {
  width: 240px;
  height: 240px;
  right: 190px;
  top: -120px;
}

.hero::after {
  width: 160px;
  height: 160px;
  right: 60px;
  bottom: -90px;
}

.hero-main {
  position: relative;
  z-index: 1;
  max-width: 840px;
}

.hero-eyebrow {
  margin-bottom: 10px;
  font-size: 12px;
  letter-spacing: 1.6px;
  color: rgba(255, 255, 255, 0.72);
}

.hero-slogan {
  position: relative;
  display: inline-flex;
  align-items: center;
  margin: 2px 0 14px;
  padding: 8px 22px 10px;
  overflow: hidden;
  border: 1px solid rgba(157, 245, 255, 0.38);
  border-radius: 12px;
  background: linear-gradient(100deg, rgba(6, 28, 50, 0.48), rgba(18, 68, 84, 0.4));
  box-shadow: inset 0 0 0 1px rgba(255, 255, 255, 0.05), 0 0 22px rgba(86, 224, 226, 0.18);
  animation: slogan-glow 3.4s ease-in-out infinite;
}

.hero-slogan::before {
  content: "";
  position: absolute;
  top: 0;
  left: -45%;
  width: 38%;
  height: 100%;
  background: linear-gradient(100deg, transparent, rgba(255, 255, 255, 0.4), transparent);
  transform: skewX(-20deg);
  animation: slogan-sweep 3.8s ease-in-out infinite;
  pointer-events: none;
}

.hero-slogan::after {
  content: "";
  position: absolute;
  right: 12%;
  bottom: 0;
  left: 12%;
  height: 2px;
  background: linear-gradient(90deg, transparent, #7ff0f5, #ffd27d, transparent);
  transform-origin: center;
  animation: slogan-line 3.8s ease-in-out infinite;
}

.slogan-text {
  position: relative;
  z-index: 1;
  background: linear-gradient(100deg, #ffffff 0%, #8ff4ff 28%, #ffe29a 50%, #8ff4ff 72%, #ffffff 100%);
  background-size: 220% 100%;
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
  -webkit-text-fill-color: transparent;
  filter: drop-shadow(0 0 8px rgba(111, 232, 240, 0.34));
  font-size: 30px;
  font-weight: 800;
  line-height: 1.35;
  letter-spacing: 1.5px;
  animation: slogan-flow 4.2s linear infinite;
}

@keyframes slogan-flow {
  from {
    background-position: 0% 50%;
  }
  to {
    background-position: -220% 50%;
  }
}

@keyframes slogan-sweep {
  0%,
  42% {
    left: -45%;
  }
  78%,
  100% {
    left: 120%;
  }
}

@keyframes slogan-line {
  0%,
  100% {
    opacity: 0.45;
    transform: scaleX(0.3);
  }
  50% {
    opacity: 1;
    transform: scaleX(1);
  }
}

@keyframes slogan-glow {
  0%,
  100% {
    border-color: rgba(157, 245, 255, 0.38);
    box-shadow: inset 0 0 0 1px rgba(255, 255, 255, 0.05), 0 0 18px rgba(86, 224, 226, 0.16);
  }
  50% {
    border-color: rgba(255, 210, 125, 0.58);
    box-shadow: inset 0 0 0 1px rgba(255, 255, 255, 0.1), 0 0 32px rgba(255, 210, 125, 0.26);
  }
}

.welcome-title {
  margin: 0 0 6px;
  font-size: 26px;
  font-weight: 600;
}

.welcome-sub {
  margin: 0 0 10px;
  font-size: 15px;
  color: rgba(255, 255, 255, 0.92);
}

.hero-desc {
  margin: 0;
  max-width: 760px;
  font-size: 13px;
  line-height: 1.7;
  color: rgba(255, 255, 255, 0.78);
}

.hero-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 16px;
}

.hero-tags span {
  padding: 4px 10px;
  border: 1px solid rgba(255, 255, 255, 0.24);
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.1);
  font-size: 12px;
  color: rgba(255, 255, 255, 0.9);
}

.hero-side {
  position: relative;
  z-index: 1;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  align-items: flex-end;
  min-width: 290px;
}

.hero-actions {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
  width: 100%;
}

.hero-actions :deep(.el-button) {
  width: 100%;
  margin-left: 0;
}

.hero-actions :deep(.el-button--primary) {
  background: #2e8b8b;
  border-color: #2e8b8b;
}

.hero-actions :deep(.el-button--primary:hover) {
  background: #267878;
  border-color: #267878;
}

.ghost-btn {
  background: rgba(255, 255, 255, 0.12);
  border-color: rgba(255, 255, 255, 0.28);
  color: #fff;
}

.ghost-btn:hover {
  background: rgba(255, 255, 255, 0.22);
  border-color: rgba(255, 255, 255, 0.45);
  color: #fff;
}

.hero-links {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: 14px;
  margin-top: 16px;
}

.hero-links span {
  font-size: 12px;
  color: rgba(255, 255, 255, 0.8);
  cursor: pointer;
}

.hero-links span:hover {
  color: #fff;
  text-decoration: underline;
}

.server-time {
  margin-top: 12px;
  font-size: 12px;
  color: rgba(255, 255, 255, 0.58);
}

.stat-row {
  margin-bottom: 4px;
}

.stat-card {
  background: #fff;
  border-radius: 10px;
  padding: 18px 20px;
  margin-bottom: 16px;
  border: 1px solid #e6eaf0;
}

.stat-label {
  font-size: 13px;
  color: #6b7280;
  margin-bottom: 8px;
}

.stat-value {
  font-size: 23px;
  font-weight: 600;
  margin-bottom: 6px;
}

.stat-value.ok {
  color: #2e8b8b;
}

.stat-value.bad {
  color: #b85c5c;
}

.stat-value.neutral {
  color: #1f4e79;
}

.unit {
  font-size: 14px;
  font-weight: 400;
  color: #6b7280;
}

.stat-hint {
  font-size: 12px;
  color: #9aa3af;
}

.section-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin: 4px 0 14px;
}

.section-head h3,
.flow-head h3 {
  margin: 0 0 4px;
  font-size: 17px;
  color: #1f4e79;
}

.section-head p,
.flow-head p {
  margin: 0;
  font-size: 12px;
  color: #8a94a3;
}

.module-row {
  margin-bottom: 2px;
}

.module-card {
  height: calc(100% - 16px);
  min-height: 156px;
  margin-bottom: 16px;
  padding: 18px 18px 16px;
  border: 1px solid #e6eaf0;
  border-radius: 10px;
  background: #fff;
  transition: border-color 0.2s, box-shadow 0.2s, transform 0.2s;
}

.module-card.clickable {
  cursor: pointer;
}

.module-card.clickable:hover {
  border-color: #b9d7dc;
  box-shadow: 0 6px 18px rgba(31, 78, 121, 0.08);
  transform: translateY(-1px);
}

.module-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 12px;
}

.module-icon {
  width: 36px;
  height: 36px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 9px;
  background: #edf5f6;
  color: #2e8b8b;
}

.module-tag {
  padding: 2px 8px;
  border-radius: 999px;
  background: #f2f6fb;
  color: #5c7b9b;
  font-size: 11px;
}

.module-title {
  margin: 0 0 8px;
  font-size: 15px;
  color: #263445;
}

.module-desc {
  margin: 0;
  font-size: 12px;
  line-height: 1.7;
  color: #6b7280;
}

.module-link {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  margin-top: 12px;
  font-size: 12px;
  color: #2e8b8b;
}

.flow-card {
  padding: 18px 22px 20px;
  border: 1px solid #e6eaf0;
  border-radius: 10px;
  background: #fff;
}

.flow-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  margin-bottom: 16px;
}

.flow-badge {
  padding: 3px 10px;
  border-radius: 999px;
  background: #edf7f2;
  color: #2e8b6c;
  font-size: 12px;
}

.flow-list {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
}

.flow-item {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 0 14px;
  border-right: 1px dashed #dbe3ec;
}

.flow-item:first-child {
  padding-left: 0;
}

.flow-item:last-child {
  padding-right: 0;
  border-right: none;
}

.flow-index {
  flex-shrink: 0;
  width: 24px;
  height: 24px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 50%;
  background: #1f4e79;
  color: #fff;
  font-size: 12px;
  font-weight: 600;
}

.flow-title {
  margin-bottom: 4px;
  font-size: 13px;
  font-weight: 600;
  color: #2b2f36;
}

.flow-desc {
  font-size: 11px;
  line-height: 1.5;
  color: #8a94a3;
}

@media (max-width: 1100px) {
  .hero {
    flex-direction: column;
  }

  .hero-side {
    align-items: flex-start;
    min-width: 0;
  }

  .hero-links {
    justify-content: flex-start;
  }

  .flow-list {
    grid-template-columns: repeat(3, minmax(0, 1fr));
    row-gap: 18px;
  }

  .flow-item:nth-child(3) {
    border-right: none;
  }
}

@media (max-width: 680px) {
  .hero {
    padding: 22px 20px;
  }

  .hero-slogan {
    padding: 7px 14px 9px;
  }

  .slogan-text {
    font-size: 21px;
    letter-spacing: 0.8px;
  }

  .hero-actions {
    grid-template-columns: 1fr;
  }

  .flow-list {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .flow-item {
    border-right: none;
  }
}

@media (prefers-reduced-motion: reduce) {
  .hero-slogan,
  .hero-slogan::before,
  .hero-slogan::after,
  .slogan-text {
    animation: none;
  }
}
</style>
