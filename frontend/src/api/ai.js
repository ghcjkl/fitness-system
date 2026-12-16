import request from './request'

export const generatePlan = (type, data = {}) => request.post(`/ai/plan/${type}`, data)
export const getLatestPlan = (type) => request.get('/ai/plan/latest', { params: { type } })
export const adoptPlan = (id) => request.post(`/ai/plan/${id}/adopt`)
// 大模型生成耗时较长，单独放宽超时，避免全局 20 秒超时中断
export const aiChat = (question, session = {}) => request.post('/ai/chat', { question, ...session }, { timeout: 120000 })
export const chatHistory = (params) => request.get('/ai/history', { params })
export const deleteChatSessions = (sessionIds) =>
  request.delete('/ai/history/session', { data: sessionIds })
