<template>
  <div class="report-page">
    <header class="page-head">
      <div>
        <span class="eyebrow">健康档案 · 报告</span>
        <h1>体检报告</h1>
        <p>归档报告、识别文字，并回看每次健康解读。</p>
      </div>
      <div class="stat"><strong>{{ list.length }}</strong><span>份已归档</span></div>
    </header>

    <div class="report-workspace">
    <section class="panel upload-panel">
      <div class="panel-head">
        <div>
          <h3>上传报告</h3>
          <p>支持 JPG / PNG 图片，上传后可以识别文字并生成解读</p>
        </div>
      </div>

      <div class="upload-body">
        <el-upload
          drag
          class="uploader"
          accept=".jpg,.jpeg,.png"
          :auto-upload="false"
          :show-file-list="false"
          :on-change="handleFileChange"
        >
          <div class="upload-inner">
            <span class="upload-icon"><app-icon name="upload" :size="24" /></span>
            <strong>{{ selected ? selected.name : '拖拽报告到这里，或点击选择文件' }}</strong>
            <span>{{ selected ? formatSize(selected.size) + ' · 点击可重新选择' : '支持 JPG / PNG，单个不超过 10MB' }}</span>
          </div>
        </el-upload>

        <div class="upload-meta">
          <el-date-picker
            v-model="reportDate"
            type="date"
            placeholder="体检日期（选填）"
            value-format="YYYY-MM-DD"
            style="width:100%"
          />
          <el-button type="primary" :loading="uploading" :disabled="!selected" @click="handleUpload">
            上传归档
          </el-button>
          <span class="hint">报告仅本人可见，可随时删除</span>
        </div>
      </div>
    </section>

    <section class="panel list-panel">
      <div class="panel-head">
        <div>
          <h3>我的报告</h3>
          <p>按上传时间倒序排列</p>
        </div>
        <button class="refresh" type="button" title="刷新" @click="load">
          <app-icon name="refresh" :size="17" />
        </button>
      </div>

      <div v-loading="loading" class="report-grid">
        <article v-for="item in list" :key="item.id" class="report-card">
          <div class="file-badge" :class="item.fileType === 'pdf' ? 'is-pdf' : 'is-img'">
            <app-icon :name="item.fileType === 'pdf' ? 'file' : 'image'" :size="21" />
            <span>{{ (item.fileType || '').toUpperCase() }}</span>
          </div>
          <div class="file-main">
            <strong :title="item.fileName">{{ item.fileName }}</strong>
            <div class="file-meta">
              <span>{{ item.reportDate || formatTime(item.createTime) }}</span>
              <em>{{ formatSize(item.fileSize) }}</em>
              <em class="ocr-state" :class="{ done: item.ocrText, failed: item.status === 'FAILED' }">{{ ocrStatus(item) }}</em>
            </div>
          </div>
          <div class="file-actions">
            <button type="button" title="OCR 识别" :disabled="recognizingId === item.id"
              @click="handleRecognize(item)">
              <app-icon name="ai" :size="17" />
              <span>{{ recognizingId === item.id ? '识别中' : item.status === 'FAILED' ? '重试识别' : '识别文字' }}</span>
            </button>
            <button type="button" title="预览" @click="openPreview(item)">
              <app-icon name="eye" :size="17" />
            </button>
            <button type="button" title="下载" @click="handleDownload(item)">
              <app-icon name="download" :size="17" />
            </button>
            <button type="button" class="danger" title="删除" @click="handleDelete(item)">
              <app-icon name="trash" :size="17" />
            </button>
          </div>
        </article>
      </div>

      <el-empty v-if="!loading && !list.length" description="还没有上传体检报告，先归档第一份吧" :image-size="96" />
    </section>
    </div>

    <section class="panel history-panel">
      <div class="panel-head">
        <div>
          <h3>AI 解读历史</h3>
          <p>每次 AI 解读都会自动保存，最多显示最近 30 条</p>
        </div>
        <button class="refresh" type="button" title="刷新" @click="loadAnalyses">
          <app-icon name="refresh" :size="17" />
        </button>
      </div>

      <div v-loading="analysisLoading" class="analysis-list">
        <article v-for="a in analyses" :key="a.id" class="analysis-item">
          <div class="analysis-main" @click="openAnalysis(a)">
            <strong>{{ a.reportName || '体检报告解读' }}</strong>
            <p>{{ summary(a.content) }}</p>
            <span>{{ formatTime(a.createTime) }}</span>
          </div>
          <div class="analysis-actions">
            <button type="button" title="查看" @click="openAnalysis(a)">
              <app-icon name="eye" :size="16" />
            </button>
            <button type="button" class="danger" title="删除" @click="removeAnalysis(a)">
              <app-icon name="trash" :size="16" />
            </button>
          </div>
        </article>
      </div>
      <el-empty v-if="!analysisLoading && !analyses.length" description="还没有 AI 解读记录，识别报告后点「AI 解读」试试" :image-size="80" />
    </section>

    <el-dialog
      v-model="previewVisible"
      :title="previewItem.fileName || '报告预览'"
      width="860px"
      class="preview-dialog"
      destroy-on-close
      @closed="revokePreview"
    >
      <div v-if="previewItem.fileType === 'pdf'" class="preview-box">
        <iframe :src="previewUrl" title="PDF 预览" />
      </div>
      <div v-else class="preview-box image-box">
        <img :src="previewUrl" :alt="previewItem.fileName" />
      </div>
      <template #footer>
        <el-button @click="previewVisible = false">关闭</el-button>
        <el-button type="primary" @click="handleDownload(previewItem)">下载文件</el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="ocrVisible"
      :title="ocrItem.fileName ? `识别结果 · ${ocrItem.fileName}` : '识别结果'"
      width="720px"
      destroy-on-close
    >
      <div v-if="ocrItem.ocrText" class="ocr-result">
        <p class="ocr-hint">已识别 {{ ocrItem.ocrText.length }} 个字符，可复制后用于健康分析</p>
        <pre class="ocr-text">{{ ocrItem.ocrText }}</pre>
        <div class="ocr-ai">
          <el-button type="primary" :loading="analyzing" @click="handleAnalyze">AI 解读</el-button>
          <span class="ocr-hint">结合健康档案分析异常指标，并给出饮食与运动建议</span>
        </div>
        <div v-if="analysis" class="ai-analysis">
          <h4>AI 解读</h4>
          <pre class="ocr-text analysis-text">{{ analysis }}</pre>
        </div>
      </div>
      <el-empty v-else description="暂无识别文本，点击卡片上的识别按钮重新识别" :image-size="80" />
      <template #footer>
        <el-button @click="ocrVisible = false">关闭</el-button>
        <el-button type="primary" :disabled="!ocrItem.ocrText" @click="copyOcrText">复制文本</el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="analysisVisible"
      :title="analysisItem.reportName ? `AI 解读 · ${analysisItem.reportName}` : 'AI 解读'"
      width="720px"
      destroy-on-close
    >
      <pre class="ocr-text analysis-text history-text">{{ analysisItem.content }}</pre>
      <template #footer>
        <el-button @click="analysisVisible = false">关闭</el-button>
        <el-button type="primary" @click="copyAnalysis">复制文本</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, onMounted, onBeforeUnmount } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { uploadReport, reportList, reportFile, deleteReport, recognizeReport, analyzeReport,
  analysisHistory, deleteReportAnalysis } from '../api/report'
