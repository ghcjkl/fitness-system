import request from './request'

/**
 * 上传知识文档，后端自动解析、切块并向量化
 */
export function uploadKnowledge(file, title) {
  const form = new FormData()
  form.append('file', file)
  if (title) form.append('title', title)
  return request.post('/ai/knowledge/upload', form, { timeout: 120000 })
}

/**
 * 分页查询知识库文档
 */
export function knowledgeDocuments(params) {
  return request.get('/ai/knowledge/documents', { params })
}

/**
 * 查看某文档的切块
 */
export function knowledgeChunks(id) {
  return request.get(`/ai/knowledge/documents/${id}/chunks`)
}

/**
 * 删除文档及其切块
 */
export function deleteKnowledge(id) {
  return request.delete(`/ai/knowledge/documents/${id}`)
}
