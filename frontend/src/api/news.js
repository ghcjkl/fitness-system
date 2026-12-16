import request from './request'

export const getRandomNews = (limit = 4) => request.get('/news/random', { params: { limit } })
export const getNewsDetail = (id) => request.get(`/news/${id}`)
export const getPublicNewsPage = (params) => request.get('/news/page', { params })

export const getNewsPage = (params) => request.get('/admin/news/page', { params })
export const createNews = (data) => request.post('/admin/news', data)
export const updateNews = (id, data) => request.put(`/admin/news/${id}`, data)
export const deleteNews = (id) => request.delete(`/admin/news/${id}`)

export const uploadNewsCover = (file) => {
  const form = new FormData()
  form.append('file', file)
  return request.post('/admin/news/cover', form, { timeout: 60000 })
}
