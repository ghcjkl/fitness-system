<template>
  <div class="friends-page">
    <header class="page-head">
      <div>
        <span class="eyebrow">社区 · 朋友</span>
        <h2 class="page-title">朋友</h2>
        <p class="page-sub">添加好友、处理申请，和朋友聊聊训练与饮食</p>
      </div>
      <span v-if="friendListData.length" class="total-pill">{{ friendListData.length }} 位好友</span>
    </header>

    <button v-if="applyCount" type="button" class="apply-banner" @click="openApplies">
      <span class="apply-dot">{{ applyCount }}</span>
      <span class="apply-text">有 {{ applyCount }} 条好友申请等待处理</span>
      <span class="apply-go">查看 ›</span>
    </button>

    <div class="friends-workspace">
    <section class="search-card">
      <span class="panel-index">01 / 发现</span>
      <div class="search-heading"><h3>发现朋友</h3><span>输入用户名或昵称，找到一起记录的人</span></div>
      <el-input v-model="searchKeyword" placeholder="搜索用户名或昵称，添加朋友" clearable
        @keyup.enter="doSearch" @clear="searchResults = []">
        <template #append>
          <el-button :loading="searching" @click="doSearch">搜索</el-button>
        </template>
      </el-input>
      <div v-if="searchResults.length" class="search-results">
        <div v-for="u in searchResults" :key="u.userId" class="search-item">
          <el-avatar :size="34" :src="u.avatar || ''">{{ (u.nickname || '用户').charAt(0) }}</el-avatar>
          <div class="search-info">
            <b>{{ u.nickname }}</b>
            <span>@{{ u.username }}</span>
          </div>
          <el-button v-if="u.relation === 'none'" type="primary" size="small"
            @click="addFriend(u)">添加</el-button>
          <el-tag v-else-if="u.relation === 'friend'" size="small" type="success" effect="plain">已是好友</el-tag>
          <el-tag v-else size="small" type="info" effect="plain">已申请</el-tag>
        </div>
      </div>
      <div v-if="!searchResults.length" class="search-note">
        <span class="search-note-mark">+</span>
        <div><strong>让健康记录有人分享</strong><p>搜索对方的用户名，发送好友申请后就可以开始私聊。</p></div>
      </div>
    </section>

    <section class="friend-section">
      <span class="panel-index">02 / 联系</span>
      <header class="section-head">
        <div><h3>我的好友</h3><p>从这里继续最近的聊天</p></div>
        <button type="button" class="section-refresh" @click="loadFriendData">刷新</button>
      </header>
      <div class="friend-list" v-loading="friendsLoading">
        <div v-for="f in friendListData" :key="f.userId" class="friend-item">
          <el-avatar :size="44" :src="f.avatar || ''" class="friend-avatar">
            {{ (f.nickname || '用户').charAt(0) }}
          </el-avatar>
          <div class="friend-info">
            <div class="friend-line">
              <b>{{ f.nickname }}</b>
              <span class="friend-time">{{ f.lastTime ? formatTime(f.lastTime) : '' }}</span>
            </div>
            <p class="friend-last">{{ f.lastMessage || '还没有聊天，打个招呼吧' }}</p>
          </div>
          <span v-if="f.unreadCount" class="friend-unread">{{ f.unreadCount > 99 ? '99+' : f.unreadCount }}</span>
          <div class="friend-actions">
            <el-button type="primary" size="small" plain @click="openChat(f)">发消息</el-button>
            <el-button link type="danger" size="small" @click="removeFriend(f)">删除</el-button>
          </div>
        </div>
        <div v-if="!friendListData.length && !friendsLoading" class="friends-empty">
          <span class="empty-mark">•••</span>
          <strong>还没有好友</strong>
          <p>在左侧搜索用户名，找到可以一起坚持的人。</p>
        </div>
      </div>
    </section>
    </div>

    <el-drawer v-model="chatOpen" :size="chatDrawerSize" :with-header="false"
      class="chat-drawer">
      <div class="chat-wrap">
        <header class="chat-header">
          <el-avatar :size="42" :src="chatUser?.avatar || ''" class="chat-header-avatar">
            {{ (chatUser?.nickname || '友').charAt(0) }}
          </el-avatar>
          <div class="chat-header-copy"><strong>{{ chatUser?.nickname || '聊天' }}</strong><span>朋友私聊</span></div>
          <button type="button" class="chat-close" aria-label="关闭聊天" @click="chatOpen = false">×</button>
        </header>
        <div ref="chatBodyRef" class="chat-body" v-loading="chatLoading">
          <div v-for="m in chatMessages" :key="m.id" class="chat-row" :class="{ mine: m.fromUserId === myId }">
            <el-avatar v-if="m.fromUserId !== myId" :size="30" :src="chatUser && chatUser.avatar ? chatUser.avatar : ''"
              class="chat-avatar">
              {{ chatUser ? (chatUser.nickname || '友').charAt(0) : '友' }}
            </el-avatar>
            <div class="chat-bubble" :class="{ mine: m.fromUserId === myId, image: m.type === 'image' }">
              <el-image v-if="m.type === 'image'" :src="m.imgUrl" :preview-src-list="[m.imgUrl]" fit="cover"
                class="chat-img" preview-teleported />
              <template v-else>{{ m.content }}</template>
            </div>
            <el-avatar v-if="m.fromUserId === myId" :size="30" :src="myAvatar || ''" class="chat-avatar mine">
              {{ myName.charAt(0) }}
            </el-avatar>
          </div>
          <div v-if="!chatMessages.length && !chatLoading" class="chat-empty">
            还没有消息，发一句问候开始聊天吧
          </div>
        </div>
        <div class="chat-input-area">
          <div class="chat-compose-label"><span>发送消息</span><small>Enter 发送 · Shift + Enter 换行</small></div>
          <div class="chat-compose-row">
          <el-upload :auto-upload="false" :show-file-list="false" accept="image/*" :on-change="sendChatImage">
            <button type="button" class="chat-img-btn" :disabled="sendingImage" title="发送图片">
              <svg viewBox="0 0 24 24" aria-hidden="true">
                <path d="M4 7h3l1.2-2h7.6L17 7h3a1 1 0 0 1 1 1v10a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V8a1 1 0 0 1 1-1z"
                  fill="none" stroke="currentColor" stroke-width="1.6" />
                <circle cx="12" cy="13" r="3.2" fill="none" stroke="currentColor" stroke-width="1.6" />
              </svg>
            </button>
          </el-upload>
          <el-input v-model="chatInput" type="textarea" :rows="2" resize="none" class="chat-input"
            placeholder="写点什么…" @keydown.enter.exact.prevent="sendChatText" />
          <el-button type="primary" class="chat-send" :loading="sending" @click="sendChatText">发送</el-button>
          </div>
        </div>
      </div>
    </el-drawer>

    <el-dialog v-model="applyDialogVisible" title="好友申请" width="440px" append-to-body>
      <div class="apply-list">
        <div v-for="r in applyList" :key="r.id" class="apply-item">
          <el-avatar :size="38" :src="r.avatar || ''">{{ (r.nickname || '用户').charAt(0) }}</el-avatar>
          <div class="apply-info">
            <b>{{ r.nickname }}</b>
            <span>@{{ r.username }} · {{ formatTime(r.createTime) }}</span>
          </div>
          <el-button type="primary" size="small" @click="handleApply(r, true)">同意</el-button>
          <el-button size="small" @click="handleApply(r, false)">拒绝</el-button>
        </div>
        <el-empty v-if="!applyList.length" description="没有待处理的好友申请" :image-size="60" />
      </div>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, nextTick, onMounted, onBeforeUnmount, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getUserInfo } from '../api/user'
