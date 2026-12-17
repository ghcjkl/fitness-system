// 后端返回 ISO 字符串，展示为 yyyy-MM-dd HH:mm
export const formatTime = (value) => {
  if (!value) return ''
  return String(value).replace('T', ' ').slice(0, 16)
}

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

// 引擎角标：区分模型生成、模板生成、无资料拒答和 Dify 通道
const ENGINE_LABELS = {
  'llm-rag-v1': '模型生成',
  'llm-json-v1': '模型生成',
  'template-rag-v1': '模板生成',
  'template-plan-v1': '模板生成',
  'no-evidence': '无资料未作答',
  'dify-chatflow': 'Dify'
}

export const engineLabel = (engine) => ENGINE_LABELS[engine] || ''

// 解析后端存库的 quality：返回对象或 null
const qualityOf = (quality) => {
  if (!quality) return null
  if (typeof quality === 'object') return quality
  try {
    return JSON.parse(quality)
  } catch (e) {
    return null
  }
}

// 角标悬浮提示：说明本次输出的来源与验收情况
export const engineHint = (engine, quality) => {
  const label = engineLabel(engine)
  if (!label) return ''
  const q = qualityOf(quality)
  const parts = [label]
  if (q) {
    if (q.fallback) parts.push(`已降级：${q.fallback}`)
    if (q.retried) parts.push('失败后重试过 1 次')
    if (Array.isArray(q.repaired) && q.repaired.length) {
      parts.push(`自动修复：${q.repaired.join('、')}`)
    }
    if (q.ok === false && Array.isArray(q.reasons) && q.reasons.length) {
      parts.push(`未通过：${q.reasons.join('、')}`)
    }
  }
  return parts.join(' · ')
}

