<template>
  <div class="hist-page">
    <section class="hist-hero">
      <div class="hero-copy">
        <span class="hero-badge">健康助手 · 会话归档</span>
        <h2>问答历史</h2>
        <p>按对话查看过去的问题、回答和知识来源。</p>
      </div>
      <div class="hero-stats">
        <div class="stat">
          <strong>{{ total }}</strong>
          <span>段对话</span>
        </div>
      </div>
    </section>

    <section class="hist-card">
      <div class="card-head">
        <div>
          <h3>历史记录</h3>
          <p>点击任意一段对话查看完整的问答过程与引用来源。</p>
        </div>
        <div class="head-actions">
          <template v-if="selecting">
            <el-button
              type="danger"
              size="small"
              :disabled="!selectedIds.length"
              @click="removeSelected"
            >
              删除选中（{{ selectedIds.length }}）
            </el-button>
            <el-button link type="primary" @click="cancelSelect">取消</el-button>
          </template>
          <template v-else>
            <el-button type="danger" plain size="small" @click="startSelect">删除</el-button>
            <el-button v-if="total" link type="danger" @click="clearAll">清空全部</el-button>
            <el-button link type="primary" @click="router.push('/ai')">去提问</el-button>
            <el-button link type="primary" @click="loadPage">刷新</el-button>
          </template>
        </div>
      </div>

      <div v-loading="loading" class="hist-list">
        <article
          v-for="item in records"
          :key="item.sessionId"
          class="hist-item"
        >
          <div class="hist-head">
            <el-checkbox
              v-if="selecting"
              class="hist-check"
              :model-value="selectedIds.includes(item.sessionId)"
              @change="toggleSelect(item.sessionId)"
            />
            <button
              class="hist-toggle"
              type="button"
              @click="selecting ? toggleSelect(item.sessionId) : openDetail(item)"
            >
              <span class="hist-q">
                <em>Q</em>
                <span class="q-text">{{ item.title }}</span>
              </span>
              <span class="hist-meta">
                <span class="hist-count">{{ item.rounds }} 轮</span>
                <span class="hist-time">{{ formatTime(item.updateTime) }}</span>
                <span class="chevron" aria-hidden="true">›</span>
              </span>
            </button>
          </div>
        </article>

        <el-empty
          v-if="!loading && !records.length"
          description="还没有问答记录，去健康助手提问吧"
        />
      </div>

      <el-pagination
        v-if="total > pageSize"
        v-model:current-page="page"
        background
        layout="prev, pager, next"
        :total="total"
        :page-size="pageSize"
        class="hist-pager"
        @current-change="loadPage"
      />
    </section>

    <el-dialog
      v-model="dialogVisible"
      width="720px"
      top="6vh"
      class="chat-dialog"
      :title="current ? current.title : '对话详情'"
    >
      <div v-if="current" class="dlg-meta">
        <span>{{ formatTime(current.createTime) }} 开始</span>
        <span>共 {{ current.rounds }} 轮</span>
      </div>

      <div v-if="current" class="dlg-thread">
        <template v-for="(msg, idx) in current.messages" :key="msg.id || idx">
          <div class="dlg-row user">
            <span class="dlg-badge">我</span>
            <div class="dlg-bubble user">{{ msg.question }}</div>
          </div>
          <div class="dlg-row ai">
            <span class="dlg-badge ai">AI</span>
            <div class="dlg-bubble ai">
              <span
                v-if="engineLabel(msg.engine)"
                class="engine-badge"
                :title="engineHint(msg.engine, msg.quality)"
              >{{ engineLabel(msg.engine) }}</span>
              <p class="dlg-text">{{ msg.answer }}</p>
              <div v-if="sourcesOf(msg).length" class="hist-sources">
                <span class="src-label">知识来源</span>
                <el-tag
                  v-for="s in sourcesOf(msg)"
                  :key="s.id || s.title"
                  size="small"
                  effect="plain"
                >
                  {{ s.title || s }}
                </el-tag>
              </div>
            </div>
          </div>
        </template>
      </div>

      <template #footer>
        <el-button @click="dialogVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { chatHistory, deleteChatSessions, clearChatHistory } from '../api/ai'

const router = useRouter()
const records = ref([])
const total = ref(0)
const page = ref(1)
const pageSize = 10
const loading = ref(false)
const dialogVisible = ref(false)
const current = ref(null)
const selecting = ref(false)
const selectedIds = ref([])

const startSelect = () => {
  selecting.value = true
  selectedIds.value = []
}

const cancelSelect = () => {
  selecting.value = false
  selectedIds.value = []
}

const toggleSelect = (sessionId) => {
  selectedIds.value = selectedIds.value.includes(sessionId)
    ? selectedIds.value.filter((id) => id !== sessionId)
    : [...selectedIds.value, sessionId]
}

