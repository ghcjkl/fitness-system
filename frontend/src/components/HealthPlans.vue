<template>
    <div v-if="open" class="plan-backdrop" @click="emit('close')"></div>
    <aside class="plan-sidebar" :class="{ open: open }" :aria-modal="open ? 'true' : undefined" :role="open ? 'dialog' : undefined" aria-label="我的方案" @keydown.esc="emit('close')">
      <div class="sidebar-heading"><div><h2>我的方案</h2><p>结合健康档案安排饮食和运动</p></div><button ref="sidebarClose" class="sidebar-close" type="button" aria-label="关闭方案" @click="emit('close')">×</button></div>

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
        <div class="summary-meta">
          <time class="panel-time">{{ formatTime(plan.createTime) }}</time>
          <span
            v-if="engineLabel(plan.engine)"
            class="engine-badge"
            :title="engineHint(plan.engine)"
          >{{ engineLabel(plan.engine) }}</span>
        </div>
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
          <span
            v-if="engineLabel(item.engine)"
            class="engine-badge"
            :title="engineHint(item.engine)"
          >{{ engineLabel(item.engine) }}</span>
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
</template>

<script setup>
import { ref, computed, onMounted, onBeforeUnmount, nextTick, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { generatePlan, getLatestPlan, planHistory, adoptPlan } from '../api/ai'
import { formatTime, engineLabel, engineHint } from '../utils/format'
import { parsedOf, planTitle } from '../utils/aiPlanDisplay'

const props = defineProps({ open: Boolean })
const emit = defineEmits(['close'])
const sidebarClose = ref(null)
watch(() => props.open, async open => {
  if (!open) return
  await nextTick()
  sidebarClose.value?.focus()
})

const tabs = [
  { value: 'diet', label: '饮食方案' },
  { value: 'sport', label: '运动方案' }
]
const quickTags = ['不吃辣', '每周练 4 次', '素食', '少油少盐']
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
let tabVersion = 0
let latestRequest = 0
let historyRequest = 0
let disposed = false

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

const loadLatest = async () => {
  const requestedType = type.value
  const request = ++latestRequest
  try {
    const res = await getLatestPlan(requestedType)
    if (request !== latestRequest) return false
    plan.value = res.data || null
    return true
  } catch {
    if (request === latestRequest) plan.value = null
    return false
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
  tabVersion++
  historyRequest++
  type.value = value
  plan.value = null
  detailPlan.value = null
  planVisible.value = false
  historyVisible.value = false
  loadLatest()
}

const generate = async () => {
  if (loading.value) return
  const requestedType = type.value
  const version = tabVersion
  loading.value = true
  try {
    const res = await generatePlan(requestedType, { remark: remark.value })
    if (disposed) return
    if (version !== tabVersion) {
      // 切走又切回时刷新已保存的方案，不自动打开详情。
      if (type.value === requestedType) await loadLatest()
      return
    }
    if (res.data && res.data.answer) {
      latestRequest++
      plan.value = {
        id: res.data.planId,
        content: res.data.answer,
        plan: res.data.plan || null,
        engine: res.data.engine || '',
        createTime: res.data.createTime || formatTime(new Date().toISOString())
      }
      ElMessage.success('计划已生成')
      if (props.open) openPlan(plan.value)
    } else {
      const applied = await loadLatest()
      if (applied && version === tabVersion && props.open && plan.value) openPlan(plan.value)
    }
  } catch (e) {
    if (version === tabVersion) ElMessage.error(e.message || '生成失败，请稍后再试')
  } finally {
    loading.value = false
  }
}

const parsed = computed(() => parsedOf(plan.value))
const detailParsed = computed(() => parsedOf(detailPlan.value))

const openPlan = (item) => {
  if (!item) return
  detailPlan.value = item
  planVisible.value = true
}

const loadHistory = async () => {
  const request = ++historyRequest
  historyLoading.value = true
  historyList.value = []
  try {
    const res = await planHistory(type.value, {
      pageNum: historyPage.value,
      pageSize: historyPageSize
    })
    if (request !== historyRequest || !historyVisible.value) return
    const data = res.data || {}
    historyList.value = data.records || []
    historyTotal.value = data.total || 0
  } catch (e) {
    if (request === historyRequest && historyVisible.value) {
      ElMessage.error(e.message || '加载历史方案失败')
    }
  } finally {
    if (request === historyRequest) historyLoading.value = false
  }
}

const openHistory = () => {
  historyVisible.value = true
  historyPage.value = 1
  historyTotal.value = 0
  loadHistory()
}

onMounted(loadLatest)
onBeforeUnmount(() => {
  disposed = true
  tabVersion++
  latestRequest++
  historyRequest++
})
</script>

<style scoped>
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

#plan {
  animation-delay: 0.17s;
}

.panel-head {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 16px;
}

.panel-head h2 {
  font-size: 15.5px;
  font-weight: 650;
  letter-spacing: 0.01em;
}

.panel-time {
  color: var(--muted);
  font-family: "SFMono-Regular", "Cascadia Code", Consolas, Menlo, monospace;
  font-size: 10px;
}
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
.plan-empty {
  padding: 38px 20px;
  text-align: center;
  border: 1px dashed rgba(31, 92, 69, 0.18);
  border-radius: 16px;
  background: rgba(255, 255, 255, 0.35);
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

.engine-badge {
  flex-shrink: 0;
  padding: 3px 8px;
  border-radius: 999px;
  border: 1px solid rgba(31, 92, 69, 0.12);
  background: rgba(233, 244, 228, 0.7);
  color: #67836f;
  font-size: 10.5px;
  cursor: help;
}

.summary-meta {
  display: flex;
  align-items: center;
  gap: 8px;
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
  .panel {
    animation: none !important;
  }

  .tag,
  .generate {
    transition: none !important;
  }
}
@media (max-width: 720px) {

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

  .composer-foot {
    flex-direction: column;
    align-items: stretch;
    gap: 12px;
  }

  .generate {
    justify-content: center;
    width: 100%;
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
.panel { margin-top: 19px; padding: 24px 26px; border: 1px solid var(--line); border-radius: 14px; background: #fff; box-shadow: none; backdrop-filter: none; -webkit-backdrop-filter: none; animation: none; }
.panel-head { padding-bottom: 16px; border-bottom: 1px solid var(--line); }
.panel-head h2 { font-size: 17px; font-weight: 700; letter-spacing: -.02em; }
.type-switch { padding: 3px; border-radius: 8px; background: #f2f5f1; }
.type-tab { border-radius: 6px; font-size: 12px; }
.type-tab.on { box-shadow: none; }
.composer textarea { border-color: var(--line); border-radius: 8px; background: #fff; }
.composer textarea:focus { border-color: #90b3a0; box-shadow: 0 0 0 3px rgba(28, 85, 70, .1); }
.tag { border-color: var(--line); border-radius: 7px; background: #fff; font-size: 12px; }
.tag:hover { transform: none; background: #f7f9f6; }
.tag.on { border-color: #bad2c1; background: var(--mint); box-shadow: none; }
.generate { border-radius: 8px; background: var(--brand); box-shadow: none; }
.generate:hover:not(:disabled) { transform: none; background: #174638; box-shadow: none; }
.plan-empty { border-color: var(--line); border-radius: 8px; background: #fbfcfa; }
.macro { border-color: var(--line); border-radius: 8px; background: #f8faf7; box-shadow: none; }
.meal-name { border-radius: 5px; background: var(--mint); }
.sheet-profile { gap: 0; }

@media (max-width: 720px) {
  .panel { padding: 19px 16px; border-radius: 12px; }
}
.sidebar-heading h2 { color: var(--ink); font-size: 16px; }
.sidebar-heading p { margin-top: 5px; color: var(--muted); font-size: 11.5px; }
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

:global(.plan-dialog) { --pine: #1c5546; --pine-2: #1c5546; --soft: #53635b; --muted: #829089; --ink: #1e2b26; --line: #e8ebe6; }
:global(.plan-dialog .el-dialog__body) { max-height: min(72vh, 760px); overflow-y: auto; }
.sheet { padding: 4px 2px 12px; }
.sheet-title { font-size: 21px; }
.source-list span { border-radius: 5px; }
.day-chip { border-radius: 5px; }
.note-list li::before { background: var(--mint); }
@media (max-width: 720px) {
  .plan-sidebar .panel { padding: 19px 16px; }
}

.plan-backdrop { position: fixed; inset: 0; z-index: 80; display: block; background: rgba(19, 38, 29, .3); }
.plan-sidebar { gap: 14px; flex-direction: column; display: flex; min-width: 0; position: fixed; top: 0; right: 0; bottom: 0; z-index: 81; width: min(100%, 420px); padding: 28px 24px 36px; overflow-y: auto; background: var(--app-bg); box-shadow: -10px 0 30px rgba(20, 40, 30, .12); transform: translateX(100%); visibility: hidden; transition: transform .22s ease, visibility .22s ease; }
.plan-sidebar.open { transform: translateX(0); visibility: visible; }
.sidebar-heading { padding: 2px 2px 0; display: flex; align-items: flex-start; justify-content: space-between; margin-bottom: 6px; }
.sidebar-close { display: grid; place-items: center; width: 30px; height: 30px; padding: 0; border: 1px solid var(--line); border-radius: 7px; background: #fff; color: var(--ink); font-size: 22px; line-height: 1; cursor: pointer; }

@media (max-width: 720px) {
  .plan-sidebar { padding: 20px 16px 30px; }
}
</style>