import AppIcon from '../components/AppIcon.vue'

const list = ref([])
const loading = ref(false)
const uploading = ref(false)
const selected = ref(null)
const reportDate = ref('')

const recognizingId = ref(null)
const ocrVisible = ref(false)
const ocrItem = ref({})
const analyzing = ref(false)
const analysis = ref('')

const analyses = ref([])
const analysisLoading = ref(false)
const analysisVisible = ref(false)
const analysisItem = ref({})

const previewVisible = ref(false)
const previewItem = ref({})
const previewUrl = ref('')

// 报告文件需要带 token 请求，用 blob URL 预览/下载，关闭时释放
const revokePreview = () => {
  if (previewUrl.value) {
    URL.revokeObjectURL(previewUrl.value)
    previewUrl.value = ''
  }
}

const load = async () => {
  loading.value = true
  try {
    const res = await reportList()
    list.value = res.data || []
  } catch (e) {
    ElMessage.error(e.message || '报告加载失败')
  } finally {
    loading.value = false
  }
}

const handleFileChange = (uploadFile) => {
  const raw = uploadFile.raw
  if (!raw) return
  const ext = raw.name.substring(raw.name.lastIndexOf('.') + 1).toLowerCase()
  if (!['jpg', 'jpeg', 'png'].includes(ext)) {
    return ElMessage.warning('仅支持 JPG、JPEG、PNG 图片，PDF 请先转成图片再上传')
  }
  if (raw.size > 10 * 1024 * 1024) {
    return ElMessage.warning('文件不能超过 10MB')
  }
  selected.value = raw
}