const removeSelected = async () => {
  if (!selectedIds.value.length) return
  try {
    await ElMessageBox.confirm(
      `确定删除选中的 ${selectedIds.value.length} 段对话吗？删除后不可恢复。`,
      '批量删除',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
    )
  } catch (e) {
    return
  }
  const removedCount = selectedIds.value.length
  try {
    await deleteChatSessions(selectedIds.value)
    ElMessage.success('已删除')
    dialogVisible.value = false
    current.value = null
    selecting.value = false
    selectedIds.value = []
    if (records.value.length <= removedCount && page.value > 1) {
      page.value -= 1
    }
    await loadPage()
  } catch (e) {
    ElMessage.error(e.message || '删除失败')
  }
}

import { formatTime, engineLabel, engineHint } from '../utils/format'

// 清空全部问答历史：不可恢复，二次确认后再调接口
const clearAll = async () => {
  try {
    await ElMessageBox.confirm(
      `确定清空全部 ${total.value} 段对话吗？清空后不可恢复。`,
      '清空全部',
      { type: 'warning', confirmButtonText: '清空', cancelButtonText: '取消' }
    )
  } catch (e) {
    return
  }
  try {
    await clearChatHistory()
    ElMessage.success('已清空')
    page.value = 1
    await loadPage()
  } catch (e) {
    ElMessage.error(e.message || '清空失败')
  }
}

const sourcesOf = (item) => {
  if (!item.sources) return []
  try {
    const list = JSON.parse(item.sources)
    return Array.isArray(list) ? list : []
  } catch (e) {
    return []
  }
}

const openDetail = (item) => {
  current.value = item
  dialogVisible.value = true
}

const loadPage = async () => {
  loading.value = true
  try {
    const res = await chatHistory({ pageNum: page.value, pageSize })
    const data = res.data || {}
    records.value = data.records || []
    total.value = data.total || 0
    selectedIds.value = []
  } catch (e) {
    ElMessage.error(e.message || '加载问答历史失败')
  } finally {
    loading.value = false
  }
}

onMounted(loadPage)
</script>

<style scoped>
.hist-page {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.hist-hero {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 20px;
  padding: 24px 26px;
  border-radius: 24px;
  border: 1px solid rgba(255, 255, 255, 0.8);
  background:
    radial-gradient(90% 120% at 100% 0%, rgba(200, 241, 105, 0.34), transparent 62%),
    linear-gradient(140deg, rgba(255, 255, 255, 0.94), rgba(244, 250, 238, 0.86));
  box-shadow: 0 18px 42px rgba(20, 53, 42, 0.08);
  backdrop-filter: blur(14px);
}

.hero-badge {
  display: inline-flex;
  padding: 4px 10px;
  border-radius: 999px;
  font-size: 11.5px;
  font-weight: 600;
  letter-spacing: 0.04em;
  color: var(--brand);
  background: rgba(200, 241, 105, 0.34);
}

.hero-copy h2 {
  margin: 10px 0 6px;
  font-size: 24px;
  letter-spacing: -0.02em;
}

.hero-copy p {
  max-width: 640px;
  font-size: 13px;
  line-height: 1.7;
  color: var(--muted);
}

.hero-stats {
  display: flex;
  gap: 10px;
}

.stat {
  min-width: 96px;
  padding: 12px 16px;
  border-radius: 16px;
  text-align: center;
  background: rgba(255, 255, 255, 0.72);
  border: 1px solid rgba(20, 53, 42, 0.06);
}

.stat strong {
  display: block;
  font-size: 22px;
  color: var(--brand);
}

.stat span {
  font-size: 11.5px;
  color: var(--muted);
}

.hist-card {
  padding: 22px 24px;
  border-radius: 22px;
  border: 1px solid rgba(255, 255, 255, 0.85);
  background: rgba(253, 254, 251, 0.82);
  box-shadow: 0 14px 32px rgba(20, 53, 42, 0.06);
  backdrop-filter: blur(12px);
}

.card-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
}

.card-head h3 {
  font-size: 15.5px;
  letter-spacing: -0.01em;
}

.card-head p {
  margin-top: 4px;
  font-size: 12px;
  color: var(--muted);
}

.head-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-shrink: 0;
}

.hist-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  min-height: 120px;
}

.hist-item {
  border-radius: 16px;
  border: 1px solid rgba(58, 125, 92, 0.12);
  background: rgba(255, 255, 255, 0.72);
  overflow: hidden;
  transition: border-color 0.18s ease, box-shadow 0.18s ease;
}

.hist-item:hover,
.hist-item.open {
  border-color: rgba(58, 125, 92, 0.3);
  box-shadow: 0 10px 24px rgba(20, 53, 42, 0.07);
}

.hist-head {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 14px 16px;
}

.hist-check {
  flex-shrink: 0;
  margin-right: 2px;
}