import { searchFriendUsers, applyFriend, friendRequests, friendRequestCount,
  acceptFriend, rejectFriend, friendList, deleteFriend, friendMessages,
  sendFriendMessage, sendFriendImage, readFriendMessages } from '../api/friend'

const myId = ref(null)
const myName = ref('我')
const myAvatar = ref('')

const applyCount = ref(0)
const searchKeyword = ref('')
const searchResults = ref([])
const searching = ref(false)
const friendListData = ref([])
const friendsLoading = ref(false)
const applyDialogVisible = ref(false)
const applyList = ref([])

const chatOpen = ref(false)
const chatUser = ref(null)
const chatMessages = ref([])
const chatInput = ref('')
const chatLoading = ref(false)
const sending = ref(false)
const sendingImage = ref(false)
const chatBodyRef = ref(null)
const chatDrawerSize = ref('520px')
let chatTimer = null
let activeChat = null

// 通知外层导航刷新朋友未读角标
const notifyBadge = () => window.dispatchEvent(new Event('friend-badge-refresh'))

import { formatRelativeTime as formatTime } from '../utils/format'

const loadFriendData = async () => {
  friendsLoading.value = true
  try {
    const res = await friendList()
    friendListData.value = res.data || []
    notifyBadge()
  } catch (e) {
    ElMessage.error(e.message || '好友加载失败')
  } finally {
    friendsLoading.value = false
  }
}

