<template>
  <div class="kb-page">
    <section class="kb-hero">
      <div class="hero-copy">
        <span class="hero-badge">RAG · 知识增强</span>
        <h2>AI 知识库</h2>
        <p>上传 Markdown / Word / TXT 文档，自动解析、切块并向量化，AI 问答与方案生成会实时检索这里的内容。</p>
      </div>
      <div class="hero-stats">
        <div class="stat">
          <strong>{{ docTotal }}</strong>
          <span>文档</span>
        </div>
        <div class="stat">
          <strong>{{ chunkTotal }}</strong>
          <span>知识块</span>
        </div>
      </div>
    </section>

    <section class="kb-card">
      <div class="card-head">
        <div>
          <h3>上传新知识</h3>
          <p>按标题分节切块，单块约 320 字，相邻块保留重叠，便于召回。</p>
        </div>
      </div>

      <el-upload
        ref="uploadRef"
        drag
        class="kb-upload"
        accept=".md,.markdown,.txt,.docx"
        :auto-upload="false"
        :limit="1"
        :on-change="onFileChange"
        :on-remove="onRemove"
        :on-exceed="onExceed"
      >
        <div class="upload-inner">
          <div class="upload-icon">📄</div>
          <p class="upload-title">拖拽文件到此处，或点击选择</p>
          <p class="upload-tip">支持 .md / .docx / .txt，单个文件不超过 50MB</p>
        </div>
      </el-upload>

      <div class="upload-actions">
        <el-input
          v-model="title"
          maxlength="100"
          clearable
          placeholder="文档标题（可选，默认取一级标题或文件名）"
        />
        <el-button type="primary" :loading="uploading" @click="submitUpload">
          上传并解析
        </el-button>
      </div>
    </section>

    <section class="kb-card">
      <div class="card-head">
        <div>
          <h3>文档列表</h3>
          <p>删除文档会同时移除其全部知识块，并触发检索索引重建。</p>
        </div>
        <div class="table-tools">
          <el-input
            v-model="keyword"
            class="kb-search"
            placeholder="搜索文档标题或文件名"
            maxlength="100"
            clearable
            @clear="handleSearch"
            @keyup.enter="handleSearch"
          />
          <el-button type="primary" plain @click="handleSearch">搜索</el-button>
          <el-button link type="primary" @click="loadDocuments">刷新</el-button>
        </div>
      </div>

      <el-table :data="docs" v-loading="loading" stripe empty-text="暂无匹配的文档">
        <el-table-column prop="id" label="ID" width="64" />
        <el-table-column label="文档" min-width="220">
          <template #default="{ row }">
            <div class="doc-title">{{ row.title }}</div>
            <div class="doc-file">{{ row.filename }}</div>
          </template>
        </el-table-column>
        <el-table-column label="类型" width="84">
          <template #default="{ row }">
            <el-tag size="small" effect="plain">{{ (row.fileType || '-').toUpperCase() }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="chunkCount" label="知识块" width="88" />
        <el-table-column label="状态" width="92">
          <template #default="{ row }">
            <el-tag :type="row.status === 'ready' ? 'success' : 'info'" size="small">
              {{ row.status === 'ready' ? '已就绪' : row.status }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createdAt" label="上传时间" width="160" />
        <el-table-column label="操作" width="150">
          <template #default="{ row }">
            <el-button link type="primary" @click="openChunks(row)">查看切块</el-button>
            <el-button link type="danger" @click="removeDoc(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-pagination
        v-if="total > pageSize"
        background
        layout="prev, pager, next"
        :total="total"
        :page-size="pageSize"
        v-model:current-page="page"
        class="kb-pager"
        @current-change="loadDocuments"
      />
    </section>

    <el-drawer v-model="drawer" :title="drawerTitle" size="480px">
      <div v-loading="chunksLoading" class="chunk-list">
        <div v-for="chunk in chunks" :key="chunk.seq" class="chunk-item">
          <div class="chunk-head">
            <span>#{{ chunk.seq + 1 }}</span>
            <em>{{ chunk.title }}</em>
          </div>
          <p>{{ chunk.content }}</p>
        </div>
        <el-empty v-if="!chunksLoading && !chunks.length" description="暂无切块" />
      </div>
    </el-drawer>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  deleteKnowledge,
  knowledgeChunks,
  knowledgeDocuments,
  uploadKnowledge
} from '../api/knowledge'

const uploadRef = ref()
const docs = ref([])
const total = ref(0)
const docTotal = ref(0)
const chunkTotal = ref(0)
const page = ref(1)
const pageSize = 10
const loading = ref(false)
const uploading = ref(false)
const file = ref(null)
const title = ref('')
const keyword = ref('')
const appliedKeyword = ref('')

const drawer = ref(false)
const currentDoc = ref(null)
const chunks = ref([])
const chunksLoading = ref(false)
const drawerTitle = computed(() => currentDoc.value?.title || '切块预览')

const loadDocuments = async () => {
  loading.value = true
  try {
    const res = await knowledgeDocuments({
      pageNum: page.value,
      pageSize,
      keyword: appliedKeyword.value || undefined
    })
    docs.value = res.data?.records || []
    total.value = res.data?.total || 0
    docTotal.value = res.data?.documentTotal ?? total.value
    chunkTotal.value = res.data?.chunkTotal || 0
  } catch (e) {
    ElMessage.error(e.message || '加载知识库失败')
  } finally {
    loading.value = false
  }
}

const handleSearch = () => {
  appliedKeyword.value = keyword.value.trim()
  page.value = 1
  loadDocuments()
}

const MAX_UPLOAD_SIZE = 50 * 1024 * 1024

const onFileChange = (uploadFile) => {
  if (uploadFile.raw.size > MAX_UPLOAD_SIZE) {
    ElMessage.warning('文件超过 50MB 限制，请压缩或拆分后再上传')
    uploadRef.value.clearFiles()
    file.value = null
    return
  }
  file.value = uploadFile.raw
}

const onRemove = () => {
  file.value = null
}

const onExceed = (files) => {
  uploadRef.value.clearFiles()
  uploadRef.value.handleStart(files[0])
}

const submitUpload = async () => {
  if (!file.value) return ElMessage.warning('请先选择要上传的文件')
  uploading.value = true
  try {
    const res = await uploadKnowledge(file.value, title.value.trim())
    const data = res.data || {}
    ElMessage.success(
      data.duplicated ? '该文件已存在，未重复导入' : `上传成功，生成 ${data.chunkCount} 个知识块`
    )
    uploadRef.value.clearFiles()
    file.value = null
    title.value = ''
    keyword.value = ''
    appliedKeyword.value = ''
    page.value = 1
    await loadDocuments()
  } catch (e) {
    ElMessage.error(e.message || '上传失败')
  } finally {
    uploading.value = false
  }
}

const openChunks = async (row) => {
  drawer.value = true
  chunksLoading.value = true
  currentDoc.value = row
  chunks.value = []
  try {
    const res = await knowledgeChunks(row.id)
    currentDoc.value = res.data?.document || row
    chunks.value = res.data?.chunks || []
  } catch (e) {
    ElMessage.error(e.message || '加载切块失败')
  } finally {
    chunksLoading.value = false
  }
}

const removeDoc = async (row) => {
  try {
    await ElMessageBox.confirm(
      `确定删除「${row.title}」吗？其 ${row.chunkCount} 个知识块会一并移除。`,
      '删除文档',
      { type: 'warning' }
    )
    await deleteKnowledge(row.id)
    ElMessage.success('已删除')
    if (docs.value.length === 1 && page.value > 1) page.value -= 1
    await loadDocuments()
  } catch (e) {
    if (e !== 'cancel') ElMessage.error(e.message || '删除失败')
  }
}

onMounted(loadDocuments)
</script>

<style scoped>
.kb-page {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.kb-hero {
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
  max-width: 620px;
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

.kb-card {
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

.table-tools {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-shrink: 0;
}

.kb-search {
  width: 240px;
}

.kb-upload :deep(.el-upload-dragger) {
  padding: 26px 16px;
  border-radius: 18px;
  border: 1.5px dashed rgba(58, 125, 92, 0.28);
  background: linear-gradient(150deg, rgba(246, 251, 240, 0.9), rgba(255, 255, 255, 0.7));
  transition: border-color 0.2s ease, background 0.2s ease;
}

.kb-upload :deep(.el-upload-dragger:hover) {
  border-color: var(--brand-2);
  background: rgba(238, 247, 230, 0.9);
}

.upload-icon {
  font-size: 26px;
  margin-bottom: 6px;
}

.upload-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--brand);
}

.upload-tip {
  margin-top: 4px;
  font-size: 12px;
  color: var(--muted);
}

.upload-actions {
  display: flex;
  gap: 12px;
  margin-top: 16px;
}

.upload-actions .el-input {
  max-width: 420px;
}

.doc-title {
  font-size: 13.5px;
  font-weight: 600;
  color: #1d3b2d;
}

.doc-file {
  margin-top: 2px;
  font-size: 11.5px;
  color: var(--muted);
}

.kb-pager {
  margin-top: 16px;
  justify-content: flex-end;
}

.chunk-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
  min-height: 120px;
}

.chunk-item {
  padding: 14px 16px;
  border-radius: 14px;
  background: #f7faf3;
  border: 1px solid rgba(58, 125, 92, 0.1);
}

.chunk-head {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
}

.chunk-head span {
  padding: 1px 7px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 600;
  color: var(--brand);
  background: rgba(200, 241, 105, 0.4);
}

.chunk-head em {
  font-style: normal;
  font-size: 12.5px;
  font-weight: 600;
  color: #2d4b3b;
}

.chunk-item p {
  font-size: 12.5px;
  line-height: 1.75;
  color: #4a5d52;
  white-space: pre-wrap;
}

@media (max-width: 720px) {
  .kb-hero {
    flex-direction: column;
    align-items: flex-start;
    padding: 18px 16px;
  }

  .hero-copy h2 {
    font-size: 21px;
  }

  .hero-stats {
    width: 100%;
  }

  .stat {
    flex: 1;
    min-width: 0;
  }

  .kb-card {
    padding: 16px;
    border-radius: 18px;
  }

  .card-head {
    flex-direction: column;
    align-items: stretch;
    gap: 10px;
  }

  .table-tools {
    flex-wrap: wrap;
  }

  .kb-search {
    width: 100%;
  }

  .upload-actions {
    flex-direction: column;
  }

  .upload-actions .el-input {
    max-width: none;
  }

  .kb-pager {
    justify-content: center;
  }
}

.kb-hero, .kb-card { border: 1px solid var(--line); border-radius: 14px; background: #fff; box-shadow: none; backdrop-filter: none; }
.hero-badge { border-radius: 5px; color: var(--brand); background: var(--mint); }
.stat { border-color: var(--line); border-radius: 8px; background: #f8faf7; }
.kb-upload :deep(.el-upload-dragger) { border-radius: 9px; border-color: #cbd9ce; background: #fbfcfa; }
.kb-upload :deep(.el-upload-dragger:hover) { background: #f5f8f5; }
</style>
