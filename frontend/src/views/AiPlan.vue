<template>
  <div class="ai-page">
    <header class="hero">
      <div>
        <h1>健康助手</h1>
        <p>关于饮食、运动或身体状态，都可以从一个具体问题开始。</p>
      </div>
      <button ref="mobilePlanTrigger" class="plan-trigger" type="button" @click="mobilePlanOpen = true">查看我的方案 <span aria-hidden="true">→</span></button>
    </header>

    <section id="chat" class="panel" :class="{ 'has-messages': messages.length > 0 }" aria-labelledby="chat-title">
      <header class="panel-head">
        <h2 id="chat-title" class="conversation-label">当前对话</h2>
        <div class="panel-actions">
          <button class="ghost" type="button" @click="router.push('/ai/history')">历史记录</button>
          <button v-if="messages.length" class="ghost" type="button" :disabled="chatLoading" @click="clearChat">新对话</button>
        </div>
      </header>

      <div ref="chatBody" class="chat-body" aria-live="polite">
        <div v-if="!messages.length" class="suggest-list">
          <div class="suggest-intro"><h3>今天想了解什么？</h3><p>你可以直接提问，或从这些常见问题开始。</p></div>
          <button v-for="q in suggestions" :key="q" type="button" class="suggest" @click="ask(q)">
            {{ q }}
          </button>
        </div>

        <div v-for="(m, i) in messages" :key="i" class="msg" :class="m.role">
          <span v-if="m.role === 'coach'" class="avatar" aria-hidden="true">助</span>
          <div class="msg-wrap">
            <div class="bubble">{{ m.text }}</div>
            <div v-if="m.sources && m.sources.length" class="sources">
              <span v-for="s in m.sources" :key="s.id || s">{{ s.title || s }}</span>
            </div>
            <div v-if="m.retrieval === 'fallback-local'" class="retrieval-hint">
              知识库暂时不可用，本条回答未引用文档
            </div>
            <div v-else-if="m.retrieval === 'keyword'" class="retrieval-hint">
              本次为关键词检索结果，精准度可能下降
            </div>
          </div>
          <span v-if="m.role === 'user'" class="avatar" aria-hidden="true">我</span>
        </div>

        <div v-if="chatLoading" class="msg coach">
          <span class="avatar" aria-hidden="true">助</span>
          <div class="bubble typing" aria-label="正在回复"><i></i><i></i><i></i></div>
        </div>
      </div>

      <form class="ask" @submit.prevent="send">
        <label class="sr-only" for="ask-input">提问</label>
        <input
          id="ask-input"
          v-model="question"
          type="text"
          placeholder="输入你的健康问题…"
          :disabled="chatLoading"
        />
        <button type="submit" :disabled="!question.trim() || chatLoading" aria-label="发送">
          <span aria-hidden="true">↑</span>
        </button>
      </form>
      <p class="chat-disclaimer">建议仅供日常参考，身体不适请及时就医。</p>
    </section>

    <div v-if="mobilePlanOpen" class="plan-backdrop" @click="mobilePlanOpen = false"></div>
    <aside class="plan-sidebar" :class="{ open: mobilePlanOpen }" :aria-modal="mobilePlanOpen ? 'true' : undefined" :role="mobilePlanOpen ? 'dialog' : undefined" aria-label="我的方案" @keydown.esc="mobilePlanOpen = false">
      <div class="sidebar-heading"><div><h2>我的方案</h2><p>结合健康档案安排饮食和运动</p></div><button ref="sidebarClose" class="sidebar-close" type="button" aria-label="关闭方案" @click="mobilePlanOpen = false">×</button></div>

    <section id="compose" class="panel" aria-labelledby="compose-title">
      <header class="panel-head"><h2 id="compose-title">生成方案</h2></header>
      <div class="type-switch" role="tablist" aria-label="方案类型">
        <button v-for="tab in tabs" :key="tab.value" type="button" role="tab" class="type-tab" :class="{ on: type === tab.value }" :aria-selected="type === tab.value" @click="switchType(tab.value)">{{ tab.label }}</button>
      </div>
      <div class="composer">
        <textarea v-model="remark" rows="3" maxlength="80" aria-label="补充要求" placeholder="补充要求（可选），例如不吃辣、每周练四次"></textarea>
        <div class="composer-foot">
          <div class="tag-row"><button v-for="tag in quickTags" :key="tag" type="button" class="tag" :class="{ on: hasTag(tag) }" :aria-pressed="hasTag(tag)" @click="toggleTag(tag)">{{ tag }}</button></div>
          <button class="generate" type="button" :disabled="loading" @click="generate">{{ loading ? '生成中…' : '生成方案' }}</button>
        </div>
      </div>
    </section>

    <section id="plan" class="panel" aria-labelledby="plan-title">
      <header class="panel-head">
        <h2 id="plan-title">最近的{{ typeLabel }}方案</h2>
        <div class="head-tools">
          <button class="text-control" type="button" @click="openHistory">历史</button>
          <button class="text-control" type="button" @click="loadLatest">刷新</button>
        </div>
      </header>

      <div v-if="!plan" class="plan-empty" role="status">
        <p>还没有{{ typeLabel }}方案。可以按上面的要求生成一份。</p>
      </div>

      <div v-else class="plan-summary">
        <time class="panel-time">{{ formatTime(plan.createTime) }}</time>
        <h3>{{ parsed.title || typeLabel + '方案' }}</h3>
        <p v-if="parsed.profile">{{ parsed.profile }}</p>
        <div v-if="parsed.macros.length" class="summary-macros"><span v-for="m in parsed.macros.slice(0, 2)" :key="m.label">{{ m.label }} {{ m.value }}</span></div>
        <button class="summary-open" type="button" @click="openPlan(plan)">查看完整方案 <span aria-hidden="true">→</span></button>
        <button v-if="plan.id" class="summary-adopt" type="button" :disabled="adopting || isAdopted(plan)" @click="adoptPlanItem(plan)">{{ isAdopted(plan) ? '今日已采纳' : '采纳到今日记录' }}</button>
      </div>
    </section>
    </aside>

    <el-dialog v-model="planVisible" :title="typeLabel + '方案详情'" width="min(760px, calc(100vw - 32px))" class="plan-dialog" append-to-body>
      <article v-if="detailPlan" class="sheet">
        <h3 class="sheet-title">{{ detailParsed.title || typeLabel + '方案' }}</h3>
        <p v-if="detailParsed.profile" class="sheet-profile">
          <span>{{ detailParsed.profile }}</span>
        </p>

        <div v-if="detailParsed.macros.length" class="macro-row">
          <div v-for="m in detailParsed.macros" :key="m.label" class="macro">
            <span>{{ m.label }}</span>
            <strong>{{ m.value }}</strong>
          </div>
        </div>

        <div class="plan-body">
          <template v-for="(p, i) in detailParsed.parts" :key="i">
            <div v-if="p.type === 'meal'" class="meal">
              <div class="meal-main">
                <span class="meal-name">{{ p.label }}</span>
                <p class="meal-items">{{ p.items.join(' · ') }}</p>
              </div>
              <span class="meal-meta">{{ p.meta }}</span>
            </div>

            <div v-else-if="p.type === 'day'" class="day-row">
              <span class="day-chip">{{ p.day }}</span>
              <p>{{ p.text }}</p>
            </div>

            <div v-else-if="p.type === 'section'" class="note-block">
              <h4 v-if="p.title">{{ p.title }}</h4>
              <div v-if="p.title.includes('参考依据')" class="source-list">
                <span v-for="(item, j) in p.items" :key="j">{{ item }}</span>
              </div>
              <ul v-else-if="p.items.length" class="note-list">
                <li v-for="(item, j) in p.items" :key="j">{{ item }}</li>
              </ul>
            </div>

            <p v-else class="plain">{{ p.text }}</p>
          </template>
        </div>
      </article>
      <template #footer>
        <el-button @click="planVisible = false">关闭</el-button>
        <el-button
          type="primary"
          :disabled="adopting || !detailPlan || !detailPlan.id || isAdopted(detailPlan)"
          @click="adoptPlanItem(detailPlan)"
        >
          {{ isAdopted(detailPlan) ? '今日已采纳' : '采纳到今日记录' }}
        </el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="historyVisible"
      :title="'历史' + typeLabel + '方案'"
      width="min(640px, calc(100vw - 32px))"
      append-to-body
    >
      <div v-loading="historyLoading" class="history-list">
        <button
          v-for="item in historyList"
          :key="item.id"
          class="history-row"
          type="button"
          @click="openPlan(item)"
        >
          <span class="history-main">
            <strong>{{ planTitle(item) }}</strong>
            <time>{{ formatTime(item.createTime) }}</time>
          </span>
          <span v-if="isAdopted(item)" class="history-adopted">今日已采纳</span>
          <span class="history-go" aria-hidden="true">→</span>
        </button>
        <p v-if="!historyLoading && !historyList.length" class="history-empty">还没有历史方案。</p>
      </div>
      <el-pagination
        v-if="historyTotal > historyPageSize"
        v-model:current-page="historyPage"
        background
        layout="prev, pager, next"
        :total="historyTotal"
        :page-size="historyPageSize"
        class="history-pager"
        @current-change="loadHistory"
      />
      <template #footer>
        <el-button @click="historyVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, nextTick, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { generatePlan, getLatestPlan, planHistory, chatAsync, chatTask, adoptPlan } from '../api/ai'

