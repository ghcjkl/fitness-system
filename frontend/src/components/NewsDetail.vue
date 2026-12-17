<template>
  <el-dialog
    :model-value="modelValue"
    :title="article.title || '资讯详情'"
    :width="width"
    @update:model-value="$emit('update:modelValue', $event)"
  >
    <p class="detail-meta">{{ article.source || '系统资讯' }} · {{ formatDate(article.publishTime) }}</p>
    <img v-if="article.cover" :src="article.cover" class="detail-cover" alt="" />
    <p class="detail-text">{{ article.content }}</p>
  </el-dialog>
</template>

<script setup>
import { formatDate } from '../utils/format'

defineProps({
  modelValue: Boolean,
  article: { type: Object, required: true },
  width: { type: String, default: 'min(680px, calc(100vw - 28px))' }
})
defineEmits(['update:modelValue'])
</script>

<style scoped>
.detail-meta {
  margin-bottom: 12px;
  padding-bottom: 13px;
  border-bottom: 1px solid var(--line);
  font-size: 12px;
  color: var(--muted);
}

.detail-cover {
  width: 100%;
  max-height: 280px;
  object-fit: cover;
  border-radius: 12px;
  margin-bottom: 14px;
}

.detail-text {
  font-size: 14px;
  line-height: 1.95;
  color: var(--ink);
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
</style>
