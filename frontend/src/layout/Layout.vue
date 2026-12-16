<template>
  <div class="shell">
    <aside class="sidebar">
      <div class="brand">
        <div class="brand-mark">
          <app-icon name="health" :size="19" :stroke-width="2.1" />
        </div>
        <div class="brand-text">
          <strong>日常健康</strong>
          <span>记录每一天</span>
        </div>
      </div>

      <nav class="nav">
        <div v-for="group in menus" :key="group.title" class="nav-group">
          <div class="nav-title">{{ group.title }}</div>
          <button
            v-for="item in group.items"
            :key="item.path"
            type="button"
            class="nav-item"
            :class="{ active: route.path === item.path }"
            :title="item.label"
            @click="router.push(item.path)"
          >
            <app-icon :name="item.icon" :size="19" />
            <span class="nav-label">{{ item.label }}</span>
            <span v-if="item.badge" class="nav-badge">{{ item.badge > 99 ? '99+' : item.badge }}</span>
          </button>
        </div>
      </nav>

      <div class="sidebar-foot">
        <button class="foot-card" type="button" @click="router.push('/profile')">
          <div class="foot-avatar">{{ initial }}</div>
          <div class="foot-user">
            <strong>{{ displayName || '用户' }}</strong>
            <span>{{ isAdmin ? '管理员' : '个人账户' }}</span>
          </div>
          <app-icon name="arrow" :size="15" />
        </button>
      </div>
    </aside>

    <div class="main">
      <header class="topbar">
        <div class="topbar-left">
          <button class="menu-btn" type="button" aria-label="全部功能" @click="menuOpen = true">
            <app-icon name="menu" :size="19" />
          </button>
          <div class="topbar-title">
            <h2>健康管理 <span class="crumb-separator">/</span> {{ currentTitle }}</h2>
            <span>{{ todayText }}</span>
          </div>
        </div>

        <div class="topbar-right">
          <span class="topbar-date">{{ todayText }}</span>
          <div class="user">
            <div class="avatar">
              <img v-if="avatar && !avatarError" :src="avatar" alt="avatar" @error="avatarError = true" />
              <span v-else>{{ initial }}</span>
            </div>
            <div class="user-meta">
              <strong>{{ displayName || '用户' }}</strong>
              <span>{{ isAdmin ? '管理员' : '普通用户' }}</span>
            </div>
          </div>
          <button class="logout" type="button" title="退出登录" @click="logout">
            <app-icon name="logout" :size="18" />
          </button>
        </div>
      </header>

      <main class="content">
        <router-view />
      </main>
    </div>

    <nav class="mobile-nav">
      <button
        v-for="item in mobileMenus"
        :key="item.path"
        type="button"
        class="mnav-item"
        :class="{ active: route.path === item.path }"
        @click="router.push(item.path)"
      >
        <app-icon :name="item.icon" :size="20" />
        <span>{{ item.label }}</span>
      </button>
    </nav>

    <transition name="sheet-fade">
      <div v-if="menuOpen" class="mobile-menu" @click.self="menuOpen = false">
        <div class="mobile-sheet">
          <div class="sheet-head">
            <div>
              <b>全部功能</b>
              <span>快速前往其他页面</span>
            </div>
            <button class="sheet-close" type="button" aria-label="关闭" @click="menuOpen = false">
              <app-icon name="close" :size="17" />
            </button>
          </div>
          <div v-for="group in menus" :key="group.title" class="sheet-group">
            <div class="sheet-group-title">{{ group.title }}</div>
            <div class="sheet-grid">
              <button
                v-for="item in group.items"
                :key="item.path"
                type="button"
                class="sheet-item"
                :class="{ active: route.path === item.path }"
                @click="goMenu(item.path)"
              >
                <app-icon :name="item.icon" :size="20" />
                <span>{{ item.label }}</span>
                <span v-if="item.badge" class="sheet-badge">{{ item.badge > 99 ? '99+' : item.badge }}</span>
              </button>
            </div>
          </div>
        </div>
      </div>
    </transition>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onBeforeUnmount, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getUserInfo } from '../api/user'
