<template>
  <div class="news-manage-page">
    <header class="manage-head"><div><span class="eyebrow">EDITOR / 内容管理</span><h2>资讯管理</h2><p>整理并发布健康资讯，内容会展示在首页和资讯页。</p></div><span class="manage-count">共 {{ total }} 篇</span></header>
    <el-card class="manage-card" shadow="never">
      <template #header>
        <div class="card-head">
          <b>内容列表</b>
          <span>搜索、编辑和管理已创建的文章</span>
        </div>
      </template>

      <div class="toolbar">
        <el-input v-model="keyword" placeholder="搜索标题 / 摘要 / 来源" clearable class="tool-input"
          @keyup.enter="handleSearch" />
        <el-select v-model="status" placeholder="全部状态" clearable class="tool-select" @change="handleSearch">
          <el-option label="已发布" :value="1" />
          <el-option label="已下架" :value="0" />
        </el-select>
        <el-button type="primary" @click="handleSearch">搜索</el-button>
        <el-button @click="reset">重置</el-button>
        <el-button type="primary" class="create-btn" @click="openCreate">＋ 新增资讯</el-button>
      </div>

      <el-table :data="list" v-loading="loading" border stripe class="news-table">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column label="标题" min-width="280">
          <template #default="{ row }">
            <div class="title-cell">{{ row.title }}</div>
            <div class="summary-cell">{{ row.summary || '-' }}</div>
          </template>
        </el-table-column>
        <el-table-column prop="source" label="来源" width="130" />
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag size="small" :type="row.status === 1 ? 'success' : 'info'">
              {{ row.status === 1 ? '已发布' : '已下架' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="发布时间" width="160">
          <template #default="{ row }">{{ formatTime(row.publishTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="150" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button link type="danger" @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <!-- 手机端卡片列表：表格在窄屏隐藏，避免横向挤压 -->
      <div class="news-cards" v-loading="loading">
        <article v-for="row in list" :key="row.id" class="nmc">
          <div class="nmc-head">
            <b>{{ row.title }}</b>
            <el-tag size="small" :type="row.status === 1 ? 'success' : 'info'">
              {{ row.status === 1 ? '已发布' : '已下架' }}
            </el-tag>
          </div>
          <p class="nmc-summary">{{ row.summary || '暂无摘要' }}</p>
          <div class="nmc-meta">
            <span>{{ row.source || '未标注来源' }}</span>
            <span>{{ formatTime(row.publishTime) }}</span>
          </div>
          <div class="nmc-actions">
            <el-button size="small" @click="openEdit(row)">编辑</el-button>
            <el-button size="small" type="danger" plain @click="remove(row)">删除</el-button>
          </div>
        </article>
        <el-empty v-if="!loading && !list.length" description="暂无资讯" :image-size="60" />
      </div>

      <el-pagination v-if="total > 0" v-model:current-page="pageNum" v-model:page-size="pageSize"
        :total="total" :page-sizes="[10, 20, 50]" layout="total, sizes, prev, pager, next"
        class="news-pager" @current-change="load" @size-change="load" />
    </el-card>

    <el-dialog v-model="dialogVisible" :title="form.id ? '编辑资讯' : '新增资讯'" width="680px" destroy-on-close>
      <el-form :model="form" label-width="70px">
        <el-form-item label="标题">
          <el-input v-model="form.title" maxlength="120" show-word-limit placeholder="例如：每周 150 分钟运动怎么拆分" />
        </el-form-item>
        <el-form-item label="来源">
          <el-input v-model="form.source" maxlength="60" placeholder="例如：中国营养学会" />
        </el-form-item>
        <el-form-item label="摘要">
          <el-input v-model="form.summary" type="textarea" :rows="2" maxlength="255"
            placeholder="列表展示的一句话摘要，留空则自动取正文首段" />
        </el-form-item>
        <el-form-item label="正文">
          <el-input v-model="form.content" type="textarea" :rows="9"
            placeholder="支持换行，空行会分段展示" />
        </el-form-item>
        <el-form-item label="封面">
          <div class="cover-row">
            <el-upload :auto-upload="false" :show-file-list="false" accept=".jpg,.jpeg,.png,.webp"
              :on-change="onCoverChange">
              <el-button :loading="uploadingCover">{{ form.cover ? '重新上传' : '上传封面' }}</el-button>
            </el-upload>
            <template v-if="form.cover">
              <img :src="form.cover" class="cover-preview" alt="封面" />
              <el-button link type="danger" @click="form.cover = ''">移除</el-button>
            </template>
            <span class="cover-tip">选填，jpg / png / webp，不超过 5MB</span>
          </div>
        </el-form-item>
        <el-form-item label="状态">
          <el-radio-group v-model="form.status">
            <el-radio :value="1">发布</el-radio>
            <el-radio :value="0">下架</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getNewsPage, createNews, updateNews, deleteNews, uploadNewsCover } from '../api/news'

const list = ref([])
const total = ref(0)
const pageNum = ref(1)
const pageSize = ref(10)
const keyword = ref('')
const status = ref(null)
const loading = ref(false)

const dialogVisible = ref(false)
const saving = ref(false)
const uploadingCover = ref(false)
const form = ref(emptyForm())

function emptyForm() {
  return { id: null, title: '', summary: '', content: '', cover: '', source: '', status: 1 }
}

const formatTime = (v) => (v ? String(v).replace('T', ' ').slice(0, 16) : '-')

const load = async () => {
  loading.value = true
  try {
    const res = await getNewsPage({
      pageNum: pageNum.value,
      pageSize: pageSize.value,
      keyword: keyword.value.trim() || undefined,
      status: status.value === null || status.value === '' ? undefined : status.value
    })
    list.value = res.data?.records || []
    total.value = res.data?.total || 0
  } catch (e) {
    ElMessage.error(e.message || '加载资讯失败')
  } finally {
    loading.value = false
  }
}

const handleSearch = () => {
  pageNum.value = 1
  load()
}

const reset = () => {
  keyword.value = ''
  status.value = null
  pageNum.value = 1
  load()
}

const openCreate = () => {
  form.value = emptyForm()
  dialogVisible.value = true
}

const openEdit = (row) => {
  form.value = { ...row }
  dialogVisible.value = true
}

const submit = async () => {
  if (!form.value.title.trim()) return ElMessage.warning('请填写标题')
  if (!form.value.content.trim()) return ElMessage.warning('请填写正文')
  saving.value = true
  try {
    if (form.value.id) {
      await updateNews(form.value.id, form.value)
      ElMessage.success('保存成功')
    } else {
      await createNews(form.value)
      ElMessage.success('发布成功')
    }
    dialogVisible.value = false
    await load()
  } catch (e) {
    ElMessage.error(e.message || '保存失败')
  } finally {
    saving.value = false
  }
}

const remove = async (row) => {
  try {
    await ElMessageBox.confirm(`确定删除「${row.title}」吗？`, '删除确认', { type: 'warning' })
    await deleteNews(row.id)
    ElMessage.success('已删除')
    if (list.value.length === 1 && pageNum.value > 1) pageNum.value -= 1
    await load()
  } catch (e) {
    if (e !== 'cancel') ElMessage.error(e.message || '删除失败')
  }
}

const onCoverChange = async (uploadFile) => {
  const raw = uploadFile?.raw
  if (!raw) return
  if (raw.size > 5 * 1024 * 1024) return ElMessage.warning('封面图不能超过 5MB')
  uploadingCover.value = true
  try {
    const res = await uploadNewsCover(raw)
    form.value.cover = res.data
    ElMessage.success('封面上传成功')
  } catch (e) {
    ElMessage.error(e.message || '封面上传失败')
  } finally {
    uploadingCover.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.news-manage-page { max-width: 1180px; margin: 0 auto; }
.manage-head { display: flex; align-items: flex-end; justify-content: space-between; gap: 18px; margin: 4px 0 26px; }
.eyebrow { color: var(--brand); font-size: 10.5px; font-weight: 700; letter-spacing: .15em; }
.manage-head h2 { margin: 10px 0 7px; color: var(--ink); font-size: 30px; letter-spacing: -.04em; }
.manage-head p { margin: 0; color: var(--muted); font-size: 13px; }
.manage-count { padding: 7px 11px; border: 1px solid #d8e5d8; border-radius: 7px; color: var(--brand); font-size: 11px; white-space: nowrap; }
.manage-card { border: 1px solid var(--line); border-radius: 14px; background: #fff; }
.manage-card :deep(.el-card__header) { padding: 20px 24px; border-bottom-color: var(--line); }
.manage-card :deep(.el-card__body) { padding: 22px 24px 24px; }
.card-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}
.card-head b { color: var(--ink); font-size: 16px; }
.card-head span { color: var(--muted); font-size: 11.5px; }

.toolbar {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 16px;
  flex-wrap: wrap;
}
.toolbar { padding: 14px; border: 1px solid var(--line); border-radius: 9px; background: #f8faf7; }
.news-table { --el-table-header-bg-color: #f7faf6; --el-table-row-hover-bg-color: #f8faf7; border: 1px solid var(--line); border-radius: 9px; overflow: hidden; }
.news-table :deep(th.el-table__cell) { color: #65796a; font-size: 11.5px; font-weight: 600; }
.news-table :deep(td.el-table__cell) { color: var(--ink-soft); }

.tool-input {
  width: 240px;
}

.tool-select {
  width: 140px;
}

.create-btn {
  margin-left: auto;
}

.news-cards {
  display: none;
}

.news-pager {
  margin-top: 16px;
  justify-content: flex-end;
}

.title-cell {
  font-weight: 600;
}

.summary-cell {
  margin-top: 2px;
  font-size: 12px;
  color: #7b8f82;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.cover-row {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.cover-preview {
  width: 96px;
  height: 64px;
  object-fit: cover;
  border-radius: 8px;
  border: 1px solid rgba(20, 53, 42, 0.1);
}

.cover-tip {
  font-size: 12px;
  color: #9aa6a0;
}

/* 手机端：工具栏铺满、表格换成卡片列表 */
@media (max-width: 768px) {
  .manage-head { margin-bottom: 18px; }
  .manage-head h2 { font-size: 25px; }
  .manage-count { display: none; }
  .manage-card :deep(.el-card__header) { padding: 17px; }
  .manage-card :deep(.el-card__body) { padding: 16px; }
  .toolbar { padding: 12px; }
  .tool-input,
  .tool-select {
    width: 100%;
  }

  .create-btn {
    margin-left: 0;
  }

  .toolbar :deep(.el-button) {
    flex: 1;
    margin-left: 0;
  }

  .news-table {
    display: none;
  }

  .news-cards {
    display: flex;
    flex-direction: column;
    gap: 10px;
  }

  .nmc {
    padding: 12px 14px;
    border: 1px solid var(--line);
    border-radius: 14px;
    background: #ffffff;
  }

  .nmc-head {
    display: flex;
    align-items: flex-start;
    justify-content: space-between;
    gap: 10px;
  }

  .nmc-head b {
    font-size: 13.5px;
    line-height: 1.5;
  }

  .nmc-summary {
    margin-top: 6px;
    font-size: 12px;
    line-height: 1.6;
    color: #7b8f82;
    display: -webkit-box;
    -webkit-line-clamp: 2;
    -webkit-box-orient: vertical;
    overflow: hidden;
  }

  .nmc-meta {
    display: flex;
    flex-wrap: wrap;
    gap: 4px 10px;
    margin-top: 8px;
    font-size: 11.5px;
    color: #9aa6a0;
  }

  .nmc-actions {
    display: flex;
    justify-content: flex-end;
    margin-top: 8px;
    padding-top: 8px;
    border-top: 1px dashed #e8efe2;
  }

  .news-pager {
    justify-content: center;
  }

  .news-pager :deep(.el-pagination__sizes) {
    display: none;
  }
}
</style>
