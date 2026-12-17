<template>
  <div class="ai-page">
    <header class="hero">
      <div>
        <h1>健康助手</h1>
        <p>关于饮食、运动或身体状态，都可以从一个具体问题开始。</p>
      </div>
      <button ref="plansTrigger" class="plan-trigger" type="button" @click="plansOpen = true">查看我的方案 <span aria-hidden="true">→</span></button>
    </header>

    <HealthChat />
    <HealthPlans :open="plansOpen" @close="closePlans" />
  </div>
</template>

<script setup>
import { ref } from 'vue'
import HealthChat from '../components/HealthChat.vue'
import HealthPlans from '../components/HealthPlans.vue'

const plansOpen = ref(false)
const plansTrigger = ref(null)

const closePlans = () => {
  plansOpen.value = false
  plansTrigger.value?.focus()
}
</script>

<style scoped>
.ai-page {
  --pine: #1c5546;
  --pine-2: #1c5546;
  --lime: #d4a56f;
  --mint: #eaf1ec;
  --ink: #1e2b26;
  --soft: #53635b;
  --muted: #829089;
  --line: #e8ebe6;
  max-width: 920px;
  margin: 0 auto;
  padding-bottom: 42px;
  color: var(--ink);
}

.hero {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 20px;
  margin-bottom: 20px;
}

.hero h1 {
  color: var(--ink);
  font-size: 29px;
  line-height: 1.1;
  letter-spacing: -.035em;
}

.hero p {
  max-width: 52ch;
  margin-top: 8px;
  color: var(--muted);
  font-size: 13px;
  line-height: 1.6;
}

.plan-trigger {
  display: inline-flex;
  align-items: center;
  gap: 16px;
  flex: none;
  min-height: 39px;
  padding: 0 15px;
  border: 1px solid var(--line);
  border-radius: 8px;
  background: #fff;
  color: var(--brand);
  font-family: inherit;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}

.plan-trigger:hover {
  border-color: #bfd3c4;
  background: #f8faf7;
}

@media (max-width: 720px) {
  .ai-page { padding-bottom: 30px; }
  .hero { align-items: flex-start; gap: 12px; margin-bottom: 16px; }
  .hero h1 { font-size: 26px; }
  .hero p { max-width: 36ch; font-size: 12px; }
  .plan-trigger { min-height: 36px; padding: 0 10px; gap: 4px; font-size: 11px; white-space: nowrap; }
}
</style>
