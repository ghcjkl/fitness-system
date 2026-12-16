<template>
  <div class="dashboard">
    <section class="welcome">
      <div class="welcome-text">
        <div class="eyebrow">今日概览</div>
        <h1>{{ greeting }}，{{ displayName }}</h1>
        <p>
          {{
            health && health.target
              ? '当前目标：' + health.target + '。把今天的记录留在这里，回头看得见变化。'
              : '把饮食和运动记下来，先从完善健康档案开始。'
          }}
        </p>
      </div>
      <div class="welcome-actions">
        <el-button size="large" class="ghost-btn" @click="go('/health')">编辑档案</el-button>
        <el-button size="large" type="primary" @click="go('/sport')">添加记录</el-button>
      </div>
    </section>

    <section class="kpis">
      <article v-for="k in kpis" :key="k.label" class="kpi">
        <div class="kpi-head">
          <span class="kpi-icon" :style="{ background: k.tint, color: k.color }">
            <app-icon :name="k.icon" :size="18" />
          </span>
          <span class="kpi-label">{{ k.label }}</span>
        </div>
        <div class="kpi-value">
          {{ k.value }}<small>{{ k.unit }}</small>
        </div>
        <div class="kpi-note">{{ k.note }}</div>
      </article>
    </section>

    <section class="daily-grid">
      <div class="trend-card">
        <div class="card-title-row">
          <div>
            <h3>这一周的节奏</h3>
            <p>饮食摄入与运动消耗</p>
          </div>
          <button type="button" class="text-action" @click="go('/stats')">查看趋势 →</button>
        </div>
        <div v-if="hasWeekRecords" class="trend-chart" role="img" aria-label="近七天饮食摄入与运动消耗柱状图">
          <div v-for="(day, index) in weekDays" :key="day.date || index" class="trend-day">
            <div class="trend-bars">
              <span class="trend-bar intake" :style="{ height: day.intakeHeight + '%' }" :title="`${day.date} 饮食摄入 ${day.intake} kcal`"></span>
              <span class="trend-bar burn" :style="{ height: day.burnHeight + '%' }" :title="`${day.date} 运动消耗 ${day.burn} kcal`"></span>
            </div>
            <span class="trend-label">{{ day.label }}</span>
          </div>
        </div>
        <div v-else class="trend-empty">记录饮食和运动后，这里会显示最近七天的变化。</div>
        <div class="trend-legend"><span><i class="intake-dot"></i>饮食摄入</span><span><i class="burn-dot"></i>运动消耗</span></div>
      </div>

      <div class="today-card">
        <div class="card-title-row"><div><h3>今天可以做</h3><p>从一件小事开始</p></div></div>
        <button v-for="action in todayActions" :key="action.path" type="button" class="today-action" @click="go(action.path)">
          <span class="action-state" :class="{ done: action.done }">{{ action.done ? '✓' : '' }}</span>
          <span class="action-copy"><strong>{{ action.title }}</strong><small>{{ action.detail }}</small></span>
          <span class="action-arrow">→</span>
        </button>
      </div>
    </section>

    <section class="new-feature-grid" aria-label="更多健康功能">
      <button type="button" class="feature-link friends-feature" @click="go('/friends')">
        <span class="feature-icon"><app-icon name="users" :size="22" /></span>
        <span class="feature-copy"><small>一起坚持</small><strong>朋友聊天</strong><span>找朋友，分享训练和饮食日常</span></span>
        <span class="feature-arrow">↗</span>
      </button>
      <button type="button" class="feature-link report-feature" @click="go('/report')">
        <span class="feature-icon"><app-icon name="report" :size="22" /></span>
        <span class="feature-copy"><small>读懂身体</small><strong>体检报告解读</strong><span>归档报告，识别并解读健康指标</span></span>
        <span class="feature-arrow">↗</span>
      </button>
    </section>

    <section v-if="warningsText" class="notice-card">
      <span class="notice-icon"><app-icon name="flame" :size="18" /></span>
      <div>
        <strong>今日提醒</strong>
        <p>{{ warningsText }}</p>
      </div>
    </section>

    <section class="news-card">
      <div class="news-head">
        <div>
          <h3>健康资讯</h3>
          <p>运动、饮食与作息的实用知识</p>
        </div>
        <div class="news-actions">
          <span class="news-count">{{ newsList.length }} 条<em v-if="newsUpdatedAt"> · 更新于 {{ newsUpdatedAt }}</em></span>
          <el-button link type="primary" @click="go('/news')">查看全部</el-button>
          <el-button link type="primary" :loading="newsLoading" @click="refreshNews">刷新</el-button>
        </div>
      </div>

      <div v-if="newsList.length" class="news-list">
        <button v-for="item in newsList" :key="item.id" type="button" class="news-item" @click="openNews(item)">
          <div class="news-main">
            <strong class="news-title">{{ item.title }}</strong>
            <p class="news-summary">{{ item.summary }}</p>
            <span class="news-meta">{{ item.source }} · {{ formatNewsTime(item.publishTime) }}</span>
          </div>
          <img v-if="item.cover" :src="item.cover" class="news-thumb" alt="" />
        </button>
      </div>
      <el-empty v-else description="暂无资讯，管理员可在「资讯管理」中发布" :image-size="60" />
    </section>

    <el-dialog v-model="newsVisible" :title="currentNews.title || '资讯详情'" width="640px">
      <div class="news-detail">
        <p class="news-detail-meta">{{ currentNews.source }} · {{ formatNewsTime(currentNews.publishTime) }}</p>
        <img v-if="currentNews.cover" :src="currentNews.cover" class="news-detail-cover" alt="" />
        <p class="news-detail-text">{{ currentNews.content }}</p>
      </div>
    </el-dialog>

    <section class="section">
      <div class="section-head">
        <h3>快捷入口</h3>
        <span>常用功能</span>
      </div>
      <div class="entries">
        <button
          v-for="entry in entries"
          :key="entry.path"
          type="button"
          class="entry"
          @click="go(entry.path)"
        >
          <span class="entry-icon" :style="{ background: entry.tint, color: entry.color }">
            <app-icon :name="entry.icon" :size="20" />
          </span>
          <span class="entry-text">
            <strong>{{ entry.title }}</strong>
            <span>{{ entry.desc }}</span>
          </span>
          <app-icon name="arrow" :size="16" class="entry-arrow" />
        </button>
      </div>
    </section>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getUserInfo } from '../api/user'