const refreshApplyCount = async () => {
  try {
    const res = await friendRequestCount()
    applyCount.value = Number(res.data || 0)
    notifyBadge()
  } catch (e) { /* 徽标失败不打扰用户 */ }
}

const doSearch = async () => {
  const kw = searchKeyword.value.trim()
  if (!kw) return ElMessage.warning('请输入用户名或昵称')
  searching.value = true
  try {
    const res = await searchFriendUsers(kw)
    searchResults.value = res.data || []
    if (!searchResults.value.length) ElMessage.info('没有找到匹配的用户')
  } catch (e) {
    ElMessage.error(e.message || '搜索失败')
  } finally {
    searching.value = false
  }
}

const addFriend = async (user) => {
  try {
    const res = await applyFriend(user.userId)
    ElMessage.success(res.msg || '好友申请已发送')
    user.relation = 'pending'
  } catch (e) {
    ElMessage.error(e.message || '申请失败')
  }
}

const openApplies = async () => {
  applyDialogVisible.value = true
  try {
    const res = await friendRequests()
    applyList.value = res.data || []
  } catch (e) {
    ElMessage.error(e.message || '申请加载失败')
  }
}

const handleApply = async (item, accept) => {
  try {
    const res = accept ? await acceptFriend(item.id) : await rejectFriend(item.id)
    ElMessage.success(res.msg || '已处理')
    applyList.value = applyList.value.filter(r => r.id !== item.id)
    applyCount.value = Math.max(applyCount.value - 1, 0)
    notifyBadge()
    if (accept) loadFriendData()
  } catch (e) {
    ElMessage.error(e.message || '处理失败')
  }
}

const removeFriend = async (item) => {
  try {
    await ElMessageBox.confirm(`确定删除好友「${item.nickname}」吗？`, '删除好友', { type: 'warning' })
  } catch (e) {
    return
  }
  try {
    const res = await deleteFriend(item.userId)
    ElMessage.success(res.msg || '已删除好友')
    if (chatUser.value && chatUser.value.userId === item.userId) {
      chatOpen.value = false
      closeChat()
    }
    loadFriendData()
  } catch (e) {
    ElMessage.error(e.message || '删除失败')
  }
}

const openChat = async (friend) => {
  closeChat()
  const session = { userId: friend.userId, lastId: 0 }
  activeChat = session
  chatUser.value = friend
  chatDrawerSize.value = window.innerWidth < 640 ? '100%' : '520px'
  chatMessages.value = []
  chatInput.value = ''
  chatOpen.value = true
  chatLoading.value = true
  try {
    await refreshChat(session)
  } catch (e) {
    if (isActiveChat(session)) ElMessage.error(e.message || '聊天记录加载失败')
  } finally {
    if (isActiveChat(session)) {
      chatLoading.value = false
      scheduleChatPoll(session)
    }
  }
}

const closeChat = () => {
  activeChat = null
  clearTimeout(chatTimer)
  chatUser.value = null
  chatMessages.value = []
  chatInput.value = ''
  chatLoading.value = false
  sending.value = false
  sendingImage.value = false
}

const isActiveChat = (session) => session && activeChat === session && chatOpen.value

const refreshChat = async (session) => {
  const res = await friendMessages({ friendId: session.userId, lastId: session.lastId })
  if (!isActiveChat(session)) return
  const list = res.data || []
  if (!list.length) return
  session.lastId = list.at(-1).id
  appendMessages(list)
  scrollChatToBottom()
  await markChatRead(session)
}

