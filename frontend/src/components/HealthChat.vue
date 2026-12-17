<template>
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
            <span
              v-if="engineLabel(m.engine)"
              class="engine-badge"
              :title="engineHint(m.engine, m.quality)"
            >{{ engineLabel(m.engine) }}</span>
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
</template>

<script setup>
import { ref, nextTick, onBeforeUnmount } from 'vue'
import { useRouter } from 'vue-router'
import { chatAsync, chatTask } from '../api/ai'
import { engineLabel, engineHint } from '../utils/format'

const router = useRouter()
const lifetime = new AbortController()
onBeforeUnmount(() => lifetime.abort())

const suggestions = [
  '尿酸偏高，平时怎么吃？',
  '膝盖有旧伤，还能跑步吗？',
  '减脂期晚餐怎么搭配？'
]

const messages = ref([])
const question = ref('')
const chatLoading = ref(false)
const chatBody = ref(null)
const conversationId = ref('')
const newSession = ref(true)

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
    lifetime.signal.throwIfAborted()
    const res = await chatTask(taskId, lifetime.signal)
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
    const res = await chatAsync(q, { newSession: newSession.value, conversationId: conversationId.value }, lifetime.signal)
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
      retrieval: data.retrieval || '',
      engine: data.engine || '',
      quality: data.quality || null
    })
  } catch (e) {
    if (lifetime.signal.aborted) return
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

#chat {
  animation-delay: 0.11s;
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

.panel-actions {
  margin-left: auto;
  display: flex;
  align-items: center;
  gap: 10px;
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

.ghost:disabled {
  opacity: 0.6;
  cursor: default;
  transform: none;
}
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

.engine-badge {
  padding: 2px 8px;
  border-radius: 999px;
  border: 1px solid rgba(31, 92, 69, 0.12);
  background: rgba(233, 244, 228, 0.7);
  color: #67836f;
  font-size: 10px;
  line-height: 1.6;
  cursor: help;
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

@media (prefers-reduced-motion: reduce) {
  .panel,
  .msg,
  .typing i {
    animation: none !important;
  }

  .suggest,
  .ghost,
  .ask button {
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

  .panel-actions {
    margin-left: 0;
    width: 100%;
    justify-content: space-between;
  }

  .chat-body {
    max-height: 320px;
  }

  .msg-wrap {
    max-width: 82%;
  }
}
.panel { margin-top: 19px; padding: 24px 26px; border: 1px solid var(--line); border-radius: 14px; background: #fff; box-shadow: none; backdrop-filter: none; -webkit-backdrop-filter: none; animation: none; }
.panel-head { padding-bottom: 16px; border-bottom: 1px solid var(--line); }
.panel-head h2 { font-size: 17px; font-weight: 700; letter-spacing: -.02em; }
.ghost { border-color: var(--line); border-radius: 8px; background: #fff; font-size: 12px; }
.ghost:hover { background: #f6f8f5; transform: none; }
.ask input:focus { border-color: #90b3a0; box-shadow: 0 0 0 3px rgba(28, 85, 70, .1); }
.suggest { border-color: var(--line); border-radius: 7px; background: #fff; font-size: 12px; }
.suggest:hover { transform: none; background: #f7f9f6; }
.ask button { border-radius: 8px; background: var(--brand); box-shadow: none; }
.ask button:hover:not(:disabled) { transform: none; background: #174638; box-shadow: none; }
.avatar { border: 0; border-radius: 50%; background: #e6efe8; color: var(--brand); box-shadow: none; font-size: 11px; font-weight: 700; }
.msg.user .avatar { background: #f1e7db; color: #8b673d; }
.bubble { border-radius: 10px; font-size: 13px; }
.msg.coach .bubble { border-color: var(--line); border-bottom-left-radius: 3px; background: #f8faf7; color: var(--ink); box-shadow: none; }
.msg.user .bubble { border-bottom-right-radius: 3px; background: var(--brand); box-shadow: none; }
.sources span { border-radius: 5px; background: #eef3ee; }
.ask input { border-color: var(--line); border-radius: 8px; background: #fff; }

@media (max-width: 720px) {
  .panel { padding: 19px 16px; border-radius: 12px; }
}

#chat { display: flex; flex-direction: column; min-width: 0; min-height: min(70vh, 740px); margin-top: 0; padding: 0; overflow: hidden; }
#chat .panel-head { flex: none; align-items: flex-start; margin: 0; padding: 22px 26px 19px; }
#chat .panel-actions { gap: 8px; }
#chat .ghost { white-space: nowrap; }
.chat-body { flex: 1 1 auto; min-height: 0; max-height: none; padding: 24px 28px; gap: 18px; scrollbar-color: #d5e0d6 transparent; }
.suggest-list { width: min(100%, 510px); margin: auto; display: flex; flex-direction: column; align-items: stretch; gap: 9px; }
.suggest-intro { margin-bottom: 10px; }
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
@media (max-width: 720px) {
  #chat { min-height: max(520px, calc(100dvh - 205px)); padding: 0; }
  #chat .panel-head { flex-wrap: wrap; gap: 12px; padding: 18px 17px 15px; }
  #chat .panel-actions { width: auto; margin-left: 0; justify-content: flex-start; }
  .chat-body { padding: 18px 16px; }
  .suggest-intro h3 { font-size: 19px; }
  .suggest { font-size: 11px; }
  .msg-wrap { max-width: 83%; }
  .ask { margin: 0 15px; padding-top: 12px; }
  .chat-disclaimer { padding: 8px 15px 13px; }
}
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

@media (max-width: 720px) {
  #chat { min-height: 480px; }
  #chat.has-messages { min-height: max(535px, calc(100dvh - 238px)); }
  #chat .panel-head { padding: 13px 16px; }
  .chat-body { padding: 18px 16px; }
  .suggest-intro h3 { font-size: 19px; }
}
</style>