import { getHealth } from '../api/health'
import { dietStats } from '../api/diet'
import { getTrend } from '../api/stats'
import { getRandomNews } from '../api/news'
import AppIcon from '../components/AppIcon.vue'

const router = useRouter()
const info = ref({})
const health = ref(null)
const todayStats = ref({ calorie: 0, warnings: [] })
const todaySport = ref(0)
const weekTrend = ref(null)

// 首页健康资讯
const newsList = ref([])
const newsVisible = ref(false)
const currentNews = ref({})
const newsLoading = ref(false)
const newsUpdatedAt = ref('')

const loadNews = async () => {
  newsLoading.value = true
  try {
    const res = await getRandomNews(4)
    newsList.value = res.data || []
    newsUpdatedAt.value = new Date().toLocaleTimeString('zh-CN', { hour12: false }).slice(0, 5)
    return true
  } catch (e) {
    // 首页静默降级，失败时保留已有列表
    return false
  } finally {
    newsLoading.value = false
  }
}

const refreshNews = async () => {
  const ok = await loadNews()
  if (ok) ElMessage.success('资讯已刷新')
}

const openNews = (item) => {
  currentNews.value = item
  newsVisible.value = true
}

const formatNewsTime = (v) => (v ? String(v).replace('T', ' ').slice(0, 10) : '')

const localDate = () => {
  const d = new Date()
  return new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10)
}
const today = localDate()

const displayName = computed(() => info.value.nickname || info.value.username || '用户')
const greeting = computed(() => {
  const h = new Date().getHours()
  if (h < 11) return '早上好'
  if (h < 14) return '中午好'
  if (h < 18) return '下午好'
  return '晚上好'
})
const warningsText = computed(() => {
  const w = todayStats.value.warnings
  return Array.isArray(w) && w.length ? w.join('；') : ''
})

const weekDays = computed(() => {
  const data = weekTrend.value || {}
  const dates = data.dates || []
  const max = Math.max(1, ...(data.calorie || []), ...(data.burnCalorie || []))
  return dates.map((date, index) => {
    const intake = Number(data.calorie?.[index]) || 0
    const burn = Number(data.burnCalorie?.[index]) || 0
    return {
      date,
      label: String(date).slice(5).replace('-', '/'),
      intake,
      burn,
      intakeHeight: Math.round(intake / max * 100),
      burnHeight: Math.round(burn / max * 100)
    }
  })
})
const hasWeekRecords = computed(() => weekDays.value.some(day => day.intake > 0 || day.burn > 0))
const todayActions = computed(() => [
  { path: '/health', title: '完善健康档案', detail: health.value ? '查看或更新身体数据' : '补充基础信息，获得更贴合的建议', done: !!health.value },
  { path: '/diet', title: '记录今天的饮食', detail: todayStats.value.calorie > 0 ? `已记录 ${Math.round(todayStats.value.calorie)} kcal` : '记录三餐，了解营养摄入', done: todayStats.value.calorie > 0 },
  { path: '/sport', title: '记录一次运动', detail: todaySport.value > 0 ? `已运动 ${todaySport.value} 分钟` : '留下今天的运动记录', done: todaySport.value > 0 }
])