const router = useRouter()

const tabs = [
  { value: 'diet', label: '饮食方案' },
  { value: 'sport', label: '运动方案' }
]
const quickTags = ['不吃辣', '每周练 4 次', '素食', '少油少盐']
const suggestions = [
  '尿酸偏高，平时怎么吃？',
  '膝盖有旧伤，还能跑步吗？',
  '减脂期晚餐怎么搭配？'
]

const type = ref('diet')
const typeLabel = computed(() => (type.value === 'diet' ? '饮食' : '运动'))
const remark = ref('')
const plan = ref(null)
const detailPlan = ref(null)
const loading = ref(false)
const adopting = ref(false)
// 本次会话内已采纳的方案 ID，配合后端 adoptedToday 决定按钮状态
const adoptedIds = ref([])
const planVisible = ref(false)
const historyVisible = ref(false)
const historyLoading = ref(false)
const historyList = ref([])
const historyTotal = ref(0)
const historyPage = ref(1)
const historyPageSize = 10
const mobilePlanOpen = ref(false)
const mobilePlanTrigger = ref(null)
const sidebarClose = ref(null)

const messages = ref([])
const question = ref('')
const chatLoading = ref(false)
const chatBody = ref(null)
const conversationId = ref('')
const newSession = ref(true)

watch(mobilePlanOpen, async (open) => {
  await nextTick()
  if (open) sidebarClose.value?.focus()
  else mobilePlanTrigger.value?.focus()
})

const hasTag = (tag) => remark.value.includes(tag)

const toggleTag = (tag) => {
  if (hasTag(tag)) {
    remark.value = remark.value
      .replace(tag, '')
      .replace(/^[、，,\s]+/, '')
      .replace(/[、，,\s]+$/, '')
  } else {
    remark.value = remark.value ? `${remark.value}、${tag}` : tag
  }
}

import { formatTime } from '../utils/format'

const loadLatest = async () => {
  try {
    const res = await getLatestPlan(type.value)
    plan.value = res.data || null
  } catch (e) {
    plan.value = null
  }
}

const isAdopted = (item) =>
  !!(item && (item.adoptedToday || adoptedIds.value.includes(item.id)))

const adoptPlanItem = async (item) => {
  if (!item || !item.id || adopting.value) return
  const target = type.value === 'diet' ? '饮食' : '运动'
  try {
    await ElMessageBox.confirm(
      `把这份方案写入今天的${target}记录？同一方案每天只能采纳一次。`,
      '采纳方案',
      { type: 'warning', confirmButtonText: '采纳', cancelButtonText: '取消' }
    )
  } catch (e) {
    return
  }
  adopting.value = true
  try {
    const res = await adoptPlan(item.id)
    const data = res.data || {}
    // 休息日没有写入记录，不算已采纳，与后端标记逻辑保持一致
    if (Number(data.added) > 0) {
      adoptedIds.value = [...adoptedIds.value, item.id]
    }
    ElMessage.success(data.message || '已采纳')
  } catch (e) {
    ElMessage.error(e.message || '采纳失败')
  } finally {
    adopting.value = false
  }
}

const switchType = (value) => {
  if (type.value === value) return
  type.value = value
  plan.value = null
  detailPlan.value = null
  planVisible.value = false
  historyVisible.value = false
  loadLatest()
}

const generate = async () => {
  loading.value = true
  try {
    const res = await generatePlan(type.value, { remark: remark.value })
    if (res.data && res.data.answer) {
      plan.value = {
        id: res.data.planId,
        content: res.data.answer,
        plan: res.data.plan || null,
        createTime: res.data.createTime || formatTime(new Date().toISOString())
      }
      ElMessage.success('计划已生成')
      openPlan(plan.value)
    } else {
      await loadLatest()
      if (plan.value) openPlan(plan.value)
    }
  } catch (e) {
    ElMessage.error(e.message || '生成失败，请稍后再试')
  } finally {
    loading.value = false
  }
}

