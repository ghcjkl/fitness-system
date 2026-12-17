import axios from 'axios'

const request = axios.create({
  baseURL: '/api',
  timeout: 20000
})

request.interceptors.request.use(config => {
  const token = localStorage.getItem('token')
  if (token) config.headers.token = token
  return config
})

function clearExpiredSession(config) {
  const current = localStorage.getItem('token')
  if (current && current !== config?.headers?.token) return
  localStorage.removeItem('token')
  if (location.pathname !== '/login') location.replace('/login')
}

request.interceptors.response.use(res => {
  // 文件下载直接返回二进制数据
  if (res.config.responseType === 'blob') return res.data
  const r = res.data
  if (r.code === 200) return r
  if (r.code === 401) clearExpiredSession(res.config)
  return Promise.reject(new Error(r.msg))
}, async err => {
  const response = err.response
  if (!response) throw err
  if (response.status === 401) clearExpiredSession(err.config)
  let data = response.data
  if (data instanceof Blob && data.type.includes('json')) {
    try {
      data = JSON.parse(await data.text())
    } catch {
      throw err
    }
  }
  if (data?.msg) err.message = data.msg
  throw err
})

export default request