const scheduleChatPoll = (session) => {
  chatTimer = setTimeout(async () => {
    if (!isActiveChat(session)) return
    try {
      await refreshChat(session)
    } catch {
      // 轮询失败等下一轮。
    } finally {
      if (isActiveChat(session)) scheduleChatPoll(session)
    }
  }, 2500)
}

const appendMessages = (list) => {
  const ids = new Set(chatMessages.value.map(m => m.id))
  list.forEach(m => {
    if (!ids.has(m.id)) chatMessages.value.push(m)
  })
  chatMessages.value.sort((a, b) => a.id - b.id)
}

const appendMessage = (msg) => {
  if (!msg) return
  appendMessages([msg])
  scrollChatToBottom()
}

const scrollChatToBottom = () => {
  nextTick(() => {
    const el = chatBodyRef.value
    if (el) el.scrollTop = el.scrollHeight
  })
}

const markChatRead = async (session) => {
  if (!isActiveChat(session)) return
  try {
    await readFriendMessages(session.userId)
  } catch (e) {
    return
  }
  if (!isActiveChat(session)) return
  const target = friendListData.value.find(f => f.userId === session.userId)
  if (target) target.unreadCount = 0
  notifyBadge()
}

const sendChatText = async () => {
  const text = chatInput.value.trim()
  const session = activeChat
  if (!text || !isActiveChat(session) || sending.value) return
  sending.value = true
  try {
    const res = await sendFriendMessage({ toUserId: session.userId, type: 'text', content: text })
    if (isActiveChat(session)) {
      appendMessage(res.data)
      if (chatInput.value.trim() === text) chatInput.value = ''
    }
    loadFriendData()
  } catch (e) {
    if (isActiveChat(session)) ElMessage.error(e.message || '发送失败')
  } finally {
    if (isActiveChat(session)) sending.value = false
  }
}

const sendChatImage = async (file) => {
  const session = activeChat
  if (!file.raw || !isActiveChat(session) || sendingImage.value) return
  if (file.raw.type && !file.raw.type.startsWith('image/')) {
    return ElMessage.warning('只能发送图片文件')
  }
  sendingImage.value = true
  try {
    const res = await sendFriendImage(session.userId, file.raw)
    if (isActiveChat(session)) appendMessage(res.data)
    loadFriendData()
  } catch (e) {
    if (isActiveChat(session)) ElMessage.error(e.message || '图片发送失败')
  } finally {
    if (isActiveChat(session)) sendingImage.value = false
  }
}

onMounted(async () => {
  try {
    const res = await getUserInfo()
    myId.value = res.data.id
    myName.value = res.data.nickname || res.data.username || '我'
    myAvatar.value = res.data.avatar || ''
  } catch (e) { /* 未登录由路由守卫处理 */ }
  loadFriendData()
  refreshApplyCount()
})

watch(chatOpen, (open) => { if (!open) closeChat() }, { flush: 'sync' })
onBeforeUnmount(closeChat)
</script>

<style scoped>
.friends-page {
  max-width: 1180px;
  margin: 0 auto;
}

.page-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 23px;
}

.eyebrow {
  font-size: 10px;
  font-weight: 600;
  letter-spacing: 0.24em;
  text-transform: uppercase;
  color: var(--brand-3);
}

.page-title {
  margin: 6px 0 0;
  font-size: 26px;
  font-weight: 700;
  letter-spacing: -0.02em;
  color: var(--ink);
}

.page-sub {
  margin: 6px 0 0;
  font-size: 13px;
  color: var(--muted);
}

.total-pill {
  flex: 0 0 auto;
  padding: 5px 12px;
  border: 1px solid var(--line);
  border-radius: 6px;
  background: #fff;
  font-size: 11.5px;
  color: #5d7565;
}

.apply-banner {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  margin-bottom: 14px;
  padding: 12px 16px;
  border: 1px solid #f3d9a4;
  border-radius: 12px;
  background: #fffaf0;
  color: #7a5a1d;
  font-size: 13px;
  cursor: pointer;
}

