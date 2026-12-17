import request from './request'

// 后端会同步完成解析、切块与向量化，故放宽超时
export function uploadKnowledge(file, title) {
  const form = new FormData()
  form.append('file', file)
  if (title) form.append('title', title)
  return request.post('/ai/knowledge/upload', form, { timeout: 120000 })
}

export function knowledgeDocuments(params) {
  return request.get('/ai/knowledge/documents', { params })
}

export function knowledgeChunks(id) {
  return request.get(`/ai/knowledge/documents/${id}/chunks`)
}

// 同时删除该文档已向量化的切块
export function deleteKnowledge(id) {
  return request.delete(`/ai/knowledge/documents/${id}`)
}