const handleUpload = async () => {
  if (!selected.value) return
  uploading.value = true
  try {
    const res = await uploadReport(selected.value, reportDate.value)
    const report = res.data || {}
    if (report.status === 'FAILED') ElMessage.warning('报告已归档，文字识别失败，可在列表重试')
    else ElMessage.success(report.ocrText ? '报告上传并识别成功' : (res.msg || '报告已归档'))
    selected.value = null
    reportDate.value = ''
    await load()
  } catch (e) {
    ElMessage.error(e.message || '上传失败')
  } finally {
    uploading.value = false
  }
}

const ocrStatus = (item) => {
  if (item.status === 'FAILED') return '识别失败'
  if (item.ocrText) return '已识别'
  if (item.status === 'DONE') return '未识别到文字'
  return '未识别'
}

const handleRecognize = async (item) => {
  if (recognizingId.value) return
  recognizingId.value = item.id
  analysis.value = ''
  try {
    const res = await recognizeReport(item.id)
    Object.assign(item, res.data || {})
    ocrItem.value = item
    ocrVisible.value = true
    if (item.ocrText) ElMessage.success('识别完成')
    else ElMessage.warning('识别完成，但未识别到文字')
  } catch (e) {
    ElMessage.error(e.message || '识别失败')
    await load()
  } finally {
    recognizingId.value = null
  }
}

const handleAnalyze = async () => {
  if (!ocrItem.value.id || analyzing.value) return
  analyzing.value = true
  analysis.value = ''
  try {
    const res = await analyzeReport(ocrItem.value.id)
    analysis.value = (res.data && res.data.answer) || ''
    if (!analysis.value) ElMessage.warning('AI 未返回解读内容')
    else {
      ElMessage.success('解读完成，已保存到下方历史记录')
      loadAnalyses()
    }
  } catch (e) {
    ElMessage.error(e.message || 'AI 解读失败')
  } finally {
    analyzing.value = false
  }
}

const loadAnalyses = async () => {
  analysisLoading.value = true
  try {
    const res = await analysisHistory()
    analyses.value = res.data || []
  } catch (e) {
    ElMessage.error(e.message || '解读历史加载失败')
  } finally {
    analysisLoading.value = false
  }
}

const openAnalysis = (item) => {
  analysisItem.value = item
  analysisVisible.value = true
}

const copyAnalysis = async () => {
  try {
    await navigator.clipboard.writeText(analysisItem.value.content || '')
    ElMessage.success('已复制到剪贴板')
  } catch (e) {
    ElMessage.error('复制失败，请手动选择文本')
  }
}

