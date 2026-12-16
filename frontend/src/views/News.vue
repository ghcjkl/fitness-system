<template>
  <div class="news-page">
    <section class="search-hero">
      <span class="hero-eyebrow">HEALTH JOURNAL</span>
      <h1>健康资讯</h1>
      <p>从运动、饮食到日常作息，找到值得读的健康知识。</p>
      <div class="search-box">
        <el-input
          v-model="keyword"
          placeholder="搜索感兴趣的健康话题、文章或来源"
          clearable
          @keyup.enter="search"
          @clear="search"
        />
        <el-button type="primary" @click="search">搜索</el-button>
      </div>
    </section>

    <div class="feed-head"><strong>{{ keyword.trim() ? '搜索结果' : '最新文章' }}</strong><span>共 {{ total }} 篇</span></div>

    <div v-loading="loading" class="news-list">
      <article v-for="item in list" :key="item.id" class="news-row"
        role="button" tabindex="0" @click="openDetail(item)" @keydown.enter="openDetail(item)" @keydown.space.prevent="openDetail(item)">
        <div class="news-main">
          <h3 class="news-title">{{ item.title }}</h3>
          <img v-if="item.cover" :src="item.cover" class="news-cover" alt="" />
          <p v-if="item.summary" class="news-summary">{{ item.summary }}</p>
          <div class="news-meta"><span>{{ item.source || '健康资讯' }}</span><span>{{ formatDate(item.publishTime) }}</span><span class="read-more">阅读全文 →</span></div>
        </div>
      </article>
      <el-empty v-if="!loading && !list.length" description="没有找到相关资讯" :image-size="70" />
    </div>

    <el-pagination
      v-if="total > pageSize"
      background
      layout="prev, pager, next"
      :total="total"
      :page-size="pageSize"
      v-model:current-page="page"
      @current-change="load"
      class="pager"
    />

    <el-dialog v-model="visible" :title="current.title || '资讯详情'" width="680px" class="news-dialog">
      <div class="detail">
        <p class="detail-meta">{{ current.source || '系统资讯' }} · {{ formatDate(current.publishTime) }}</p>
        <img v-if="current.cover" :src="current.cover" class="detail-cover" alt="" />
        <p class="detail-text">{{ current.content }}</p>
      </div>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { getPublicNewsPage } from '../api/news'

const keyword = ref('')
const list = ref([])
const total = ref(0)
const page = ref(1)
const pageSize = 8
const loading = ref(false)
const visible = ref(false)
const current = ref({})

const load = async () => {
  loading.value = true
  try {
    const res = await getPublicNewsPage({
      pageNum: page.value,
      pageSize,
      keyword: keyword.value.trim() || undefined
    })
    list.value = res.data.records || []
    total.value = res.data.total || 0
  } catch (e) {
    ElMessage.error(e.message || '加载失败')
  } finally {
    loading.value = false
  }
}

const search = () => {
  page.value = 1
  load()
}

const openDetail = (item) => {
  current.value = item
  visible.value = true
}

const formatDate = (value) => (value ? String(value).replace('T', ' ').slice(0, 10) : '')

onMounted(load)
</script>

<style scoped>
.news-page {
  max-width: 1000px;
  margin: 0 auto;
}

.page-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
  margin-bottom: 18px;
}

.page-title {
  margin: 0;
  font-size: 22px;
  font-weight: 700;
  letter-spacing: -0.02em;
  color: var(--ink);
}

.page-sub {
  margin-top: 6px;
  font-size: 13px;
  color: var(--muted);
}

.search-box {
  display: flex;
  gap: 10px;
}

.search-box :deep(.el-input) {
  width: 280px;
}

.news-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
  min-height: 120px;
}

.news-row {
  display: flex;
  align-items: flex-start;
  gap: 18px;
  padding: 20px 22px;
  border: 1px solid var(--line);
  border-radius: 14px;
  background: var(--surface);
  cursor: pointer;
  transition: border-color 0.18s ease, background 0.18s ease;
}

.news-row:hover {
  border-color: #cadbce;
  background: #fbfcfa;
}

.news-main {
  flex: 1;
  min-width: 0;
}

.news-meta {
  display: flex;
  gap: 14px;
  font-size: 12px;
  color: #9aa6a0;
}