const kpis = computed(() => [
  {
    label: '今日摄入',
    value: todayStats.value.calorie || 0,
    unit: 'kcal',
    note: '饮食记录合计',
    icon: 'diet',
    tint: '#eef6e2',
    color: '#55752f'
  },
  {
    label: '今日运动',
    value: todaySport.value,
    unit: '分钟',
    note: '今天累计训练时长',
    icon: 'sport',
    tint: '#e5f3e5',
    color: '#2f7a4f'
  },
  {
    label: '体重',
    value: health.value && health.value.weight != null ? health.value.weight : '--',
    unit: 'kg',
    note: '来自健康档案',
    icon: 'scale',
    tint: '#e8f1ea',
    color: '#1f5c45'
  },
  {
    label: '体脂率',
    value: health.value && health.value.bodyFat != null ? health.value.bodyFat : '--',
    unit: '%',
    note: '来自健康档案',
    icon: 'drop',
    tint: '#e3f2ea',
    color: '#2b7a64'
  }
])

const entries = [
  {
    path: '/health',
    title: '健康档案',
    desc: '身高、体重、体脂与身体状态',
    icon: 'health',
    tint: '#e7f0ea',
    color: '#1f5c45'
  },
  {
    path: '/sport',
    title: '运动打卡',
    desc: '今天动了多久，消耗多少热量',
    icon: 'sport',
    tint: '#e5f3e5',
    color: '#2f7a4f'
  },
  {
    path: '/diet',
    title: '饮食打卡',
    desc: '三餐记录与每日营养目标',
    icon: 'diet',
    tint: '#eef6e2',
    color: '#55752f'
  },
  {
    path: '/stats',
    title: '数据可视化',
    desc: '体重与体脂的长期曲线',
    icon: 'stats',
    tint: '#e6f2ea',
    color: '#2f6f57'
  },
  {
    path: '/ai',
    title: '健康助手',
    desc: '提问健康问题，制定饮食和运动方案',
    icon: 'ai',
    tint: '#f1f5e6',
    color: '#6b8f2e'
  },
  {
    path: '/community',
    title: '社区分享',
    desc: '和同伴一起把坚持写下去',
    icon: 'community',
    tint: '#e9f3e5',
    color: '#3c7355'
  }
]

const go = (path) => router.push(path)

const load = async () => {
  const [u, h, d, t] = await Promise.allSettled([
    getUserInfo(),
    getHealth(),
    dietStats(today),
    getTrend(7)
  ])
  if (u.status === 'fulfilled') info.value = u.value.data || {}
  if (h.status === 'fulfilled') health.value = h.value.data
  if (d.status === 'fulfilled') todayStats.value = d.value.data || { calorie: 0, warnings: [] }
  if (t.status === 'fulfilled' && t.value.data) {
    weekTrend.value = t.value.data
    if (Array.isArray(t.value.data.sportDuration)) {
      todaySport.value = t.value.data.sportDuration.at(-1) || 0
    }
  }
  await loadNews()
}

onMounted(load)
</script>

<style scoped>
.dashboard {
  display: flex;
  flex-direction: column;
  gap: 22px;
}

.welcome {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 20px;
  flex-wrap: wrap;
}

.eyebrow {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--brand-3);
}

.welcome h1 {
  margin: 8px 0 6px;
  font-size: clamp(24px, 2.4vw, 32px);
  letter-spacing: -0.02em;
}

.welcome p {
  font-size: 13.5px;
  color: var(--muted);
}

.welcome-actions {
  display: flex;
  gap: 10px;
}

.welcome-actions :deep(.el-button) {
  border-radius: 12px;
  padding: 0 20px;
}

.ghost-btn {
  background: #ffffff;
  border: 1px solid var(--line);
  color: var(--ink-soft);
}

.kpis {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 16px;
}