const removeAnalysis = async (item) => {
  try {
    await ElMessageBox.confirm('确定删除这条解读记录吗？', '删除解读', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消'
    })
  } catch (e) {
    return
  }
  try {
    const res = await deleteReportAnalysis(item.id)
    ElMessage.success(res.msg || '已删除')
    await loadAnalyses()
  } catch (e) {
    ElMessage.error(e.message || '删除失败')
  }
}

const summary = (text) => {
  const flat = (text || '').replace(/\s+/g, ' ').trim()
  return flat.length > 90 ? `${flat.slice(0, 90)}…` : flat
}

const copyOcrText = async () => {
  try {
    await navigator.clipboard.writeText(ocrItem.value.ocrText || '')
    ElMessage.success('已复制到剪贴板')
  } catch (e) {
    ElMessage.error('复制失败，请手动选择文本')
  }
}

const openPreview = async (item) => {
  previewItem.value = item
  previewVisible.value = true
  revokePreview()
  try {
    const blob = await reportFile(item.id)
    previewUrl.value = URL.createObjectURL(blob)
  } catch (e) {
    ElMessage.error(e.message || '报告加载失败')
  }
}

const handleDownload = async (item) => {
  try {
    const blob = await reportFile(item.id)
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = item.fileName || 'report'
    a.click()
    URL.revokeObjectURL(url)
  } catch (e) {
    ElMessage.error(e.message || '下载失败')
  }
}

const handleDelete = async (item) => {
  try {
    await ElMessageBox.confirm(`确定删除「${item.fileName}」吗？删除后不可恢复。`, '删除报告', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消'
    })
  } catch (e) {
    return
  }
  try {
    const res = await deleteReport(item.id)
    ElMessage.success(res.msg || '报告已删除')
    await load()
  } catch (e) {
    ElMessage.error(e.message || '删除失败')
  }
}

const formatSize = (size) => {
  if (!size && size !== 0) return '-'
  if (size < 1024) return `${size} B`
  if (size < 1024 * 1024) return `${(size / 1024).toFixed(1)} KB`
  return `${(size / 1024 / 1024).toFixed(2)} MB`
}

import { formatTime } from '../utils/format'

onMounted(() => {
  load()
  loadAnalyses()
})
onBeforeUnmount(revokePreview)

</script>