import { friendUnreadCount, friendRequestCount } from '../api/friend'
import AppIcon from '../components/AppIcon.vue'

const route = useRoute()
const router = useRouter()
const info = ref({})
const isAdmin = ref(false)
const avatarError = ref(false)
// 手机端「全部功能」面板
const menuOpen = ref(false)
// 朋友未读提示：未读私信 + 待处理好友申请
const friendBadge = ref(0)
let badgeTimer = null

const refreshFriendBadge = async () => {
  try {
    const [unread, applies] = await Promise.all([friendUnreadCount(), friendRequestCount()])
    const unreadCount = unread.data && unread.data.count ? Number(unread.data.count) : 0
    friendBadge.value = unreadCount + Number(applies.data || 0)
  } catch (e) { /* 角标失败不影响主流程 */ }
}

const displayName = computed(() => info.value.nickname || info.value.username || '')
const avatar = computed(() => info.value.avatar || '')
const initial = computed(() => (displayName.value || 'U').charAt(0).toUpperCase())

const titles = {
  '/home': '首页',
  '/health': '健康档案',
  '/sport': '运动打卡',
  '/diet': '饮食打卡',
  '/food': '食材百科',
  '/community': '社区分享',
  '/friends': '朋友',
  '/report': '体检报告',
  '/ai': '健康助手',
  '/ai/history': '问答历史',
  '/stats': '数据可视化',
  '/knowledge': 'AI 知识库',
  '/news': '健康资讯',
  '/news/manage': '资讯管理',
  '/admin': '管理后台',
  '/profile': '个人中心'
}
const currentTitle = computed(() => titles[route.path] || '健康管理')

const week = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']
const now = new Date()
const todayText = `${now.getFullYear()} 年 ${now.getMonth() + 1} 月 ${now.getDate()} 日 · ${week[now.getDay()]}`

const menus = computed(() => {
  const groups = [
    { title: '概览', items: [{ path: '/home', label: '首页', icon: 'home' }] },
    {
      title: '记录',
      items: [
        { path: '/health', label: '健康档案', icon: 'health' },
        { path: '/sport', label: '运动打卡', icon: 'sport' },
        { path: '/diet', label: '饮食打卡', icon: 'diet' },
        { path: '/report', label: '体检报告', icon: 'report' }
      ]
    },
    {
      title: '洞察',
      items: [
        { path: '/stats', label: '数据可视化', icon: 'stats' },
        { path: '/ai', label: '健康助手', icon: 'ai' },
        { path: '/ai/history', label: '问答历史', icon: 'clock' },
        { path: '/news', label: '健康资讯', icon: 'news' }
      ]
    },
    { title: '社区', items: [
      { path: '/community', label: '社区分享', icon: 'community' },
      { path: '/friends', label: '朋友', icon: 'users', badge: friendBadge.value }
    ] }
  ]
  if (isAdmin.value) {
    groups.push({
      title: '管理',
      items: [
        { path: '/food', label: '食材百科', icon: 'food' },
        { path: '/news/manage', label: '资讯管理', icon: 'news' },
        { path: '/knowledge', label: 'AI 知识库', icon: 'ai' },
        { path: '/admin', label: '管理后台', icon: 'admin' }
      ]
    })
  }
  groups.push({ title: '账户', items: [{ path: '/profile', label: '个人中心', icon: 'profile' }] })
  return groups
})

const mobileMenus = [
  { path: '/home', label: '首页', icon: 'home' },
  { path: '/sport', label: '运动', icon: 'sport' },
  { path: '/diet', label: '饮食', icon: 'diet' },
  { path: '/community', label: '社区', icon: 'community' },
  { path: '/profile', label: '我的', icon: 'profile' }
]

const logout = () => {
  localStorage.removeItem('token')
  router.push('/login')
}

const goMenu = (path) => {
  menuOpen.value = false
  if (route.path !== path) router.push(path)
}

onMounted(async () => {
  try {
    const res = await getUserInfo()
    info.value = res.data || {}
    isAdmin.value = res.data.role === 'ADMIN'
  } catch (e) {
    /* 头部信息失败不影响页面 */
  }
  refreshFriendBadge()
  badgeTimer = setInterval(refreshFriendBadge, 30000)
  window.addEventListener('friend-badge-refresh', refreshFriendBadge)
})