.kpi {
  padding: 18px 20px;
  border-radius: 18px;
  background: var(--surface);
  border: 1px solid rgba(20, 53, 42, 0.04);
  box-shadow: var(--shadow-sm);
  transition: transform 0.2s ease, box-shadow 0.2s ease;
}

.kpi:hover {
  transform: translateY(-2px);
  box-shadow: var(--shadow);
}

.kpi-head {
  display: flex;
  align-items: center;
  gap: 9px;
}

.kpi-icon {
  width: 32px;
  height: 32px;
  border-radius: 10px;
  display: grid;
  place-items: center;
}

.kpi-label {
  font-size: 12.5px;
  color: var(--muted);
}

.kpi-value {
  margin: 14px 0 6px;
  font-size: 30px;
  font-weight: 700;
  line-height: 1;
  letter-spacing: -0.02em;
  font-variant-numeric: tabular-nums;
}

.kpi-value small {
  margin-left: 4px;
  font-size: 12px;
  font-weight: 600;
  color: var(--muted);
}

.kpi-note {
  font-size: 11.5px;
  color: #9aa6a0;
}

.notice-card {
  display: flex;
  gap: 12px;
  padding: 16px 18px;
  border-radius: 16px;
  border: 1px solid #dfeacb;
  background: linear-gradient(120deg, #f8fcec, #fdfef9);
}

.notice-icon {
  width: 34px;
  height: 34px;
  flex-shrink: 0;
  border-radius: 10px;
  display: grid;
  place-items: center;
  background: #eef7d9;
  color: #6b8f2e;
}

.notice-card strong {
  font-size: 13px;
}

.notice-card p {
  margin-top: 4px;
  font-size: 13px;
  line-height: 1.6;
  color: #5c6b4f;
}

.section-head {
  display: flex;
  align-items: baseline;
  gap: 10px;
  margin-bottom: 14px;
}

.section-head h3 {
  font-size: 15px;
}

.section-head span {
  font-size: 12px;
  color: var(--muted);
}

.entries {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(268px, 1fr));
  gap: 14px;
}

.entry {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 14px 16px;
  border: 1px solid rgba(20, 53, 42, 0.04);
  border-radius: 16px;
  background: var(--surface);
  box-shadow: var(--shadow-sm);
  text-align: left;
  font-family: inherit;
  cursor: pointer;
  transition: transform 0.2s ease, box-shadow 0.2s ease;
}

.entry:hover {
  transform: translateY(-2px);
  box-shadow: var(--shadow);
}

.entry-icon {
  width: 40px;
  height: 40px;
  flex-shrink: 0;
  border-radius: 12px;
  display: grid;
  place-items: center;
}

.entry-text {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}

.entry-text strong {
  font-size: 13.5px;
  color: var(--ink);
}

.entry-text span {
  font-size: 11.5px;
  color: var(--muted);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.entry-arrow {
  margin-left: auto;
  color: #b9c9bb;
}

.news-card {
  padding: 18px 20px 12px;
  border-radius: 18px;
  background: var(--surface);
  border: 1px solid rgba(20, 53, 42, 0.05);
  box-shadow: var(--shadow-sm, 0 6px 20px rgba(20, 53, 42, 0.06));
}

.news-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 8px;
}

.news-head h3 {
  font-size: 15px;
  color: var(--ink);
}

.news-head p {
  margin-top: 4px;
  font-size: 12px;
  color: var(--muted);
}

.news-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}

.news-count {
  font-size: 12px;
  color: var(--muted);
}

.news-count em {
  font-style: normal;
}

.news-list {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 6px 18px;
}

.news-item {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  padding: 12px 10px;
  border: none;
  border-radius: 12px;
  background: transparent;
  text-align: left;
  cursor: pointer;
  font-family: inherit;
  transition: background 0.18s ease;
}

.news-item:hover {
  background: rgba(31, 92, 69, 0.05);
}

.news-main {
  min-width: 0;
  flex: 1;
}

.news-title {
  display: block;
  font-size: 13.5px;
  color: var(--ink);
  line-height: 1.45;
}