.hist-toggle {
  flex: 1;
  min-width: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 0;
  border: none;
  background: transparent;
  font-family: inherit;
  text-align: left;
  cursor: pointer;
}

.hist-q {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  min-width: 0;
}

.hist-q em {
  flex-shrink: 0;
  display: inline-grid;
  place-items: center;
  width: 22px;
  height: 22px;
  margin-top: 1px;
  border-radius: 7px;
  font-style: normal;
  font-size: 11px;
  font-weight: 700;
  color: var(--brand);
  background: rgba(200, 241, 105, 0.45);
}

.q-text {
  font-size: 13.5px;
  font-weight: 600;
  line-height: 1.55;
  color: #1d3b2d;
  overflow: hidden;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
}

.hist-meta {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  gap: 10px;
  color: var(--muted);
  font-size: 11.5px;
}

.hist-time {
  font-family: "SFMono-Regular", "Cascadia Code", Consolas, Menlo, monospace;
}

.hist-count {
  padding: 2px 8px;
  border-radius: 999px;
  background: rgba(58, 125, 92, 0.08);
  color: var(--brand-2);
}

.chevron {
  display: inline-block;
  font-size: 14px;
  line-height: 1;
  transition: transform 0.18s ease;
}

.chevron.up {
  transform: rotate(180deg);
}

.dlg-meta {
  display: flex;
  gap: 16px;
  margin-bottom: 12px;
  font-size: 12px;
  color: var(--muted);
}

.dlg-thread {
  max-height: 62vh;
  overflow-y: auto;
  padding-right: 6px;
}

.dlg-row {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  margin-bottom: 14px;
}

.dlg-row.user {
  justify-content: flex-end;
}

.dlg-badge {
  flex-shrink: 0;
  display: inline-grid;
  place-items: center;
  width: 26px;
  height: 26px;
  border-radius: 8px;
  font-size: 11px;
  font-weight: 700;
  color: var(--brand);
  background: rgba(200, 241, 105, 0.45);
}

.dlg-badge.ai {
  order: -1;
  color: #fff;
  background: var(--brand);
}

.dlg-row.user .dlg-badge {
  order: 1;
}

.dlg-bubble {
  max-width: 78%;
  padding: 11px 14px;
  border-radius: 12px;
  font-size: 12.5px;
  line-height: 1.75;
  white-space: pre-wrap;
  word-break: break-word;
}

.dlg-bubble.user {
  background: rgba(200, 241, 105, 0.28);
  border: 1px solid rgba(58, 125, 92, 0.12);
  color: #1d3b2d;
}

.dlg-bubble.ai {
  background: #f7faf3;
  border: 1px solid rgba(58, 125, 92, 0.08);
  color: #43554b;
}

.dlg-text {
  margin: 0;
}

.engine-badge {
  display: inline-block;
  margin-bottom: 6px;
  padding: 2px 8px;
  border-radius: 999px;
  border: 1px solid rgba(31, 92, 69, 0.12);
  background: rgba(233, 244, 228, 0.7);
  color: #67836f;
  font-size: 10px;
  cursor: help;
}

.hist-sources {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin-top: 10px;
}

.src-label {
  font-size: 11.5px;
  color: var(--muted);
}

.hist-pager {
  margin-top: 16px;
  justify-content: flex-end;
}

@media (max-width: 720px) {
  .hist-hero {
    flex-direction: column;
    align-items: flex-start;
  }

  .hist-toggle {
    flex-direction: column;
    align-items: flex-start;
    gap: 8px;
  }

  .hist-meta {
    width: 100%;
    justify-content: space-between;
  }

  .dlg-bubble {
    max-width: 86%;
  }
}

.hist-hero, .hist-card { border: 1px solid var(--line); border-radius: 14px; background: #fff; box-shadow: none; backdrop-filter: none; }
.hero-badge { border-radius: 5px; color: var(--brand); background: var(--mint); }
.stat { border-color: var(--line); border-radius: 8px; background: #f8faf7; }
.hist-item { border-color: var(--line); border-radius: 9px; background: #fff; }
.hist-item:hover, .hist-item.open { border-color: #cbdccf; box-shadow: none; }
.hist-page { max-width: 1060px; margin: 0 auto; }
.hist-list { gap: 0; }
.hist-item { border: 0; border-bottom: 1px solid var(--line); border-radius: 0; }
.hist-item:last-of-type { border-bottom: 0; }
.hist-item:hover { background: #fbfcfa; }
.hist-head { padding: 16px 4px; }
.hist-q em { border-radius: 6px; background: var(--mint); }
.hist-count { border-radius: 5px; background: #f2f6f2; }
.dlg-badge { border-radius: 50%; background: var(--mint); }
.dlg-bubble.user { background: #e9f1eb; border-color: #d8e5db; color: var(--ink); }
.dlg-bubble.ai { background: #f8faf7; border-color: var(--line); color: var(--ink-soft); }
</style>