watch(() => route.path, refreshFriendBadge)

onBeforeUnmount(() => {
  if (badgeTimer) clearInterval(badgeTimer)
  window.removeEventListener('friend-badge-refresh', refreshFriendBadge)
})
</script>

<style scoped>
.shell {
  min-height: 100vh;
  padding-left: 268px;
  background:
    radial-gradient(58% 46% at 100% 0%, rgba(200, 241, 105, 0.22), transparent 62%),
    radial-gradient(50% 44% at 0% 100%, rgba(58, 125, 92, 0.12), transparent 60%),
    radial-gradient(42% 38% at 2% 2%, rgba(217, 233, 209, 0.75), transparent 62%),
    var(--app-bg);
  background-attachment: fixed;
}

.sidebar {
  position: fixed;
  top: 16px;
  left: 16px;
  bottom: 16px;
  z-index: 30;
  width: 236px;
  display: flex;
  flex-direction: column;
  padding: 22px 14px 16px;
  overflow: hidden;
  border-radius: 26px;
  border: 1px solid rgba(255, 255, 255, 0.07);
  background: linear-gradient(165deg, #1d4937 0%, #14352a 55%, #0f281e 100%);
  box-shadow: 0 24px 48px rgba(16, 40, 31, 0.28), inset 0 1px 0 rgba(255, 255, 255, 0.06);
}

.sidebar::before {
  content: "";
  position: absolute;
  top: -70px;
  right: -70px;
  width: 190px;
  height: 190px;
  border-radius: 50%;
  background: radial-gradient(circle, rgba(200, 241, 105, 0.3), transparent 68%);
  pointer-events: none;
}

.brand {
  position: relative;
  display: flex;
  align-items: center;
  gap: 11px;
  padding: 4px 8px 22px;
}

.brand-mark {
  width: 38px;
  height: 38px;
  border-radius: 12px;
  display: grid;
  place-items: center;
  color: var(--brand);
  background: var(--lime);
  box-shadow: 0 8px 20px rgba(200, 241, 105, 0.28);
}

.brand-text strong {
  display: block;
  font-size: 15.5px;
  color: #f4f8ee;
  letter-spacing: -0.01em;
}

.brand-text span {
  font-size: 11px;
  color: rgba(244, 248, 238, 0.52);
}

.nav {
  position: relative;
  flex: 1;
  width: 100%;
  overflow-y: auto;
  padding: 0 2px 4px;
}

.nav::-webkit-scrollbar-thumb {
  background: rgba(255, 255, 255, 0.16);
}

.nav-group + .nav-group {
  margin-top: 18px;
}

.nav-title {
  padding: 0 12px 8px;
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.08em;
  color: rgba(244, 248, 238, 0.36);
}

.nav-item {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 12px;
  margin-bottom: 2px;
  border: none;
  border-radius: 12px;
  background: transparent;
  color: rgba(244, 248, 238, 0.74);
  font-size: 14px;
  font-family: inherit;
  cursor: pointer;
  transition: background 0.18s ease, color 0.18s ease, box-shadow 0.18s ease,
    transform 0.18s ease;
}

.nav-item:hover {
  background: rgba(255, 255, 255, 0.08);
  color: #ffffff;
}

.nav-item.active {
  background: var(--lime);
  color: var(--brand);
  font-weight: 600;
  box-shadow: 0 10px 22px rgba(200, 241, 105, 0.26);
}

.nav-item.active :deep(svg) {
  color: var(--brand);
}

.nav-badge {
  margin-left: auto;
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
  line-height: 1;
}

.nav-item.active .nav-badge {
  background: #fff;
  color: #e5484d;
}

.sidebar-foot {
  position: relative;
  padding: 14px 4px 0;
}

.foot-card {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px;
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.07);
  border: 1px solid rgba(255, 255, 255, 0.06);
  color: #f4f8ee;
}

.foot-card :deep(svg) {
  color: var(--lime);
}

.foot-card strong {
  display: block;
  font-size: 12.5px;
}