.news-summary {
  margin-top: 3px;
  font-size: 12px;
  color: var(--muted);
  line-height: 1.5;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.news-meta {
  display: block;
  margin-top: 6px;
  font-size: 11px;
  color: #9aa6a0;
}

.news-thumb {
  width: 96px;
  height: 68px;
  flex-shrink: 0;
  border-radius: 10px;
  object-fit: cover;
  background: #eef4ec;
}

.news-detail-meta {
  font-size: 12px;
  color: var(--muted);
  margin-bottom: 12px;
}

.news-detail-cover {
  width: 100%;
  max-height: 260px;
  object-fit: cover;
  border-radius: 12px;
  margin-bottom: 12px;
}

.news-detail-text {
  font-size: 14px;
  line-height: 1.85;
  color: var(--ink);
  white-space: pre-wrap;
}

@media (max-width: 900px) {
  .news-list {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 1180px) {
  .kpis {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 768px) {
  .dashboard {
    gap: 16px;
  }

  .kpi {
    padding: 15px 16px;
  }

  .kpi-value {
    font-size: 26px;
    margin: 10px 0 5px;
  }

  .notice-card {
    padding: 13px 14px;
  }

  .entries {
    gap: 10px;
  }

  .entry {
    padding: 12px 14px;
  }
}

@media (max-width: 380px) {
  .kpis {
    grid-template-columns: 1fr;
  }

  .welcome-actions {
    width: 100%;
  }

  .welcome-actions :deep(.el-button) {
    flex: 1;
  }
}

/* 首页与第一版参考稿保持一致：完整数据区、清晰分栏、少量强调色 */
.dashboard { max-width: 1220px; margin: 0 auto; gap: 26px; }
.welcome { min-height: 80px; align-items: center; }
.eyebrow { color: var(--brand); font-size: 12px; letter-spacing: .08em; }
.welcome h1 { margin: 7px 0 6px; font-size: clamp(27px, 2.5vw, 35px); letter-spacing: -.035em; }
.welcome p { font-size: 14px; color: #68786e; }
.welcome-actions :deep(.el-button) { height: 42px; border-radius: 8px; padding: 0 17px; }
.ghost-btn { border-color: var(--line); color: var(--ink-soft); }

.kpis { grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 0; overflow: hidden; border: 1px solid var(--line); border-radius: 14px; background: #fff; }
.kpi { min-width: 0; padding: 23px 24px; border: 0; border-radius: 0; box-shadow: none; transition: none; }
.kpi + .kpi { border-left: 1px solid var(--line); }
.kpi:hover { transform: none; box-shadow: none; }
.kpi-head { gap: 0; }
.kpi-icon { display: none; }
.kpi-label { color: var(--muted); font-size: 13px; }
.kpi-value { margin: 24px 0 8px; font-size: clamp(28px, 2.9vw, 39px); letter-spacing: -.045em; }
.kpi-value small { font-size: 12px; font-weight: 500; letter-spacing: 0; }
.kpi-note { color: #7d8b81; font-size: 12px; }

.daily-grid { display: grid; grid-template-columns: minmax(0, 1.75fr) minmax(290px, 1fr); gap: 20px; }
.trend-card, .today-card { min-width: 0; padding: 24px 25px; border: 1px solid var(--line); border-radius: 14px; background: #fff; }
.card-title-row { display: flex; align-items: flex-start; justify-content: space-between; gap: 14px; }
.card-title-row h3 { color: var(--ink); font-size: 18px; letter-spacing: -.025em; }
.card-title-row p { margin-top: 5px; color: var(--muted); font-size: 12px; }
.text-action { padding: 3px 0; border: 0; background: transparent; color: var(--brand); font-family: inherit; font-size: 12px; font-weight: 500; cursor: pointer; white-space: nowrap; }
.text-action:hover { text-decoration: underline; }
.trend-chart { display: grid; grid-template-columns: repeat(7, minmax(0, 1fr)); align-items: end; gap: 12px; height: 205px; margin-top: 25px; padding: 12px 8px 0; border-bottom: 1px solid var(--line); background: repeating-linear-gradient(to top, transparent 0, transparent 59px, #f0f2ee 60px, transparent 61px); }
.trend-day { display: flex; flex-direction: column; align-items: center; justify-content: flex-end; min-width: 0; height: 100%; }
.trend-bars { display: flex; align-items: flex-end; justify-content: center; gap: 5px; width: 100%; height: calc(100% - 30px); }
.trend-bar { width: min(16px, 34%); min-height: 0; border-radius: 4px 4px 0 0; }
.trend-bar.intake { background: #2b6a55; }
.trend-bar.burn { background: #d4a56f; }
.trend-label { display: block; height: 30px; padding-top: 10px; color: var(--muted); font-size: 11px; white-space: nowrap; }
.trend-empty { display: grid; place-items: center; min-height: 205px; margin-top: 25px; color: var(--muted); font-size: 13px; text-align: center; }
.trend-legend { display: flex; gap: 22px; margin-top: 14px; color: var(--muted); font-size: 11px; }
.trend-legend span { display: inline-flex; align-items: center; gap: 7px; }
.trend-legend i { width: 7px; height: 7px; border-radius: 50%; }
.intake-dot { background: #2b6a55; }.burn-dot { background: #d4a56f; }
.today-card { padding-bottom: 12px; }
.today-card .card-title-row { margin-bottom: 15px; }
.today-action { display: flex; align-items: center; gap: 13px; width: 100%; min-height: 75px; padding: 12px 0; border: 0; border-top: 1px solid var(--line); border-radius: 0; background: transparent; text-align: left; cursor: pointer; }
.today-action:hover .action-copy strong { color: var(--brand); }
.action-state { flex: none; display: grid; place-items: center; width: 26px; height: 26px; border: 1px solid #d0dad0; border-radius: 50%; color: #fff; font-size: 13px; }
.action-state.done { border-color: #e7f0e9; background: #e7f0e9; color: var(--brand); }
.action-copy { display: flex; flex: 1; flex-direction: column; gap: 4px; min-width: 0; }
.action-copy strong { color: var(--ink); font-size: 13px; font-weight: 600; }
.action-copy small { color: var(--muted); font-size: 11px; }
.action-arrow { color: #a7b3a9; font-size: 16px; }

.notice-card { border-color: #eadcc8; border-radius: 12px; background: #faf7f0; }
.notice-icon { background: #f1e6d6; color: #936d40; }
.news-card { border: 1px solid var(--line); border-radius: 14px; box-shadow: none; }
.news-head h3, .section-head h3 { font-size: 18px; letter-spacing: -.025em; }
.news-item { border-radius: 8px; }
.news-item:hover { background: #f6f8f5; }
.entry { border: 1px solid var(--line); border-radius: 12px; box-shadow: none; transition: border-color .18s ease, background .18s ease; }
.entry:hover { transform: none; border-color: #cadbce; background: #fbfcfa; box-shadow: none; }
.entry-icon { width: 38px; height: 38px; border-radius: 8px; }

.new-feature-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 18px; }
.feature-link { display: flex; align-items: center; gap: 18px; min-height: 122px; padding: 22px 25px; border: 1px solid #d5e2d5; border-radius: 14px; background: #edf5ec; text-align: left; font-family: inherit; cursor: pointer; transition: border-color .2s ease, transform .2s ease; }
.feature-link:hover { border-color: #9bbca3; transform: translateY(-2px); }
.report-feature { border-color: #eadfce; background: #f7f3eb; }
.report-feature:hover { border-color: #cdb997; }
.feature-icon { display: grid; flex: none; place-items: center; width: 52px; height: 52px; border-radius: 12px; background: #dcebdd; color: var(--brand); }
.report-feature .feature-icon { background: #eee4d5; color: #856942; }
.feature-copy { display: flex; flex-direction: column; gap: 4px; min-width: 0; }
.feature-copy small { color: #64816c; font-size: 11px; font-weight: 700; letter-spacing: .08em; }
.report-feature .feature-copy small { color: #94794f; }
.feature-copy strong { color: var(--ink); font-size: 18px; letter-spacing: -.025em; }
.feature-copy span { color: #6f8074; font-size: 12px; }
.feature-arrow { align-self: flex-start; margin-left: auto; color: #719178; font-size: 21px; line-height: 1; }
.report-feature .feature-arrow { color: #a38760; }

@media (max-width: 1100px) {
  .daily-grid { grid-template-columns: 1fr; }
}
@media (max-width: 900px) {
  .kpis { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .kpi:nth-child(3) { border-left: 0; }
  .kpi:nth-child(n+3) { border-top: 1px solid var(--line); }
}
@media (max-width: 768px) {
  .new-feature-grid { grid-template-columns: 1fr; gap: 12px; }
  .feature-link { min-height: 106px; padding: 18px; }
  .dashboard { gap: 18px; }
  .welcome { align-items: flex-start; }
  .welcome h1 { font-size: 27px; }
  .trend-card, .today-card { padding: 20px 18px; }
  .trend-chart { gap: 5px; }
  .kpi { padding: 17px 18px; }
  .kpi-value { margin-top: 17px; font-size: 29px; }
}
@media (max-width: 380px) {
  .kpis { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .kpi:nth-child(2n+1) { border-left: 0; }
  .kpi:nth-child(2n) { border-left: 1px solid var(--line); }
  .kpi-value { font-size: 25px; }
}
</style>