/** 把后端返回的多行文本切成结构化区块，便于排版而不是直接贴一段文字 */
/** 旧方案（没有结构化 display）的兜底解析；新方案的区块由后端 plan.display 直接给出 */
const parsePlan = (raw) => {
  const result = { title: '', profile: '', macros: [], parts: [] }
  if (!raw) return result

  const lines = String(raw).split('\n')
  let part = null

  lines.forEach((line, index) => {
    const text = line.trim()
    if (!text) return

    if (index === 0) {
      result.title = text
      return
    }
    if (!result.profile && text.startsWith('你的健康档案')) {
      result.profile = text
      return
    }
    if (text.startsWith('每日目标：')) {
      text
        .replace('每日目标：', '')
        .split('｜')
        .map((seg) => seg.trim())
        .forEach((seg) => {
          const cal = seg.match(/([\d,]+)\s*kcal/)
          if (cal) {
            result.macros.push({ label: '热量', value: `${cal[1]} kcal` })
            return
          }
          const macro = seg.match(/^(蛋白质|脂肪|碳水)\s*(\d+)\s*g$/)
          if (macro) {
            result.macros.push({ label: macro[1], value: `${macro[2]} g` })
          }
        })
      return
    }

    const meal = text.match(/^(早餐|午餐|晚餐|加餐)（约\s*(\d+)%，约\s*([\d,]+)\s*kcal）/)
    if (meal) {
      part = {
        type: 'meal',
        label: meal[1],
        meta: `约 ${meal[2]}% · ${meal[3]} kcal`,
        items: []
      }
      result.parts.push(part)
      return
    }

    const day = text.match(/^(周[一二三四五六日])\s+(.+)$/)
    if (day) {
      result.parts.push({ type: 'day', day: day[1], text: day[2] })
      part = null
      return
    }

    if (
      /^(执行要点：|针对你的忌口\/健康状况：|需要特别注意：)$/.test(text) ||
      text.startsWith('每周安排')
    ) {
      part = { type: 'section', title: text, items: [] }
      result.parts.push(part)
      return
    }

    if (text.startsWith('- ')) {
      const item = text.slice(2)
      if (part && (part.type === 'meal' || part.type === 'section')) {
        part.items.push(item)
      } else {
        part = { type: 'section', title: '', items: [item] }
        result.parts.push(part)
      }
      return
    }

    if (part && part.type === 'meal') {
      part.items.push(text)
      return
    }
    result.parts.push({ type: 'text', text })
  })

  return result
}

// 新方案优先用后端返回的结构化方案（plan 或数据库里的 planJson），前端不再重复解析格式
const structOf = (item) => {
  if (!item) return null
  if (item.plan) return item.plan
  if (item.planJson) {
    try {
      return JSON.parse(item.planJson)
    } catch (e) {
      return null
    }
  }
  return null
}

const parsedOf = (item) => {
  const struct = structOf(item)
  if (struct && struct.display) return struct.display
  return parsePlan(item && item.content)
}

const parsed = computed(() => parsedOf(plan.value))
const detailParsed = computed(() => parsedOf(detailPlan.value))

// 历史列表只展示标题与时间，点击后再看完整内容
const planTitle = (item) => {
  const display = (structOf(item) || {}).display
  if (display && display.title) return display.title
  const first = String((item && item.content) || '')
    .split('\n')
    .find((line) => line.trim())
  return first ? first.trim() : '未命名方案'
}

const openPlan = (item) => {
  if (!item) return
  detailPlan.value = item
  planVisible.value = true
}

const loadHistory = async () => {
  historyLoading.value = true
  try {
    const res = await planHistory(type.value, {
      pageNum: historyPage.value,
      pageSize: historyPageSize
    })
    const data = res.data || {}
    historyList.value = data.records || []
    historyTotal.value = data.total || 0
  } catch (e) {
    ElMessage.error(e.message || '加载历史方案失败')
  } finally {
    historyLoading.value = false
  }
}

const openHistory = () => {
  historyVisible.value = true
  historyPage.value = 1
  loadHistory()
}

const scrollChat = () =>
  nextTick(() => {
    if (chatBody.value) {
      chatBody.value.scrollTop = chatBody.value.scrollHeight
    }
  })

const ask = (text) => {
  question.value = text
  send()
}

// 异步问答轮询：1 秒一次，最多约 2 分钟，避免长请求一直占着连接
const POLL_INTERVAL = 1000
const POLL_MAX_TIMES = 120

const wait = (ms) => new Promise((resolve) => setTimeout(resolve, ms))

const pollChatTask = async (taskId) => {
  for (let i = 0; i < POLL_MAX_TIMES; i += 1) {
    await wait(POLL_INTERVAL)
    const res = await chatTask(taskId)
    const data = res.data || {}
    if (data.status === 'DONE') return data.result || {}
    if (data.status === 'FAILED') throw new Error(data.error || 'AI服务暂时不可用')
  }
  throw new Error('AI回复超时，请稍后再试')
}

const send = async () => {
  const q = question.value.trim()
  if (!q || chatLoading.value) return
  messages.value.push({ role: 'user', text: q })
  question.value = ''
  chatLoading.value = true
  scrollChat()
  try {
    const res = await chatAsync(q, { newSession: newSession.value, conversationId: conversationId.value })
    const submitted = res.data || {}
    let data
    if (submitted.async && submitted.taskId) {
      data = await pollChatTask(submitted.taskId)
    } else {
      // RabbitMQ 不可用时后端降级同步执行，直接取本次结果
      if (submitted.status === 'FAILED') {
        throw new Error(submitted.error || 'AI服务暂时不可用')
      }
      data = submitted.result || {}
    }
    if (data.conversationId) {
      conversationId.value = data.conversationId
      newSession.value = false
    }
    messages.value.push({
      role: 'coach',
      text: data.answer || 'AI暂时没有找到合适的建议。',
      sources: data.sources || [],
      retrieval: data.retrieval || ''
    })
  } catch (e) {
    messages.value.push({
      role: 'coach',
      text: e.message || '网络不太顺畅，请稍后再问一次。'
    })
  } finally {
    chatLoading.value = false
    scrollChat()
  }
}

const clearChat = () => {
  messages.value = []
  question.value = ''
  conversationId.value = ''
  newSession.value = true
}

onMounted(loadLatest)
</script>

<style scoped>
.ai-page {
  position: relative;
  max-width: 900px;
  margin: 0 auto;
  padding: 10px 0 48px;
  color: var(--ink);
  font-family: "PingFang SC", "HarmonyOS Sans SC", "Microsoft YaHei", "Helvetica Neue", Arial,
    sans-serif;
}

.ai-page::before {
  content: "";
  position: absolute;
  top: -70px;
  left: -40px;
  right: -40px;
  height: 440px;
  pointer-events: none;
  z-index: 0;
  background:
    radial-gradient(42% 58% at 16% 10%, rgba(200, 241, 105, 0.36), transparent 72%),
    radial-gradient(38% 52% at 84% 2%, rgba(111, 154, 125, 0.28), transparent 70%),
    radial-gradient(40% 55% at 55% 46%, rgba(217, 240, 203, 0.5), transparent 76%);
  filter: blur(16px);
}