.apply-dot {
  display: inline-grid;
  place-items: center;
  min-width: 20px;
  height: 20px;
  padding: 0 5px;
  border-radius: 999px;
  background: #e5484d;
  color: #fff;
  font-size: 11px;
  font-weight: 600;
}

.apply-text { flex: 1; text-align: left; }
.apply-go { font-size: 12px; color: #a5771c; }

.search-card {
  padding: 22px 24px;
  margin-bottom: 20px;
  border: 1px solid var(--line);
  border-radius: 14px;
  background: #fff;
}

.search-heading { display: flex; align-items: baseline; gap: 10px; margin-bottom: 14px; }
.search-heading h3 { color: var(--ink); font-size: 16px; letter-spacing: -.02em; }
.search-heading span { color: var(--muted); font-size: 12px; }
.search-card :deep(.el-input-group__append) { background: #fff; box-shadow: 0 1px 0 0 var(--line) inset, 0 -1px 0 0 var(--line) inset, -1px 0 0 0 var(--line) inset; }
.search-card :deep(.el-input-group__append .el-button) { color: var(--brand); font-weight: 600; }

.search-results {
  margin-top: 12px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.search-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 6px;
  border-radius: 10px;
}

.search-item:hover { background: #f6f8f5; }

.search-info {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  line-height: 1.3;
}

.search-info b { font-size: 13px; color: #22342b; }
.search-info span { font-size: 11px; color: var(--muted); }

.section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
}

.section-head h3 { font-size: 17px; color: var(--ink); letter-spacing: -.02em; }

.section-refresh {
  padding: 0;
  border: none;
  background: transparent;
  color: var(--brand-2);
  font-size: 12px;
  cursor: pointer;
}

.friend-list {
  display: flex;
  flex-direction: column;
  gap: 0;
  min-height: 140px;
}

.friend-section { padding: 22px 24px 10px; border: 1px solid var(--line); border-radius: 14px; background: #fff; }
.friend-section .section-head { margin-bottom: 10px; padding-bottom: 14px; border-bottom: 1px solid var(--line); }

.friend-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 15px 4px;
  border: 0;
  border-bottom: 1px solid var(--line);
  border-radius: 0;
  background: #fff;
}

.friend-item:last-of-type { border-bottom: 0; }
.friend-actions { display: flex; align-items: center; gap: 5px; flex: none; }
.friend-actions :deep(.el-button + .el-button) { margin-left: 0; }

.friend-avatar {
  flex: 0 0 auto;
  background: var(--mint);
  color: var(--brand-2);
  font-weight: 600;
}

.friend-info {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.friend-line {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.friend-line b { font-size: 14px; color: var(--ink); }
.friend-time { flex-shrink: 0; font-size: 10.5px; color: #a2b2a6; }

.friend-last {
  margin: 0;
  font-size: 11.5px;
  color: var(--muted);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.friend-unread {
  flex-shrink: 0;
  display: inline-grid;
  place-items: center;
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  border-radius: 999px;
  background: #e5484d;
  color: #fff;
  font-size: 10.5px;
  font-weight: 600;
}

.chat-drawer :deep(.el-drawer__body) { padding: 0; overflow: hidden; }
.chat-wrap { display: flex; flex-direction: column; height: 100%; }
.chat-body {
  flex: 1;
  overflow-y: auto;
  padding: 16px;
  background: #f7f8f5;
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.chat-row { display: flex; align-items: flex-start; gap: 8px; }
.chat-row.mine { justify-content: flex-end; }
.chat-avatar { flex-shrink: 0; background: var(--mint); color: var(--brand-2); font-weight: 600; font-size: 12px; }
.chat-avatar.mine { background: var(--brand-2); color: #fff; }
.chat-bubble {
  max-width: 72%;
  padding: 9px 12px;
  border-radius: 12px;
  background: #fff;
  border: 1px solid rgba(58, 125, 92, 0.1);
  color: #2c4236;
  font-size: 13px;
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-word;
}
.chat-bubble.mine { background: #e7f0e9; border-color: #d7e5d9; color: var(--ink); }
.chat-bubble.image { padding: 4px; background: #fff; }
.chat-img { display: block; max-width: 220px; max-height: 260px; border-radius: 8px; cursor: zoom-in; }
.chat-empty { margin: auto; font-size: 12px; color: #93a597; }
.chat-input-area {
  flex-shrink: 0;
  display: flex;
  align-items: flex-end;
  gap: 8px;
  padding: 12px;
  border-top: 1px solid var(--line);
  background: #fff;
}
.chat-img-btn {
  flex-shrink: 0;
  display: inline-grid;
  place-items: center;
  width: 38px;
  height: 38px;
  border: 1px solid var(--line);
  border-radius: 9px;
  background: #fff;
  color: #6d7f72;
  cursor: pointer;
}
.chat-img-btn:hover { color: var(--brand-2); border-color: #cbdccf; }
.chat-img-btn:disabled { opacity: 0.5; cursor: not-allowed; }
.chat-img-btn svg { width: 19px; height: 19px; }
.chat-input { flex: 1; }
.chat-input :deep(.el-textarea__inner) { resize: none; }
.chat-send { flex-shrink: 0; }

.chat-drawer :deep(.el-drawer__body) { padding: 0; }
.chat-wrap { min-height: 0; background: #fff; }
.chat-header { display: flex; align-items: center; gap: 12px; min-height: 86px; padding: 18px 24px; border-bottom: 1px solid var(--line); background: #fff; }
.chat-header-avatar { flex: none; background: #e6efe6; color: var(--brand); font-weight: 700; }
.chat-header-copy { display: flex; flex-direction: column; gap: 4px; min-width: 0; }
.chat-header-copy strong { color: var(--ink); font-size: 16px; line-height: 1.2; }
.chat-header-copy span { color: var(--muted); font-size: 11px; }
.chat-close { display: grid; place-items: center; width: 32px; height: 32px; margin-left: auto; border: 0; border-radius: 7px; background: transparent; color: #75867a; font-family: inherit; font-size: 24px; line-height: 1; cursor: pointer; }
.chat-close:hover { background: #f2f5f1; color: var(--ink); }
.chat-body { gap: 15px; padding: 24px; background: #f7f8f5; }
.chat-row { align-items: flex-end; gap: 9px; }
.chat-avatar { width: 28px; height: 28px; }
.chat-bubble { max-width: 78%; padding: 10px 13px; border: 1px solid #e6ebe4; border-radius: 12px 12px 12px 3px; background: #fff; color: #25382b; font-size: 13px; line-height: 1.55; box-shadow: 0 1px 2px rgba(31, 69, 45, .035); }
.chat-bubble.mine { border-color: var(--brand); border-radius: 12px 12px 3px 12px; background: var(--brand); color: #fff; }
.chat-bubble.image { border-color: #e6ebe4; background: #fff; }
.chat-empty { display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 8px; color: #75877a; font-size: 13px; }
.chat-empty::before { content: '···'; display: grid; place-items: center; width: 48px; height: 48px; border: 1px solid #dce7dc; border-radius: 14px; background: #fff; color: var(--brand); font-size: 27px; letter-spacing: 2px; }
.chat-input-area { display: block; padding: 17px 20px 20px; background: #fff; }
.chat-compose-label { display: flex; align-items: center; justify-content: space-between; gap: 10px; margin-bottom: 10px; }
.chat-compose-label span { color: var(--ink); font-size: 12px; font-weight: 600; }
.chat-compose-label small { color: #91a096; font-size: 10.5px; }
.chat-compose-row { display: flex; align-items: flex-end; gap: 9px; }
.chat-img-btn { width: 40px; height: 40px; border-radius: 8px; }
.chat-input :deep(.el-textarea__inner) { min-height: 70px; padding: 11px 13px; border: 1px solid #dbe5db; border-radius: 8px; background: #fbfcfa; box-shadow: none; font-family: inherit; font-size: 13px; }
.chat-input :deep(.el-textarea__inner:focus) { border-color: #93b59a; }
.chat-send { min-width: 64px; min-height: 40px; border-radius: 8px; }

.apply-list { display: flex; flex-direction: column; gap: 6px; max-height: 50vh; overflow-y: auto; }
.apply-item { display: flex; align-items: center; gap: 10px; padding: 8px 4px; }
.apply-info { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 2px; }
.apply-info b { font-size: 13px; color: #22342b; }
.apply-info span { font-size: 11px; color: var(--muted); }

.friends-workspace {
  display: grid;
  grid-template-columns: minmax(290px, 350px) minmax(0, 1fr);
  align-items: stretch;
  gap: 18px;
  min-height: 420px;
}
.search-card, .friend-section { margin: 0; border-radius: 16px; }
.search-card { display: flex; flex-direction: column; padding: 28px; background: #f0f5ee; border-color: #dce8dc; }
.friend-section { padding: 28px 30px 12px; }
.panel-index { display: block; margin-bottom: 24px; color: #61846d; font-size: 11px; font-weight: 700; letter-spacing: .14em; }
.search-heading { display: block; margin-bottom: 20px; }
.search-heading h3, .section-head h3 { margin: 0; font-size: 21px; line-height: 1.3; }
.search-heading span { display: block; margin-top: 8px; font-size: 12.5px; line-height: 1.6; }
.search-card :deep(.el-input__wrapper) { min-height: 44px; background: #fff; }
.search-card :deep(.el-input-group__append) { background: var(--brand); box-shadow: none; }
.search-card :deep(.el-input-group__append .el-button) { min-height: 44px; color: #fff; padding: 0 16px; }
.search-card :deep(.el-input-group__append .el-button:hover) { color: #fff; }
.search-note { display: flex; align-items: flex-start; gap: 12px; margin-top: 26px; padding-top: 20px; border-top: 1px solid #dce8dc; }
.search-note-mark { display: grid; flex: none; place-items: center; width: 30px; height: 30px; border: 1px solid #bfd4c3; border-radius: 9px; color: var(--brand); font-size: 19px; line-height: 1; }
.search-note strong { color: var(--ink); font-size: 12.5px; }
.search-note p { margin: 5px 0 0; color: #728779; font-size: 11.5px; line-height: 1.65; }
.friend-section .section-head { align-items: flex-start; margin-bottom: 4px; padding-bottom: 20px; }
.section-head p { margin: 6px 0 0; color: var(--muted); font-size: 12px; }
.section-refresh { margin-top: 5px; }
.friend-list { min-height: 320px; }
.friend-item { min-height: 76px; padding: 13px 2px; }
.friend-actions :deep(.el-button--primary.is-plain) { border-color: #d0e0d1; background: #edf5ed; color: var(--brand); }
.friend-actions :deep(.el-button--primary.is-plain:hover) { border-color: var(--brand); background: var(--brand); color: #fff; }
.friends-empty { display: flex; flex-direction: column; align-items: center; justify-content: center; min-height: 260px; text-align: center; }
.empty-mark { display: grid; place-items: center; width: 60px; height: 60px; margin-bottom: 16px; border: 1px solid #dbe7dc; border-radius: 18px; background: #f4f8f3; color: var(--brand); font-size: 26px; letter-spacing: 3px; }
.friends-empty strong { color: var(--ink); font-size: 16px; }
.friends-empty p { margin: 7px 0 0; color: var(--muted); font-size: 12px; }

@media (max-width: 920px) {
  .friends-workspace { grid-template-columns: 1fr; min-height: 0; }
  .search-card { min-height: 0; }
  .search-note { margin-top: 0; padding-top: 22px; }
  .friend-list, .friends-empty { min-height: 180px; }
}

@media (max-width: 768px) {
  .page-head { align-items: flex-start; }
  .page-title { font-size: 21px; }
  .search-card, .friend-section { padding: 18px 16px; }
  .search-heading { display: block; }
  .search-heading span { display: block; margin-top: 4px; }
  .friend-item { flex-wrap: wrap; gap: 10px; }
  .friend-info { flex-basis: calc(100% - 60px); }
  .friend-time { display: none; }
  .friend-actions { margin-left: auto; }
  .friend-unread { margin-left: 54px; }
  .search-card, .friend-section { padding: 20px; }
  .panel-index { margin-bottom: 14px; }
  .chat-header { min-height: 74px; padding: 15px 18px; }
  .chat-body { padding: 18px 14px; }
  .chat-input-area { padding: 14px; }
  .chat-compose-label small { display: none; }
}
</style>