.news-title {
  margin: 7px 0 6px;
  font-size: 17px;
  line-height: 1.45;
  color: var(--ink);
  letter-spacing: -0.01em;
}

.news-summary {
  font-size: 13px;
  line-height: 1.65;
  color: var(--muted);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.news-cover {
  width: 140px;
  height: 92px;
  flex-shrink: 0;
  border-radius: 10px;
  object-fit: cover;
  background: #eef4ec;
}

.pager {
  justify-content: center;
  margin-top: 20px;
}

.detail-meta {
  margin-bottom: 12px;
  font-size: 12px;
  color: var(--muted);
}

.detail-cover {
  width: 100%;
  max-height: 280px;
  object-fit: cover;
  border-radius: 12px;
  margin-bottom: 14px;
}

.detail-text {
  font-size: 14px;
  line-height: 1.85;
  color: var(--ink);
  white-space: pre-wrap;
}

/* 阅读页：用排版和留白建立层次 */
.news-page { max-width: 1120px; }
.page-head { align-items: flex-end; margin: 6px 0 30px; }
.eyebrow { display: block; color: var(--brand); font-size: 10.5px; font-weight: 700; letter-spacing: .15em; }
.page-title { margin-top: 13px; font-size: clamp(30px, 3vw, 40px); letter-spacing: -.04em; }
.page-sub { margin-top: 9px; color: #6d7e71; font-size: 14px; }
.issue-count { padding: 7px 11px; border: 1px solid #dce8dd; border-radius: 7px; color: var(--brand); font-size: 11px; white-space: nowrap; }
.news-toolbar { display: flex; align-items: center; justify-content: space-between; gap: 20px; margin-bottom: 16px; padding: 18px 21px; border: 1px solid var(--line); border-radius: 12px; background: #fff; }
.toolbar-copy { display: flex; align-items: baseline; gap: 12px; }
.toolbar-copy strong { color: var(--ink); font-size: 15px; }
.toolbar-copy span { color: var(--muted); font-size: 11.5px; }
.search-box :deep(.el-input) { width: 270px; }
.search-box :deep(.el-button) { min-width: 68px; }
.news-list { gap: 0; border: 1px solid var(--line); border-radius: 14px; overflow: hidden; background: #fff; }
.news-row { align-items: center; gap: 20px; padding: 25px 29px; border: 0; border-radius: 0; background: #fff; }
.news-row + .news-row { border-top: 1px solid var(--line); }
.news-row:hover { border-color: var(--line); background: #f8faf7; }
.news-row:focus-visible { outline: 2px solid var(--brand); outline-offset: -3px; }
.news-row.featured { min-height: 245px; padding: 34px 38px; background: #eff5ed; }
.news-row.featured:hover { background: #eaf2e9; }
.news-index { align-self: flex-start; min-width: 34px; color: #8ba592; font-size: 12px; font-weight: 700; font-variant-numeric: tabular-nums; }
.featured .news-index { color: var(--brand); }
.news-meta { gap: 10px; color: #718677; font-size: 11px; }
.news-meta span + span::before { content: '/'; margin-right: 10px; color: #b9cbbd; }
.news-title { margin: 8px 0; max-width: 640px; font-size: 18px; line-height: 1.45; letter-spacing: -.025em; }
.featured .news-title { max-width: 630px; font-size: clamp(22px, 2.2vw, 29px); }
.news-summary { max-width: 690px; margin: 0; font-size: 12.5px; }
.featured .news-summary { font-size: 13px; }
.read-more { display: inline-flex; align-items: center; gap: 5px; margin-top: 14px; color: var(--brand); font-size: 11.5px; font-weight: 700; }
.news-cover { width: 156px; height: 102px; border-radius: 8px; }
.featured .news-cover { width: 230px; height: 160px; }
.pager { margin-top: 22px; }
.detail-meta { padding-bottom: 13px; border-bottom: 1px solid var(--line); }
.detail-text { line-height: 1.95; }

@media (max-width: 768px) {
  .page-head {
    align-items: stretch;
  }

  .search-box :deep(.el-input) {
    width: 100%;
  }

  .search-box {
    width: 100%;
  }

  .news-row {
    padding: 16px;
    gap: 12px;
  }

  .news-cover {
    width: 92px;
    height: 70px;
  }

  .news-title {
    font-size: 15.5px;
  }
  .page-head { margin-bottom: 20px; }
  .page-title { font-size: 29px; }
  .news-toolbar { align-items: stretch; flex-direction: column; gap: 14px; padding: 16px; }
  .toolbar-copy { justify-content: space-between; }
  .news-row, .news-row.featured { min-height: 0; gap: 11px; padding: 19px 15px; }
  .news-index { min-width: 25px; }
  .featured .news-title { font-size: 19px; }
  .featured .news-cover { width: 92px; height: 70px; }
  .read-more { margin-top: 9px; }
  .news-dialog { width: calc(100% - 28px) !important; }
}

/* 顶部搜索、下方文章流 */
.news-page { max-width: 1100px; }
.search-hero { display: flex; flex-direction: column; align-items: flex-start; max-width: 860px; min-height: 0; margin: 0 auto; padding: 5px 0 18px; border-bottom: 1px solid var(--line); border-radius: 0; background: transparent; color: var(--ink); text-align: left; }
.hero-eyebrow { color: var(--brand); font-size: 10.5px; font-weight: 700; letter-spacing: .16em; }
.search-hero h1 { margin: 7px 0 4px; color: var(--ink); font-size: clamp(27px, 2.8vw, 32px); font-weight: 700; letter-spacing: -.04em; }
.search-hero p { margin: 0; color: var(--muted); font-size: 13px; }
.search-box { width: min(100%, 710px); margin-top: 16px; gap: 8px; }
.search-box :deep(.el-input) { width: 100%; }
.search-box :deep(.el-input__wrapper) { min-height: 42px; padding: 0 15px; border-radius: 8px; background: #fff; box-shadow: 0 0 0 1px #dce5dc inset; }
.search-box :deep(.el-input__wrapper.is-focus) { box-shadow: 0 0 0 1px var(--brand) inset; }
.search-box :deep(.el-button) { min-width: 78px; min-height: 42px; border: 1px solid var(--brand); border-radius: 8px; background: var(--brand); color: #fff; font-weight: 600; }
.search-box :deep(.el-button:hover) { border-color: #245c46; background: #245c46; color: #fff; }
.feed-head { display: flex; align-items: baseline; justify-content: space-between; max-width: 860px; margin: 15px auto 0; padding: 0 0 10px; border-bottom: 1px solid var(--line); }
.feed-head strong { color: var(--ink); font-size: 17px; }
.feed-head span { color: var(--muted); font-size: 12px; }
.news-list { display: block; max-width: 860px; min-height: 130px; margin: 0 auto; border: 0; border-radius: 0; overflow: visible; background: transparent; }
.news-row { display: block; padding: 16px 0 18px; border: 0; border-bottom: 1px solid var(--line); border-radius: 0; background: transparent; }
.news-row + .news-row { border-top: 0; }
.news-row:hover { border-color: var(--line); background: transparent; }
.news-row:focus-visible { outline-offset: 3px; }
.news-main { width: 100%; }
.news-title { max-width: none; margin: 0 0 8px; color: #182a20; font-size: 18px; font-weight: 600; line-height: 1.45; letter-spacing: -.02em; }
.news-row:hover .news-title { color: var(--brand); }
.news-cover { display: block; width: min(100%, 280px); height: 150px; margin: 0 0 8px; border-radius: 6px; object-fit: cover; background: #eaf0e9; }
.news-summary { max-width: 760px; margin: 0 0 7px; color: #65766a; font-size: 12px; line-height: 1.55; -webkit-line-clamp: 1; }
.news-meta { display: flex; align-items: center; gap: 18px; color: #88988d; font-size: 11.5px; }
.news-meta span + span::before { content: none; }
.news-meta .read-more { margin: 0 0 0 auto; color: var(--brand); font-size: 11.5px; font-weight: 600; }
.pager { max-width: 860px; margin: 18px auto 0; }

@media (max-width: 768px) {
  .search-hero { min-height: 0; padding: 3px 0 16px; border-radius: 0; }
  .search-hero h1 { font-size: 27px; }
  .search-hero p { font-size: 12px; line-height: 1.6; }
  .search-box { margin-top: 14px; }
  .search-box :deep(.el-button) { min-width: 68px; }
  .feed-head { margin-top: 14px; }
  .news-row { padding: 15px 0 17px; }
  .news-title { font-size: 16px; }
  .news-cover { width: min(100%, 245px); height: 132px; }
}
</style>
