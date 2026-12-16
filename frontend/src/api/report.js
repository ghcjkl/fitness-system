import request from './request'

export const uploadReport = (file, reportDate) => {
  const fd = new FormData()
  fd.append('file', file)
  if (reportDate) fd.append('reportDate', reportDate)
  // 上传后后端会同步执行 OCR，超时放宽
  return request.post('/report/upload', fd, {
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 120000
  })
}

export const reportList = () => request.get('/report/list')
// 报告文件走鉴权接口，不再直接访问 /upload 静态目录
export const reportFile = (id) => request.get(`/report/${id}/file`, { responseType: 'blob' })
export const deleteReport = (id) => request.delete(`/report/${id}`)
export const recognizeReport = (id) => request.post(`/report/${id}/ocr`, null, { timeout: 120000 })
export const analyzeReport = (id) => request.post(`/report/${id}/analyze`, null, { timeout: 120000 })
export const analysisHistory = () => request.get('/report/analysis/list')
export const deleteReportAnalysis = (id) => request.delete(`/report/analysis/${id}`)
