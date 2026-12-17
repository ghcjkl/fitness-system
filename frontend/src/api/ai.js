import request from './request'

export const generatePlan = (type, data = {}) => request.post(`/ai/plan/${type}`, data)
export const getLatestPlan = (type) => request.get('/ai/plan/latest', { params: { type } })
export const planHistory = (type, params = {}) =>
  request.get('/ai/plan/history', { params: { type, ...params } })
export const adoptPlan = (id) => request.post(`/ai/plan/${id}/adopt`)
// 问答改为异步任务：提交后轮询任务状态，避免长请求占用连接
// RabbitMQ 不可用时后端会在本次请求内同步执行，超时仍按大模型耗时放宽
export const chatAsync = (question, session = {}, signal) =>
  request.post('/ai/chat/async', { question, ...session }, { timeout: 120000, signal })
export const chatTask = (taskId, signal) => request.get(`/ai/chat/task/${taskId}`, { signal })
export const chatHistory = (params) => request.get('/ai/history', { params })
export const deleteChatSessions = (sessionIds) =>
  request.delete('/ai/history/session', { data: sessionIds })
export const clearChatHistory = () => request.delete('/ai/history/all')
