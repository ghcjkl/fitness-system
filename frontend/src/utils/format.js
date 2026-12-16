// 统一的时间格式化工具，避免各页面重复实现

// 绝对时间：后端返回 ISO 字符串，展示为 yyyy-MM-dd HH:mm
export const formatTime = (value) => {
  if (!value) return ''
  return String(value).replace('T', ' ').slice(0, 16)
}

// 绝对日期：仅保留年月日
export const formatDate = (value) => {
  if (!value) return ''
  return String(value).replace('T', ' ').slice(0, 10)
}

// 相对时间：一周内显示刚刚/x分钟前/x小时前/昨天/x天前，更早显示月日和时间
export const formatRelativeTime = (value) => {
  if (!value) return ''
  const date = new Date(value)
  const diff = Date.now() - date.getTime()
  const minute = Math.floor(diff / 60000)
  if (minute < 1) return '刚刚'
  if (minute < 60) return `${minute}分钟前`
  const hour = Math.floor(minute / 60)
  if (hour < 24) return `${hour}小时前`
  const day = Math.floor(hour / 24)
  if (day === 1) return '昨天'
  if (day < 7) return `${day}天前`
  const pad = (n) => String(n).padStart(2, '0')
  return `${date.getMonth() + 1}月${date.getDate()}日 ${pad(date.getHours())}:${pad(date.getMinutes())}`
}