<style scoped>
.report-page {
  max-width: 1060px;
  margin: 0 auto;
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.page-head { display: flex; align-items: flex-end; justify-content: space-between; gap: 20px; padding: 2px 0 6px; }
.eyebrow { color: var(--brand); font-size: 11px; font-weight: 600; letter-spacing: .1em; }
.page-head h1 { margin-top: 7px; color: var(--ink); font-size: 29px; letter-spacing: -.035em; }
.page-head p { margin-top: 6px; color: var(--muted); font-size: 13px; }

.panel {
  padding: 24px 26px 26px;
  border-radius: 14px;
  border: 1px solid var(--line);
  background: var(--surface);
  box-shadow: none;
}

.report-workspace { display: grid; grid-template-columns: minmax(300px, 360px) minmax(0, 1fr); align-items: stretch; gap: 18px; }
.report-workspace .panel { min-width: 0; }
.report-workspace .upload-panel { background: #f1f6ef; border-color: #dce8da; }
.report-workspace .upload-body { grid-template-columns: minmax(0, 1fr); gap: 18px; }
.report-workspace .uploader :deep(.el-upload-dragger) { min-height: 210px; display: grid; place-items: center; background: #fff; }
.report-workspace .upload-meta .el-button { width: 100%; min-height: 42px; }
.report-workspace .upload-meta .hint { text-align: left; }

.panel-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 18px;
}

.panel-head h3 {
  font-size: 18px;
  letter-spacing: -0.025em;
}

.panel-head p {
  margin-top: 4px;
  font-size: 12px;
  color: var(--muted);
}

.stat {
  display: flex;
  align-items: baseline;
  gap: 6px;
  padding: 8px 14px;
  border: 1px solid var(--line);
  border-radius: 9px;
  background: #fff;
  color: var(--brand-2);
}

.stat strong {
  font-size: 20px;
  line-height: 1;
  color: var(--brand);
}

.stat span {
  font-size: 11.5px;
  color: var(--ink-soft);
}

.upload-body {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 220px;
  gap: 16px;
}

.uploader :deep(.el-upload) {
  width: 100%;
}

.uploader :deep(.el-upload-dragger) {
  width: 100%;
  padding: 26px 20px;
  border: 1.5px dashed #cad8cd;
  border-radius: 9px;
  background: #fbfcfa;
  transition: border-color 0.2s ease, background 0.2s ease;
}

.uploader :deep(.el-upload-dragger:hover) {
  border-color: var(--brand-3);
  background: #f5f8f5;
}

.upload-inner {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  text-align: center;
}

.upload-icon {
  width: 42px;
  height: 42px;
  margin-bottom: 2px;
  display: grid;
  place-items: center;
  border-radius: 9px;
  background: var(--mint);
  color: var(--brand);
  box-shadow: none;
}

.upload-inner strong {
  max-width: 100%;
  font-size: 13.5px;
  color: var(--ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.upload-inner span {
  font-size: 11.5px;
  color: var(--muted);
}

.upload-meta {
  display: flex;
  flex-direction: column;
  gap: 10px;
  justify-content: center;
}

.upload-meta .hint {
  font-size: 11px;
  color: var(--muted);
  text-align: center;
}

.list-panel .panel-head {
  margin-bottom: 14px;
}

.refresh {
  width: 34px;
  height: 34px;
  display: grid;
  place-items: center;
  border-radius: 8px;
  border: 1px solid var(--line);
  background: #fff;
  color: var(--ink-soft);
  cursor: pointer;
  transition: color 0.18s ease, border-color 0.18s ease;
}

.refresh:hover {
  color: var(--brand-2);
  border-color: var(--brand-3);
}

.report-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 0;
  min-height: 40px;
}

.report-card {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 16px 4px;
  border-radius: 0;
  border: 0;
  border-bottom: 1px solid var(--line);
  background: #fff;
  transition: background 0.18s ease;
}

.report-card:hover {
  background: #fbfcfa;
}
.report-card:last-child { border-bottom: 0; }

.file-badge {
  flex-shrink: 0;
  width: 44px;
  height: 50px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 2px;
  border-radius: 10px;
  font-size: 9px;
  font-weight: 700;
  letter-spacing: 0.04em;
}

.file-badge.is-pdf {
  background: #fdeceb;
  color: #c0392b;
}

.file-badge.is-img {
  background: #e9f3e4;
  color: var(--brand-3);
}

.file-main {
  min-width: 0;
  flex: 1;
}

.file-main strong {
  display: block;
  font-size: 13px;
  font-weight: 600;
  color: var(--ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.file-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 5px;
  font-size: 11.5px;
  color: var(--muted);
}

.file-meta em {
  font-style: normal;
  padding: 1px 7px;
  border-radius: 5px;
  background: #f3f6f2;
}

.file-meta em.ocr-state {
  color: #8a9a8f;
}

.file-meta em.ocr-state.done {
  color: var(--brand);
  background: var(--mint);
}

.file-meta em.ocr-state.failed {
  color: #943d29;
  background: #fbede7;
}

.file-actions {
  display: flex;
  gap: 6px;
}

.file-actions button {
  width: 30px;
  height: 30px;
  display: grid;
  place-items: center;
  border-radius: 8px;
  border: 1px solid var(--line);
  background: #ffffff;
  color: var(--ink-soft);
  cursor: pointer;
  transition: color 0.18s ease, border-color 0.18s ease, background 0.18s ease;
}
.file-actions button:first-child { width: auto; gap: 5px; padding: 0 10px; color: var(--brand); font-family: inherit; font-size: 11.5px; font-weight: 600; }

.file-actions button:hover {
  color: var(--brand-2);
  border-color: var(--brand-3);
  background: #f6faf3;
}

.file-actions button:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.file-actions button.danger:hover {
  color: #c0392b;
  border-color: #e6b3ae;
  background: #fdf3f2;
}

.preview-box {
  height: 68vh;
  border-radius: 12px;
  overflow: hidden;
  background: #f6f8f5;
}

.preview-box iframe {
  width: 100%;
  height: 100%;
  border: none;
}

.analysis-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-height: 80px;
}

.analysis-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 14px;
  border: 1px solid var(--line);
  border-radius: 9px;
  background: #fff;
}

.analysis-main {
  flex: 1;
  min-width: 0;
  cursor: pointer;
}

.analysis-main strong {
  display: block;
  font-size: 13.5px;
  color: #22342b;
}

.analysis-main p {
  margin: 5px 0;
  font-size: 12px;
  color: var(--muted);
  overflow: hidden;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
}

.analysis-main span {
  font-size: 10.5px;
  color: #a2b2a6;
}

.analysis-actions {
  flex-shrink: 0;
  display: flex;
  gap: 6px;
}

.analysis-actions button {
  width: 30px;
  height: 30px;
  display: grid;
  place-items: center;
  border-radius: 9px;
  border: 1px solid var(--line);
  background: #fff;
  color: var(--ink-soft);
  cursor: pointer;
}

.analysis-actions button:hover {
  color: var(--brand-2);
  border-color: var(--brand-3);
  background: #f6faf3;
}

.analysis-actions button.danger:hover {
  color: #c0392b;
  border-color: #e6b3ae;
  background: #fdf3f2;
}

.history-text {
  max-height: 60vh;
}

.ocr-result {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.ocr-hint {
  margin: 0;
  font-size: 12px;
  color: var(--muted);
}

.ocr-text {
  margin: 0;
  max-height: 40vh;
  overflow: auto;
  padding: 14px 16px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: #f8faf7;
  font-size: 13px;
  line-height: 1.75;
  color: #2c4236;
  white-space: pre-wrap;
  word-break: break-word;
}

.ocr-ai {
  display: flex;
  align-items: center;
  gap: 10px;
}

.ai-analysis {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding-top: 4px;
}

.ai-analysis h4 {
  font-size: 13.5px;
  color: var(--ink);
}

.analysis-text {
  max-height: 42vh;
  background: #f8faf7;
  border-color: var(--line);
}

.image-box {
  display: grid;
  place-items: center;
  overflow: auto;
  padding: 10px;
}

.image-box img {
  max-width: 100%;
  max-height: 100%;
  border-radius: 8px;
}

@media (max-width: 940px) {
  .report-workspace { grid-template-columns: minmax(0, 1fr); }
  .report-workspace .uploader :deep(.el-upload-dragger) { min-height: 150px; }
}

@media (max-width: 720px) {
  .upload-body {
    grid-template-columns: minmax(0, 1fr);
  }

  .report-grid {
    grid-template-columns: minmax(0, 1fr);
  }

  .panel {
    padding: 18px;
  }

  .report-card {
    gap: 10px;
    padding: 12px;
    flex-wrap: wrap;
  }

  .page-head h1 { font-size: 24px; }
  .file-main { flex-basis: calc(100% - 60px); }
  .file-actions { width: 100%; margin-top: 6px; padding-top: 10px; border-top: 1px solid var(--line); justify-content: flex-end; }

  .file-main strong {
    font-size: 13px;
  }

  .file-meta {
    flex-wrap: wrap;
    row-gap: 2px;
  }

  .file-actions {
    gap: 4px;
  }
}
</style>