.foot-card span {
  font-size: 11px;
  color: rgba(244, 248, 238, 0.5);
}

.main {
  min-width: 0;
  display: flex;
  flex-direction: column;
}

.topbar {
  position: sticky;
  top: 16px;
  z-index: 20;
  height: 62px;
  margin: 16px 20px 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 14px 0 24px;
  border-radius: 18px;
  background: rgba(252, 253, 249, 0.78);
  border: 1px solid rgba(255, 255, 255, 0.85);
  box-shadow: 0 14px 34px rgba(20, 53, 42, 0.08);
  backdrop-filter: blur(16px) saturate(1.4);
}

.topbar-left {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.menu-btn {
  display: none;
  width: 34px;
  height: 34px;
  flex-shrink: 0;
  place-items: center;
  border: none;
  border-radius: 10px;
  background: #f2f5f1;
  color: #4a6154;
  cursor: pointer;
}

.topbar-title h2 {
  font-size: 17px;
  letter-spacing: -0.01em;
}

.topbar-title span {
  font-size: 12px;
  color: var(--muted);
}

.topbar-right {
  display: flex;
  align-items: center;
  gap: 12px;
}

.user {
  display: flex;
  align-items: center;
  gap: 10px;
}

.avatar {
  width: 36px;
  height: 36px;
  border-radius: 12px;
  overflow: hidden;
  display: grid;
  place-items: center;
  background: var(--brand);
  color: var(--lime);
  font-size: 14px;
  font-weight: 700;
}

.avatar img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.user-meta strong {
  display: block;
  font-size: 13px;
}

.user-meta span {
  font-size: 11px;
  color: var(--muted);
}

.logout {
  width: 36px;
  height: 36px;
  border-radius: 12px;
  border: 1px solid transparent;
  background: #f2f5f1;
  color: #5b6b63;
  display: grid;
  place-items: center;
  cursor: pointer;
  transition: color 0.18s ease, background 0.18s ease;
}

.logout:hover {
  color: #c8452d;
  background: #fdf3f0;
}

.content {
  padding: 22px 20px 48px;
}

.mobile-nav {
  display: none;
}

/* 手机端「全部功能」面板 */
.mobile-menu {
  position: fixed;
  inset: 0;
  z-index: 60;
  display: flex;
  align-items: flex-end;
  background: rgba(20, 53, 42, 0.38);
  backdrop-filter: blur(2px);
}

.mobile-sheet {
  width: 100%;
  max-height: 90vh;
  overflow-y: auto;
  padding: 16px 16px calc(18px + env(safe-area-inset-bottom));
  border-radius: 24px 24px 0 0;
  background: var(--surface);
  box-shadow: 0 -18px 40px rgba(20, 53, 42, 0.2);
}

.sheet-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  padding-bottom: 10px;
  border-bottom: 1px solid var(--line);
}

.sheet-head b {
  display: block;
  font-size: 15px;
}

.sheet-head span {
  font-size: 11.5px;
  color: var(--muted);
}

.sheet-close {
  width: 30px;
  height: 30px;
  display: grid;
  place-items: center;
  border: none;
  border-radius: 9px;
  background: #f2f5f1;
  color: #5b6b63;
  cursor: pointer;
}

.sheet-group {
  margin-top: 12px;
}

.sheet-group-title {
  margin-bottom: 6px;
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.08em;
  color: var(--muted);
}

.sheet-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
}

.sheet-item {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 5px;
  padding: 9px 4px 8px;
  border: 1px solid rgba(20, 53, 42, 0.06);
  border-radius: 14px;
  background: #f7faf4;
  color: var(--ink-soft);
  font-family: inherit;
  font-size: 11.5px;
  cursor: pointer;
}

.sheet-item span {
  white-space: nowrap;
}

.sheet-item.active {
  border-color: rgba(31, 92, 69, 0.22);
  background: #eef7e6;
  color: var(--brand-2);
  font-weight: 600;
}

.sheet-badge {
  position: absolute;
  top: 4px;
  right: 12px;
  display: inline-grid;
  place-items: center;
  min-width: 16px;
  height: 16px;
  padding: 0 4px;
  border-radius: 999px;
  background: #e5484d;
  color: #fff;
  font-size: 9.5px;
  font-weight: 600;
  line-height: 1;
}