.ai-page > * {
  position: relative;
  z-index: 1;
}

/* 页头 */
.hero {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 16px 6px 24px;
  animation: rise 0.5s ease both;
}

.hero-icon {
  flex-shrink: 0;
  width: 48px;
  height: 48px;
  display: grid;
  place-items: center;
  border-radius: 16px;
  border: 1px solid rgba(255, 255, 255, 0.9);
  background: linear-gradient(145deg, #f6fce9, #c8f169);
  box-shadow: 0 12px 26px -12px rgba(58, 125, 92, 0.55), inset 0 1px 0 #fff;
  font-size: 23px;
}

.hero h1 {
  font-size: 34px;
  font-weight: 700;
  line-height: 1.1;
  letter-spacing: -0.035em;
  background: linear-gradient(110deg, #14352a 15%, #2f6b4f 65%, #5f8f6b);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

.hero p {
  margin-top: 5px;
  color: var(--muted);
  font-size: 12.5px;
}

/* 面板 */
.panel {
  position: relative;
  margin-top: 16px;
  padding: 20px 22px;
  border-radius: 22px;
  border: 1px solid rgba(255, 255, 255, 0.92);
  background: linear-gradient(145deg, rgba(255, 255, 255, 0.8), rgba(255, 255, 255, 0.56));
  box-shadow: 0 26px 60px -34px rgba(20, 53, 42, 0.4), 0 2px 8px rgba(20, 53, 42, 0.05);
  backdrop-filter: blur(20px) saturate(1.15);
  -webkit-backdrop-filter: blur(20px) saturate(1.15);
  animation: rise 0.5s ease both;
}

#compose {
  animation-delay: 0.05s;
}

#chat {
  animation-delay: 0.11s;
}

#plan {
  animation-delay: 0.17s;
}

.panel-head {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 16px;
}

.panel-icon {
  flex-shrink: 0;
  width: 34px;
  height: 34px;
  display: grid;
  place-items: center;
  border-radius: 11px;
  border: 1px solid rgba(255, 255, 255, 0.95);
  background: linear-gradient(150deg, #f0f9e6, #d7eccb);
  box-shadow: 0 5px 14px -8px rgba(58, 125, 92, 0.6);
  font-size: 16px;
}

.panel-head h2 {
  font-size: 15.5px;
  font-weight: 650;
  letter-spacing: 0.01em;
}

.panel-no {
  padding: 2px 6px;
  border: 1px solid var(--line);
  border-radius: 6px;
  color: var(--muted);
  font-family: "SFMono-Regular", "Cascadia Code", Consolas, Menlo, monospace;
  font-size: 9.5px;
  letter-spacing: 0.12em;
}

.panel-actions {
  margin-left: auto;
  display: flex;
  align-items: center;
  gap: 10px;
}

.panel-time {
  color: var(--muted);
  font-family: "SFMono-Regular", "Cascadia Code", Consolas, Menlo, monospace;
  font-size: 10px;
}

.ghost {
  padding: 6px 11px;
  border: 1px solid var(--line);
  border-radius: 9px;
  background: rgba(255, 255, 255, 0.5);
  color: var(--soft);
  font-family: inherit;
  font-size: 11px;
  cursor: pointer;
  transition: background 0.18s ease, color 0.18s ease, border-color 0.18s ease,
    transform 0.18s ease;
}

.ghost:hover {
  background: #fff;
  border-color: rgba(31, 92, 69, 0.26);
  color: var(--pine-2);
  transform: translateY(-1px);
}

.ghost.adopt {
  border-color: transparent;
  background: var(--pine);
  color: #fff;
}

.ghost.adopt:hover {
  background: var(--pine-2);
  color: #fff;
}

.ghost:disabled {
  opacity: 0.6;
  cursor: default;
  transform: none;
}

/* 类型切换 */
.type-switch {
  margin-left: auto;
  display: inline-flex;
  gap: 2px;
  padding: 3px;
  border-radius: 999px;
  background: rgba(31, 92, 69, 0.08);
}

.type-tab {
  padding: 6px 14px;
  border: none;
  border-radius: 999px;
  background: transparent;
  color: var(--muted);
  font-family: inherit;
  font-size: 12px;
  cursor: pointer;
  transition: background 0.2s ease, color 0.2s ease, box-shadow 0.2s ease;
}

.type-tab:hover {
  color: var(--pine-2);
}

.type-tab.on {
  background: #fff;
  color: var(--pine);
  font-weight: 600;
  box-shadow: 0 2px 8px rgba(20, 53, 42, 0.12);
}

/* 生成 */
.composer textarea {
  display: block;
  width: 100%;
  min-height: 84px;
  padding: 13px 15px;
  border: 1px solid var(--line);
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.58);
  resize: none;
  outline: none;
  color: var(--ink);
  font-family: inherit;
  font-size: 13.5px;
  line-height: 1.75;
  transition: background 0.2s ease, border-color 0.2s ease, box-shadow 0.2s ease;
}

.composer textarea::placeholder {
  color: #9aa99d;
}

.composer textarea:focus {
  background: #fff;
  border-color: rgba(58, 125, 92, 0.4);
  box-shadow: 0 0 0 4px rgba(200, 241, 105, 0.25);
}

.composer-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  margin-top: 12px;
}

.tag-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.tag {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 11px;
  border: 1px solid var(--line);
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.55);
  color: var(--soft);
  font-family: inherit;
  font-size: 11.5px;
  cursor: pointer;
  transition: background 0.18s ease, border-color 0.18s ease, color 0.18s ease,
    transform 0.18s ease, box-shadow 0.18s ease;
}

.tag:hover {
  border-color: rgba(58, 125, 92, 0.35);
  color: var(--pine-2);
  transform: translateY(-1px);
}

.tag.on {
  border-color: rgba(58, 125, 92, 0.3);
  background: linear-gradient(135deg, rgba(200, 241, 105, 0.5), rgba(233, 244, 228, 0.9));
  color: var(--pine);
  font-weight: 600;
  box-shadow: 0 4px 12px -6px rgba(58, 125, 92, 0.45);
}

.tag-emoji {
  font-size: 12px;
  line-height: 1;
}

