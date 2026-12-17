// 旧方案没有 plan.display 时，按行原样展示
const plainTextFallback = (raw) => {
  const lines = String(raw || '').split('\n').map((line) => line.trim()).filter(Boolean)
  const title = lines.shift() || ''
  return {
    title,
    profile: '',
    macros: [],
    parts: lines.map((text) => ({ type: 'text', text }))
  }
}

const structOf = (item) => {
  if (!item) return null
  if (item.plan) return item.plan
  if (item.planJson) {
    try {
      return JSON.parse(item.planJson)
    } catch (e) {
      return null
    }
  }
  return null
}

export const parsedOf = (item) => {
  const struct = structOf(item)
  if (struct && struct.display) return struct.display
  return plainTextFallback(item && item.content)
}

export const planTitle = (item) => {
  const display = (structOf(item) || {}).display
  if (display && display.title) return display.title
  const first = String((item && item.content) || '')
    .split('\n')
    .find((line) => line.trim())
  return first ? first.trim() : '未命名方案'
}
