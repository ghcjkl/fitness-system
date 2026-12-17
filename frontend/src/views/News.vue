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

    <div class="feed-head"><strong>{{ submittedKeyword ? '搜索结果' : '最新文章' }}</strong><span>共 {{ total }} 篇</span></div>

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
      :current-page="page"
      @update:current-page="changePage"
      class="pager"
    />

    <NewsDetail v-model="visible" :article="current" />
  </div>
</template>

<script setup>
import NewsDetail from '../components/NewsDetail.vue'
import { formatDate } from '../utils/format'
import { ref, onMounted, onBeforeUnmount } from 'vue'
import { ElMessage } from 'element-plus'
import { getPublicNewsPage } from '../api/news'

const keyword = ref('')
const submittedKeyword = ref('')
const list = ref([])
const total = ref(0)
const page = ref(1)
const pageSize = 8
const loading = ref(false)
const visible = ref(false)
const current = ref({})
let activeRequest

const load = async () => {
  activeRequest?.abort()
  const request = new AbortController()
  activeRequest = request
  loading.value = true
  try {
    const res = await getPublicNewsPage({
      pageNum: page.value,
      pageSize,
      keyword: submittedKeyword.value || undefined
    }, request.signal)
    if (request.signal.aborted) return
    list.value = res.data.records || []
    total.value = res.data.total || 0
  } catch (e) {
    if (!request.signal.aborted) ElMessage.error(e.message || '加载失败')
  } finally {
    if (activeRequest === request) loading.value = false
  }
}

const search = () => {
  const nextKeyword = keyword.value.trim()
  if (submittedKeyword.value !== nextKeyword) {
    list.value = []
    total.value = 0
  }
  submittedKeyword.value = nextKeyword
  page.value = 1
  load()
}

const changePage = (nextPage) => {
  if (page.value === nextPage) return
  page.value = nextPage
  load()
}

const openDetail = (item) => {
  current.value = item
  visible.value = true
}

onMounted(load)
onBeforeUnmount(() => activeRequest?.abort())
</script>

<style scoped>
.news-page {
  max-width: 1100px;
  margin: 0 auto;
}

.search-hero {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  max-width: 860px;
  margin: 0 auto;
  padding: 5px 0 18px;
  border-bottom: 1px solid var(--line);
  color: var(--ink);
  text-align: left;
}

.hero-eyebrow {
  color: var(--brand);
  font-size: 10.5px;
  font-weight: 700;
  letter-spacing: .16em;
}

.search-hero h1 {
  margin: 7px 0 4px;
  color: var(--ink);
  font-size: clamp(27px, 2.8vw, 32px);
  font-weight: 700;
  letter-spacing: -.04em;
}

.search-hero p {
  margin: 0;
  color: var(--muted);
  font-size: 13px;
}

.search-box {
  display: flex;
  width: min(100%, 710px);
  margin-top: 16px;
  gap: 8px;
}

.search-box :deep(.el-input) {
  width: 100%;
}

.search-box :deep(.el-input__wrapper) {
  min-height: 42px;
  padding: 0 15px;
  border-radius: 8px;
  background: #fff;
  box-shadow: 0 0 0 1px #dce5dc inset;
}

.search-box :deep(.el-input__wrapper.is-focus) {
  box-shadow: 0 0 0 1px var(--brand) inset;
}

.search-box :deep(.el-button) {
  min-width: 78px;
  min-height: 42px;
  border: 1px solid var(--brand);
  border-radius: 8px;
  background: var(--brand);
  color: #fff;
  font-weight: 600;
}

.search-box :deep(.el-button:hover) {
  border-color: #245c46;
  background: #245c46;
  color: #fff;
}

.feed-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  max-width: 860px;
  margin: 15px auto 0;
  padding: 0 0 10px;
  border-bottom: 1px solid var(--line);
}

.feed-head strong {
  color: var(--ink);
  font-size: 17px;
}

.feed-head span {
  color: var(--muted);
  font-size: 12px;
}

.news-list {
  max-width: 860px;
  min-height: 130px;
  margin: 0 auto;
}

.news-row {
  cursor: pointer;
  padding: 16px 0 18px;
  border-bottom: 1px solid var(--line);
}

.news-row:focus-visible {
  outline: 2px solid var(--brand);
  outline-offset: 3px;
}

.news-title {
  margin: 0 0 8px;
  color: #182a20;
  font-size: 18px;
  font-weight: 600;
  line-height: 1.45;
  letter-spacing: -.02em;
}

.news-row:hover .news-title {
  color: var(--brand);
}

.news-cover {
  display: block;
  width: min(100%, 280px);
  height: 150px;
  margin: 0 0 8px;
  border-radius: 6px;
  object-fit: cover;
  background: #eaf0e9;
}

.news-summary {
  max-width: 760px;
  margin: 0 0 7px;
  color: #65766a;
  font-size: 12px;
  line-height: 1.55;
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 1;
  overflow: hidden;
}

.news-meta {
  display: flex;
  align-items: center;
  gap: 18px;
  color: #88988d;
  font-size: 11.5px;
}

.news-meta .read-more {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  margin: 0 0 0 auto;
  color: var(--brand);
  font-size: 11.5px;
  font-weight: 600;
}

.pager {
  justify-content: center;
  max-width: 860px;
  margin: 18px auto 0;
}

@media (max-width: 768px) {
  .search-hero {
    padding: 3px 0 16px;
  }
  .search-hero h1 {
    font-size: 27px;
  }
  .search-hero p {
    font-size: 12px;
    line-height: 1.6;
  }
  .search-box {
    margin-top: 14px;
  }
  .search-box :deep(.el-button) {
    min-width: 68px;
  }
  .feed-head {
    margin-top: 14px;
  }
  .news-row {
    padding: 15px 0 17px;
  }
  .news-title {
    font-size: 16px;
  }
  .news-cover {
    width: min(100%, 245px);
    height: 132px;
  }
}

</style>