.generate {
  flex-shrink: 0;
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 11px 20px;
  border: none;
  border-radius: 12px;
  background: linear-gradient(135deg, #2f6b4f, #14352a);
  color: #f7fcf3;
  font-family: inherit;
  font-size: 12.5px;
  font-weight: 600;
  letter-spacing: 0.02em;
  cursor: pointer;
  box-shadow: 0 14px 26px -12px rgba(20, 53, 42, 0.65),
    inset 0 1px 0 rgba(255, 255, 255, 0.16);
  transition: transform 0.18s ease, box-shadow 0.18s ease, opacity 0.18s ease;
}

.generate:hover:not(:disabled) {
  transform: translateY(-1px);
  box-shadow: 0 18px 32px -14px rgba(20, 53, 42, 0.7);
}

.generate:active:not(:disabled) {
  transform: translateY(0) scale(0.99);
}

.generate:disabled {
  opacity: 0.55;
  cursor: default;
}

/* 问答 */
.chat-body {
  display: flex;
  flex-direction: column;
  gap: 14px;
  max-height: 380px;
  overflow-y: auto;
  padding: 2px 4px 2px 0;
  scrollbar-width: thin;
  scrollbar-color: rgba(31, 92, 69, 0.24) transparent;
}

.chat-body::-webkit-scrollbar {
  width: 6px;
}

.chat-body::-webkit-scrollbar-thumb {
  border-radius: 3px;
  background: rgba(31, 92, 69, 0.22);
}

.suggest-list {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.suggest {
  padding: 8px 13px;
  border: 1px solid var(--line);
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.55);
  color: var(--soft);
  font-family: inherit;
  font-size: 11.5px;
  cursor: pointer;
  transition: background 0.18s ease, border-color 0.18s ease, color 0.18s ease,
    transform 0.18s ease;
}

.suggest:hover {
  border-color: rgba(58, 125, 92, 0.32);
  background: #fff;
  color: var(--pine-2);
  transform: translateY(-1px);
}

.msg {
  display: flex;
  align-items: flex-end;
  gap: 8px;
  animation: pop 0.25s ease both;
}

.msg.user {
  justify-content: flex-end;
}

.avatar {
  flex-shrink: 0;
  width: 28px;
  height: 28px;
  display: grid;
  place-items: center;
  border-radius: 10px;
  border: 1px solid rgba(255, 255, 255, 0.95);
  background: linear-gradient(150deg, #f1f9e8, #d9ecca);
  box-shadow: 0 4px 10px -5px rgba(20, 53, 42, 0.45);
  font-size: 14px;
}

.msg.user .avatar {
  background: linear-gradient(150deg, #fdf4e6, #f3dfc4);
}

.msg-wrap {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 5px;
  max-width: min(78%, 580px);
}

.msg.user .msg-wrap {
  align-items: flex-end;
}

.bubble {
  padding: 10px 14px;
  border-radius: 16px;
  font-size: 12.5px;
  line-height: 1.75;
  white-space: pre-wrap;
  word-break: break-word;
}

.msg.coach .bubble {
  border: 1px solid rgba(31, 92, 69, 0.1);
  border-bottom-left-radius: 6px;
  background: rgba(255, 255, 255, 0.84);
  color: #34463b;
  box-shadow: 0 8px 18px -14px rgba(20, 53, 42, 0.4);
}

.msg.user .bubble {
  border-bottom-right-radius: 6px;
  background: linear-gradient(135deg, #2f6b4f, #1f5c45);
  color: #f4fbf0;
  box-shadow: 0 12px 22px -14px rgba(20, 53, 42, 0.75);
}

.retrieval-hint {
  margin-top: 6px;
  font-size: 11px;
  color: #9a8b6f;
}

.sources {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.sources span {
  padding: 3px 8px;
  border-radius: 999px;
  background: rgba(233, 244, 228, 0.8);
  color: #6c7d70;
  font-size: 10px;
}

.typing {
  display: inline-flex;
  gap: 4px;
  padding: 13px 16px;
  border: 1px solid rgba(31, 92, 69, 0.1);
  border-radius: 16px 16px 16px 6px;
  background: rgba(255, 255, 255, 0.84);
}

.typing i {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: #8aa58f;
  animation: bounce 1.2s infinite ease-in-out;
}

.typing i:nth-child(2) {
  animation-delay: 0.15s;
}

.typing i:nth-child(3) {
  animation-delay: 0.3s;
}

.ask {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 14px;
}

.ask input {
  flex: 1;
  min-width: 0;
  padding: 11px 16px;
  border: 1px solid var(--line);
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.62);
  outline: none;
  color: var(--ink);
  font-family: inherit;
  font-size: 12.5px;
  transition: background 0.2s ease, border-color 0.2s ease, box-shadow 0.2s ease;
}

.ask input::placeholder {
  color: #9aa99d;
}

.ask input:focus {
  background: #fff;
  border-color: rgba(58, 125, 92, 0.38);
  box-shadow: 0 0 0 4px rgba(200, 241, 105, 0.22);
}

.ask button {
  flex-shrink: 0;
  width: 42px;
  height: 42px;
  display: grid;
  place-items: center;
  border: none;
  border-radius: 14px;
  background: linear-gradient(135deg, #2f6b4f, #14352a);
  color: #eaf8df;
  font-size: 17px;
  cursor: pointer;
  box-shadow: 0 12px 22px -12px rgba(20, 53, 42, 0.7);
  transition: transform 0.18s ease, opacity 0.18s ease;
}

.ask button:hover:not(:disabled) {
  transform: translateY(-1px);
}

.ask button:disabled {
  opacity: 0.4;
  cursor: default;
}

/* 今日方案 */
.plan-empty {
  padding: 38px 20px;
  text-align: center;
  border: 1px dashed rgba(31, 92, 69, 0.18);
  border-radius: 16px;
  background: rgba(255, 255, 255, 0.35);
}

.empty-emoji {
  display: block;
  font-size: 30px;
  line-height: 1;
}

.plan-empty p {
  margin-top: 9px;
  color: var(--muted);
  font-size: 12.5px;
}

.sheet-title {
  font-size: 24px;
  font-weight: 650;
  line-height: 1.35;
  letter-spacing: -0.02em;
}

.sheet-profile {
  display: flex;
  align-items: flex-start;
  gap: 7px;
  margin-top: 8px;
  color: var(--muted);
  font-size: 12px;
  line-height: 1.75;
}

.sheet-profile span:first-child {
  flex-shrink: 0;
  font-size: 13px;
  line-height: 1.6;
}

.macro-row {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(108px, 1fr));
  gap: 8px;
  margin-top: 14px;
}

.macro {
  padding: 10px 12px;
  border: 1px solid rgba(255, 255, 255, 0.95);
  border-radius: 12px;
  background: linear-gradient(150deg, rgba(233, 244, 228, 0.9), rgba(255, 255, 255, 0.55));
  box-shadow: 0 6px 14px -12px rgba(20, 53, 42, 0.4);
}

.macro span {
  display: block;
  color: var(--muted);
  font-size: 10px;
}

.macro strong {
  display: block;
  margin-top: 2px;
  color: var(--pine);
  font-size: 16px;
  font-weight: 650;
  font-variant-numeric: tabular-nums;
}

.plan-body {
  margin-top: 8px;
}

.meal {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 14px;
  margin: 0 -10px;
  padding: 12px 10px;
  border-radius: 12px;
  transition: background 0.18s ease;
}

.meal + .meal,
.meal + .day-row,
.meal + .note-block {
  border-top: 1px solid rgba(31, 92, 69, 0.06);
}

.meal:hover {
  background: rgba(255, 255, 255, 0.5);
}

.meal-main {
  min-width: 0;
}

.meal-name {
  display: inline-block;
  padding: 2px 8px;
  border-radius: 999px;
  background: rgba(200, 241, 105, 0.45);
  color: var(--pine);
  font-size: 11.5px;
  font-weight: 600;
}

.meal-items {
  margin-top: 6px;
  color: var(--soft);
  font-size: 12.5px;
  line-height: 1.7;
}

.meal-meta {
  flex-shrink: 0;
  padding-top: 4px;
  color: var(--muted);
  font-family: "SFMono-Regular", "Cascadia Code", Consolas, Menlo, monospace;
  font-size: 10px;
  white-space: nowrap;
  font-variant-numeric: tabular-nums;
}

.day-row {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  padding: 10px 0;
}

.day-row + .day-row,
.day-row + .note-block {
  border-top: 1px solid rgba(31, 92, 69, 0.06);
}

.day-chip {
  flex-shrink: 0;
  min-width: 44px;
  padding: 3px 8px;
  border-radius: 999px;
  background: rgba(31, 92, 69, 0.08);
  color: var(--pine-2);
  text-align: center;
  font-size: 10.5px;
  font-weight: 600;
}

.day-row p {
  color: var(--soft);
  font-size: 12.5px;
  line-height: 1.7;
}

.note-block {
  margin-top: 16px;
}

.note-block h4 {
  margin-bottom: 8px;
  color: var(--ink);
  font-size: 12.5px;
  font-weight: 650;
}

.note-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.note-list li {
  position: relative;
  padding-left: 22px;
  color: var(--soft);
  font-size: 12.5px;
  line-height: 1.7;
}

.note-list li::before {
  content: "✓";
  position: absolute;
  top: 2px;
  left: 0;
  width: 14px;
  height: 14px;
  display: grid;
  place-items: center;
  border-radius: 50%;
  background: rgba(200, 241, 105, 0.55);
  color: var(--pine);
  font-size: 9px;
}

.source-list {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.source-list span {
  padding: 3px 8px;
  border: 1px solid rgba(31, 92, 69, 0.08);
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.6);
  color: var(--muted);
  font-size: 10px;
}

.plain {
  padding: 8px 0;
  color: var(--soft);
  font-size: 12.5px;
  line-height: 1.75;
}

.sr-only {
  position: absolute;
  width: 1px;
  height: 1px;
  margin: -1px;
  padding: 0;
  overflow: hidden;
  clip: rect(0 0 0 0);
  white-space: nowrap;
  border: 0;
}

button:focus-visible,
input:focus-visible,
textarea:focus-visible {
  outline: 2px solid rgba(31, 92, 69, 0.55);
  outline-offset: 2px;
}

@keyframes rise {
  from {
    opacity: 0;
    transform: translateY(14px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

@keyframes pop {
  from {
    opacity: 0;
    transform: translateY(6px) scale(0.985);
  }
  to {
    opacity: 1;
    transform: translateY(0) scale(1);
  }
}

@keyframes bounce {
  0%,
  80%,
  100% {
    opacity: 0.35;
    transform: translateY(0);
  }
  40% {
    opacity: 1;
    transform: translateY(-3px);
  }
}

/* 方案历史 */
.head-tools {
  display: flex;
  align-items: center;
  gap: 10px;
}

.history-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-height: 120px;
}

.history-row {
  display: flex;
  align-items: center;
  gap: 12px;
  width: 100%;
  padding: 12px 14px;
  border: 1px solid rgba(58, 125, 92, 0.14);
  border-radius: 12px;
  background: rgba(255, 255, 255, 0.72);
  font-family: inherit;
  text-align: left;
  cursor: pointer;
  transition: border-color 0.18s ease, background 0.18s ease;
}

.history-row:hover {
  border-color: rgba(58, 125, 92, 0.32);
  background: #f8faf7;
}

.history-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.history-main strong {
  overflow: hidden;
  font-size: 13px;
  font-weight: 600;
  color: var(--ink);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.history-main time {
  font-size: 11px;
  color: var(--muted);
}

.history-adopted {
  flex-shrink: 0;
  padding: 3px 8px;
  border-radius: 999px;
  font-size: 10.5px;
  color: var(--brand);
  background: rgba(200, 241, 105, 0.34);
}

.history-go {
  flex-shrink: 0;
  color: var(--muted);
}

.history-empty {
  padding: 24px 0;
  text-align: center;
  font-size: 12.5px;
  color: var(--muted);
}

.history-pager {
  margin-top: 14px;
  justify-content: center;
}

@media (prefers-reduced-motion: reduce) {
  .hero,
  .panel,
  .msg,
  .typing i {
    animation: none !important;
  }

  .tag,
  .suggest,
  .ghost,
  .generate,
  .ask button {
    transition: none !important;
  }
}

/* 响应式 */
@media (max-width: 720px) {
  .ai-page {
    padding: 4px 2px 32px;
  }

  .hero {
    padding: 12px 4px 18px;
  }

  .hero h1 {
    font-size: 30px;
  }

  .hero-icon {
    width: 42px;
    height: 42px;
    border-radius: 14px;
    font-size: 20px;
  }

  .panel {
    padding: 16px;
    border-radius: 18px;
  }

  .panel-head {
    flex-wrap: wrap;
  }

  .type-switch {
    width: 100%;
    margin-left: 0;
    margin-top: 2px;
  }

  .type-tab {
    flex: 1;
    justify-content: center;
  }

  .panel-actions {
    margin-left: 0;
    width: 100%;
    justify-content: space-between;
  }

  .composer-foot {
    flex-direction: column;
    align-items: stretch;
    gap: 12px;
  }

  .generate {
    justify-content: center;
    width: 100%;
  }

  .chat-body {
    max-height: 320px;
  }

  .msg-wrap {
    max-width: 82%;
  }

  .macro-row {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .meal {
    gap: 10px;
  }

  .meal-meta {
    font-size: 9.5px;
  }
}

/* 健康计划页使用与首页一致的纸面层次 */
.ai-page {
  --pine: #1c5546;
  --pine-2: #1c5546;
  --lime: #d4a56f;
  --mint: #eaf1ec;
  --ink: #1e2b26;
  --soft: #53635b;
  --muted: #829089;
  --line: #e8ebe6;
  max-width: 1120px;
  padding: 0 0 42px;
}
.ai-page::before { display: none; }
.hero { padding: 0 0 12px; animation: none; }
.hero h1 { color: var(--ink); background: none; font-size: 30px; letter-spacing: -.035em; }
.hero p { margin-top: 8px; font-size: 13px; }
.panel { margin-top: 19px; padding: 24px 26px; border: 1px solid var(--line); border-radius: 14px; background: #fff; box-shadow: none; backdrop-filter: none; -webkit-backdrop-filter: none; animation: none; }
.panel-head { padding-bottom: 16px; border-bottom: 1px solid var(--line); }
.panel-head h2 { font-size: 17px; font-weight: 700; letter-spacing: -.02em; }
.ghost { border-color: var(--line); border-radius: 8px; background: #fff; font-size: 12px; }
.ghost:hover { background: #f6f8f5; transform: none; }
.ghost.adopt { background: var(--brand); }
.type-switch { padding: 3px; border-radius: 8px; background: #f2f5f1; }
.type-tab { border-radius: 6px; font-size: 12px; }
.type-tab.on { box-shadow: none; }
.composer textarea { border-color: var(--line); border-radius: 8px; background: #fff; }
.composer textarea:focus, .ask input:focus { border-color: #90b3a0; box-shadow: 0 0 0 3px rgba(28, 85, 70, .1); }
.tag, .suggest { border-color: var(--line); border-radius: 7px; background: #fff; font-size: 12px; }
.tag:hover, .suggest:hover { transform: none; background: #f7f9f6; }
.tag.on { border-color: #bad2c1; background: var(--mint); box-shadow: none; }
.generate, .ask button { border-radius: 8px; background: var(--brand); box-shadow: none; }
.generate:hover:not(:disabled), .ask button:hover:not(:disabled) { transform: none; background: #174638; box-shadow: none; }
.avatar { border: 0; border-radius: 50%; background: #e6efe8; color: var(--brand); box-shadow: none; font-size: 11px; font-weight: 700; }
.msg.user .avatar { background: #f1e7db; color: #8b673d; }
.bubble { border-radius: 10px; font-size: 13px; }
.msg.coach .bubble { border-color: var(--line); border-bottom-left-radius: 3px; background: #f8faf7; color: var(--ink); box-shadow: none; }
.msg.user .bubble { border-bottom-right-radius: 3px; background: var(--brand); box-shadow: none; }
.sources span { border-radius: 5px; background: #eef3ee; }
.ask input { border-color: var(--line); border-radius: 8px; background: #fff; }
.plan-empty { border-color: var(--line); border-radius: 8px; background: #fbfcfa; }
.macro { border-color: var(--line); border-radius: 8px; background: #f8faf7; box-shadow: none; }
.meal-name { border-radius: 5px; background: var(--mint); }
.sheet-profile { gap: 0; }

@media (max-width: 720px) {
  .ai-page { padding: 0 0 30px; }
  .hero { padding: 0 0 6px; }
  .hero h1 { font-size: 26px; }
  .panel { padding: 19px 16px; border-radius: 12px; }
}

/* 对话优先的工作区 */
.ai-page {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 314px;
  align-items: start;
  gap: 20px;
  max-width: 1320px;
}
.hero { grid-column: 1 / -1; display: flex; justify-content: space-between; align-items: flex-end; padding-bottom: 2px; }
.hero h1 { font-size: 31px; }
.hero p { margin-top: 8px; }
.mobile-plan-trigger { display: none; }

#chat { display: flex; flex-direction: column; min-width: 0; min-height: min(70vh, 740px); margin-top: 0; padding: 0; overflow: hidden; }
#chat .panel-head { flex: none; align-items: flex-start; margin: 0; padding: 22px 26px 19px; }
.chat-heading h2 { font-size: 18px; }
.chat-heading p { margin-top: 6px; color: var(--muted); font-size: 12px; }
#chat .panel-actions { gap: 8px; }
#chat .ghost { white-space: nowrap; }
.chat-body { flex: 1 1 auto; min-height: 0; max-height: none; padding: 24px 28px; gap: 18px; scrollbar-color: #d5e0d6 transparent; }
.suggest-list { width: min(100%, 510px); margin: auto; display: flex; flex-direction: column; align-items: stretch; gap: 9px; }
.suggest-intro { margin-bottom: 10px; }
.suggest-mark { display: grid; place-items: center; width: 34px; height: 34px; margin-bottom: 18px; border-radius: 9px; background: var(--mint); color: var(--brand); font-size: 19px; font-weight: 600; }
.suggest-intro h3 { color: var(--ink); font-size: 22px; letter-spacing: -.03em; }
.suggest-intro p { margin-top: 7px; color: var(--muted); font-size: 13px; }
.suggest { display: flex; justify-content: space-between; align-items: center; width: 100%; min-height: 47px; padding: 12px 14px; text-align: left; }
.suggest span:last-child { color: #9aac9e; font-size: 16px; }
.msg-wrap { max-width: min(82%, 650px); }
.bubble { font-size: 13.5px; line-height: 1.8; }
.ask { flex: none; margin: 0 26px; padding-top: 17px; border-top: 1px solid var(--line); }
.ask input { min-height: 46px; font-size: 13px; }
.ask button { width: 46px; height: 46px; }
.chat-disclaimer { flex: none; padding: 9px 26px 17px; color: #a0aca3; font-size: 10.5px; }

.plan-sidebar { min-width: 0; display: flex; flex-direction: column; gap: 14px; }
.sidebar-heading { padding: 2px 2px 0; }
.sidebar-heading h2 { color: var(--ink); font-size: 16px; }
.sidebar-heading p { margin-top: 5px; color: var(--muted); font-size: 11.5px; }
.sidebar-close { display: none; }
.plan-sidebar .panel { margin: 0; padding: 20px; }
.plan-sidebar .panel-head { align-items: center; justify-content: space-between; margin-bottom: 14px; padding-bottom: 12px; }
.plan-sidebar .panel-head h2 { font-size: 14px; }
.plan-sidebar .type-switch { width: 100%; margin: 0 0 13px; }
.plan-sidebar .type-tab { flex: 1; }
.plan-sidebar .composer textarea { min-height: 80px; font-size: 12px; line-height: 1.6; }
.plan-sidebar .composer-foot { flex-direction: column; align-items: stretch; gap: 13px; }
.plan-sidebar .tag-row { gap: 6px; }
.plan-sidebar .tag { padding: 6px 9px; font-size: 11px; }
.plan-sidebar .generate { justify-content: center; width: 100%; }
.text-control { padding: 4px 0; border: 0; background: transparent; color: var(--brand); font-family: inherit; font-size: 11px; cursor: pointer; }
.text-control:hover { text-decoration: underline; }
.plan-sidebar .plan-empty { padding: 24px 15px; text-align: left; }
.plan-sidebar .plan-empty p { margin: 0; line-height: 1.7; }
.plan-summary .panel-time { display: block; font-family: inherit; font-size: 11px; }
.plan-summary h3 { margin-top: 10px; color: var(--ink); font-size: 15px; line-height: 1.5; }
.plan-summary p { display: -webkit-box; overflow: hidden; margin-top: 8px; color: var(--muted); font-size: 11.5px; line-height: 1.65; -webkit-line-clamp: 3; -webkit-box-orient: vertical; }
.summary-macros { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 12px; }
.summary-macros span { padding: 4px 7px; border-radius: 5px; background: #f2f6f1; color: var(--ink-soft); font-size: 10.5px; }
.summary-open, .summary-adopt { display: flex; justify-content: space-between; align-items: center; width: 100%; margin-top: 16px; padding: 10px 12px; border: 1px solid #c9dbce; border-radius: 8px; background: #f8faf7; color: var(--brand); font-family: inherit; font-size: 12px; font-weight: 600; cursor: pointer; }
.summary-open:hover { background: var(--mint); }
.summary-adopt { justify-content: center; margin-top: 8px; border-color: var(--line); background: #fff; color: var(--ink-soft); }
.summary-adopt:disabled { opacity: .6; cursor: default; }
.summary-adopt:not(:disabled):hover { border-color: #cad9cd; background: #f8faf7; }
.plan-backdrop { display: none; }

:global(.plan-dialog) { --pine: #1c5546; --pine-2: #1c5546; --soft: #53635b; --muted: #829089; --ink: #1e2b26; --line: #e8ebe6; }
:global(.plan-dialog .el-dialog__body) { max-height: min(72vh, 760px); overflow-y: auto; }
.sheet { padding: 4px 2px 12px; }
.sheet-title { font-size: 21px; }
.source-list span { border-radius: 5px; }
.day-chip { border-radius: 5px; }
.note-list li::before { background: var(--mint); }

@media (max-width: 1100px) {
  .ai-page { display: block; }
  .hero { padding-bottom: 20px; }
  .mobile-plan-trigger { display: inline-flex; align-items: center; justify-content: center; padding: 9px 13px; border: 1px solid var(--line); border-radius: 8px; background: #fff; color: var(--brand); font-family: inherit; font-size: 12px; font-weight: 600; cursor: pointer; }
  #chat { min-height: max(530px, calc(100dvh - 205px)); }
  .plan-backdrop { position: fixed; inset: 0; z-index: 80; display: block; background: rgba(19, 38, 29, .32); }
  .plan-sidebar { position: fixed; top: 0; right: 0; bottom: 0; z-index: 81; width: min(100%, 390px); padding: 22px 20px 30px; overflow-y: auto; background: var(--app-bg); box-shadow: -10px 0 30px rgba(20, 40, 30, .12); transform: translateX(100%); visibility: hidden; transition: transform .22s ease, visibility .22s ease; }
  .plan-sidebar.open { transform: translateX(0); visibility: visible; }
  .sidebar-heading { display: flex; align-items: flex-start; justify-content: space-between; margin-bottom: 2px; }
  .sidebar-close { display: grid; place-items: center; width: 30px; height: 30px; padding: 0; border: 1px solid var(--line); border-radius: 7px; background: #fff; color: var(--ink); font-size: 22px; line-height: 1; cursor: pointer; }
}
@media (max-width: 720px) {
  .hero h1 { font-size: 26px; }
  .hero p { max-width: 36ch; line-height: 1.5; }
  #chat { min-height: max(520px, calc(100dvh - 205px)); padding: 0; }
  #chat .panel-head { flex-wrap: wrap; gap: 12px; padding: 18px 17px 15px; }
  #chat .panel-actions { width: auto; margin-left: 0; justify-content: flex-start; }
  .chat-body { padding: 18px 16px; }
  .suggest-intro h3 { font-size: 19px; }
  .suggest { font-size: 11px; }
  .msg-wrap { max-width: 83%; }
  .ask { margin: 0 15px; padding-top: 12px; }
  .chat-disclaimer { padding: 8px 15px 13px; }
  .plan-sidebar .panel { padding: 19px 16px; }
}

/* 单列对话页：方案在需要时打开 */
.ai-page { display: block; max-width: 920px; }
.hero { display: flex; align-items: flex-end; justify-content: space-between; gap: 20px; margin-bottom: 20px; padding-bottom: 0; }
.hero h1 { font-size: 29px; }
.hero p { max-width: 52ch; line-height: 1.6; }
.plan-trigger { display: inline-flex; align-items: center; justify-content: center; gap: 16px; flex: none; min-height: 39px; padding: 0 15px; border: 1px solid var(--line); border-radius: 8px; background: #fff; color: var(--brand); font-family: inherit; font-size: 12px; font-weight: 600; cursor: pointer; }
.plan-trigger:hover { border-color: #bfd3c4; background: #f8faf7; }
#chat { min-height: 460px; }
#chat.has-messages { min-height: max(570px, calc(100dvh - 250px)); }
#chat .panel-head { align-items: center; padding: 16px 24px; }
.conversation-label { color: var(--ink-soft); font-size: 13px !important; font-weight: 600 !important; }
.chat-body { padding: 28px 32px; }
.suggest-list { width: min(100%, 560px); margin: auto; gap: 10px; }
.suggest-intro { margin-bottom: 15px; }
.suggest-intro h3 { font-size: 21px; }
.suggest-intro p { margin-top: 8px; }
.suggest { min-height: 46px; justify-content: flex-start; padding: 12px 14px; color: var(--ink-soft); }
.ask { margin: 0 24px; }
.chat-disclaimer { padding-right: 24px; padding-left: 24px; }

.plan-backdrop { position: fixed; inset: 0; z-index: 80; display: block; background: rgba(19, 38, 29, .3); }
.plan-sidebar { position: fixed; top: 0; right: 0; bottom: 0; z-index: 81; width: min(100%, 420px); padding: 28px 24px 36px; overflow-y: auto; background: var(--app-bg); box-shadow: -10px 0 30px rgba(20, 40, 30, .12); transform: translateX(100%); visibility: hidden; transition: transform .22s ease, visibility .22s ease; }
.plan-sidebar.open { transform: translateX(0); visibility: visible; }
.sidebar-heading { display: flex; align-items: flex-start; justify-content: space-between; margin-bottom: 6px; }
.sidebar-close { display: grid; place-items: center; width: 30px; height: 30px; padding: 0; border: 1px solid var(--line); border-radius: 7px; background: #fff; color: var(--ink); font-size: 22px; line-height: 1; cursor: pointer; }

@media (max-width: 720px) {
  .hero { align-items: flex-start; gap: 12px; margin-bottom: 16px; }
  .hero h1 { font-size: 26px; }
  .hero p { font-size: 12px; }
  .plan-trigger { min-height: 36px; padding: 0 10px; gap: 4px; font-size: 11px; white-space: nowrap; }
  #chat { min-height: 480px; }
  #chat.has-messages { min-height: max(535px, calc(100dvh - 238px)); }
  #chat .panel-head { padding: 13px 16px; }
  .chat-body { padding: 18px 16px; }
  .suggest-intro h3 { font-size: 19px; }
  .plan-sidebar { padding: 20px 16px 30px; }
}
</style>