.sheet-fade-enter-active,
.sheet-fade-leave-active {
  transition: opacity 0.2s ease;
}

.sheet-fade-enter-active .mobile-sheet,
.sheet-fade-leave-active .mobile-sheet {
  transition: transform 0.24s ease;
}

.sheet-fade-enter-from,
.sheet-fade-leave-to {
  opacity: 0;
}

.sheet-fade-enter-from .mobile-sheet,
.sheet-fade-leave-to .mobile-sheet {
  transform: translateY(100%);
}

@media (max-width: 960px) {
  .shell {
    padding-left: 104px;
  }

  .sidebar {
    width: 72px;
    padding: 18px 10px 14px;
    border-radius: 22px;
    align-items: center;
  }

  .brand {
    justify-content: center;
    padding: 4px 0 18px;
  }

  .brand-text,
  .nav-title,
  .nav-label,
  .sidebar-foot {
    display: none;
  }

  .nav-item {
    justify-content: center;
    padding: 11px 0;
  }

  .topbar {
    height: 58px;
    margin: 12px 12px 0;
    padding: 0 10px 0 16px;
  }

  .user-meta {
    display: none;
  }

  .topbar-title span {
    display: none;
  }

  .content {
    padding: 16px 12px 40px;
  }
}

/* 手机端：隐藏侧栏，改用底部导航 */
@media (max-width: 768px) {
  .shell {
    padding-left: 0;
  }

  .sidebar {
    display: none;
  }

  .topbar {
    top: 8px;
    height: 54px;
    margin: 8px 10px 0;
    padding: 0 10px 0 14px;
    border-radius: 14px;
  }

  .topbar-title h2 {
    font-size: 16px;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }

  .menu-btn {
    display: grid;
  }

  .topbar-left {
    gap: 8px;
    min-width: 0;
  }

  .topbar-title {
    min-width: 0;
  }

  .topbar-right {
    gap: 8px;
  }

  .avatar {
    width: 32px;
    height: 32px;
    border-radius: 10px;
  }

  .logout {
    width: 32px;
    height: 32px;
    border-radius: 10px;
  }

  .content {
    padding: 14px 12px calc(84px + env(safe-area-inset-bottom));
  }

  .mobile-nav {
    position: fixed;
    left: 10px;
    right: 10px;
    bottom: calc(8px + env(safe-area-inset-bottom));
    z-index: 40;
    display: flex;
    padding: 6px 4px;
    border-radius: 20px;
    background: rgba(252, 253, 249, 0.92);
    border: 1px solid rgba(255, 255, 255, 0.9);
    box-shadow: 0 16px 34px rgba(20, 53, 42, 0.16);
    backdrop-filter: blur(18px) saturate(1.4);
  }

  .mnav-item {
    flex: 1;
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 3px;
    padding: 5px 0 4px;
    border: none;
    border-radius: 14px;
    background: transparent;
    color: #7b8f82;
    font-family: inherit;
    font-size: 10.5px;
    cursor: pointer;
    transition: color 0.18s ease, background 0.18s ease;
  }

  .mnav-item.active {
    color: var(--brand-2);
    background: #eef7e6;
    font-weight: 600;
  }

  .mnav-item.active :deep(svg) {
    color: var(--brand-2);
  }
}

@media (max-width: 380px) {
  .topbar {
    margin: 8px 8px 0;
  }

  .content {
    padding-left: 10px;
    padding-right: 10px;
  }

  .mnav-item {
    font-size: 10px;
  }
}

/* 简约健康日志：固定浅色导航与轻量内容框架 */
.shell {
  padding-left: 232px;
  background: var(--app-bg);
  background-attachment: initial;
}

.sidebar {
  top: 0;
  left: 0;
  bottom: 0;
  width: 232px;
  padding: 28px 16px 20px;
  border: 0;
  border-right: 1px solid var(--line);
  border-radius: 0;
  background: #fff;
  box-shadow: none;
}

.sidebar::before { display: none; }
.brand { gap: 12px; padding: 0 11px 39px; }
.brand-mark { width: 35px; height: 35px; border-radius: 9px; background: var(--brand); color: #fff; box-shadow: none; }
.brand-text strong { color: var(--ink); font-size: 17px; }
.brand-text span { color: var(--muted); }
.nav { padding: 0; }
.nav::-webkit-scrollbar-thumb { background: #dce5dd; }
.nav-group + .nav-group { margin-top: 24px; }
.nav-title { padding: 0 12px 9px; color: #98a59b; font-size: 11px; letter-spacing: .12em; }
.nav-item { min-height: 44px; gap: 12px; margin-bottom: 2px; border-radius: 9px; color: #586a60; transition: background .18s ease, color .18s ease; }
.nav-item:hover { color: var(--brand); background: #f4f7f4; }
.nav-item.active { position: relative; color: var(--brand); background: #eaf1ec; box-shadow: none; }
.nav-item.active::before { content: ''; position: absolute; left: 0; top: 9px; bottom: 9px; width: 3px; border-radius: 2px; background: var(--brand); }
.nav-item.active :deep(svg) { color: var(--brand); }
.sidebar-foot { padding: 16px 10px 0; border-top: 1px solid var(--line); }
.foot-card { width: 100%; gap: 10px; padding: 0; border: 0; border-radius: 0; background: transparent; color: var(--ink); text-align: left; box-shadow: none; }
.foot-card:hover { background: transparent; }
.foot-avatar { width: 36px; height: 36px; flex: none; display: grid; place-items: center; border-radius: 50%; color: var(--brand); background: #e3ede5; font-size: 14px; font-weight: 700; }
.foot-user { min-width: 0; flex: 1; }
.foot-card strong { color: var(--ink); }
.foot-card span { color: var(--muted); }
.foot-card :deep(svg) { color: #a2aea5; }

.topbar { top: 0; height: 71px; margin: 0 32px; padding: 0; border: 0; border-bottom: 1px solid var(--line); border-radius: 0; background: var(--app-bg); box-shadow: none; backdrop-filter: none; }
.topbar-title h2 { color: var(--ink-soft); font-size: 13px; font-weight: 500; }
.crumb-separator { margin: 0 8px; color: #bdc6bd; }
.topbar-title > span { display: none; }
.topbar .user { display: none; }
.topbar-right { gap: 20px; }
.topbar-date { color: var(--muted); font-size: 12px; }
.logout { width: 34px; height: 34px; border: 1px solid var(--line); border-radius: 8px; background: #fff; }
.content { width: 100%; max-width: 1520px; padding: 32px 32px 64px; margin: 0 auto; }

.mobile-sheet { border-radius: 16px 16px 0 0; box-shadow: 0 -8px 28px rgba(30, 43, 38, .12); }
.sheet-item { border-color: var(--line); border-radius: 8px; background: #fff; }
.sheet-item.active { background: var(--mint); border-color: #cbded0; }

@media (max-width: 960px) {
  .shell { padding-left: 72px; }
  .sidebar { width: 72px; padding: 24px 9px 16px; }
  .brand { padding: 0 0 30px; }
  .nav-item { padding: 10px 0; }
  .topbar { margin: 0 20px; }
  .content { padding: 28px 20px 56px; }
}

@media (max-width: 768px) {
  .shell { padding-left: 0; }
  .topbar { top: 0; height: 58px; margin: 0 16px; padding: 0; background: var(--app-bg); }
  .topbar-title h2 { font-size: 13px; }
  .topbar-date { display: none; }
  .topbar .user { display: flex; }
  .menu-btn, .logout { border: 1px solid var(--line); border-radius: 8px; background: #fff; }
  .content { padding: 24px 16px calc(90px + env(safe-area-inset-bottom)); }
  .mobile-nav { left: 0; right: 0; bottom: 0; padding: 8px 8px calc(8px + env(safe-area-inset-bottom)); border: 0; border-top: 1px solid var(--line); border-radius: 0; background: #fff; box-shadow: none; backdrop-filter: none; }
  .mnav-item { border-radius: 8px; }
  .mnav-item.active { color: var(--brand); background: var(--mint); }
}
</style>
