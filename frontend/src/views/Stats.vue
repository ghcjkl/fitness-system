<template>
  <el-card style="max-width:1000px;margin:0 auto;">
    <template #header>
      <div class="chart-head">
        <b>健康数据可视化</b>
        <el-radio-group v-model="days" size="small" class="range-group" @change="load">
          <el-radio-button :value="7">近7天</el-radio-button>
          <el-radio-button :value="30">近30天</el-radio-button>
          <el-radio-button :value="90">近90天</el-radio-button>
        </el-radio-group>
      </div>
    </template>

    <!-- 区间概览指标 -->
    <div class="kpi-grid">
      <div v-for="card in kpiCards" :key="card.label" class="kpi-item">
        <span class="kpi-label">{{ card.label }}</span>
        <b class="kpi-value">{{ card.value }}</b>
        <span class="kpi-sub">{{ card.sub }}</span>
      </div>
    </div>

    <div class="chart-title">体重与体脂趋势</div>
    <div ref="weightRef" class="chart chart-main"></div>

    <div class="chart-title">热量收支</div>
    <div ref="energyRef" class="chart chart-sub"></div>

    <div class="chart-pair">
      <div>
        <div class="chart-title">三大营养素摄入（克）</div>
        <div ref="macroRef" class="chart chart-macro"></div>
      </div>
      <div>
        <div class="chart-title">三大营养素供能占比</div>
        <div ref="macroPieRef" class="chart chart-pie"></div>
      </div>
    </div>
  </el-card>
</template>

<script setup>
import { computed, ref, onMounted, onBeforeUnmount } from 'vue'
import * as echarts from 'echarts'
import { ElMessage } from 'element-plus'
import { getTrend } from '../api/stats'

const days = ref(30)
const trend = ref(null)
const weightRef = ref(null)
const energyRef = ref(null)
const macroRef = ref(null)
const macroPieRef = ref(null)
let weightChart = null
let energyChart = null
let macroChart = null
let macroPieChart = null

const sum = (list = []) => list.reduce((total, value) => total + (Number(value) || 0), 0)

// 取区间内首末两个有效值计算变化量
const changeOf = (list = []) => {
  const values = list
    .filter((value) => value !== null && value !== undefined && !Number.isNaN(Number(value)))
    .map(Number)
  if (values.length < 2) return null
  return Math.round((values[values.length - 1] - values[0]) * 10) / 10
}

const signed = (value, unit = '') => {
  if (value === null) return '—'
  return `${value > 0 ? '+' : ''}${value}${unit}`
}

const kpiCards = computed(() => {
  const data = trend.value
  const count = data?.dates?.length || 0
  if (!data || !count) {
    return [
      { label: '体重变化', value: '—', sub: '区间首末对比' },
      { label: '体脂变化', value: '—', sub: '区间首末对比' },
      { label: '日均运动', value: '—', sub: '按所选天数平均' },
      { label: '日均摄入', value: '—', sub: '按所选天数平均' },
      { label: '记录天数', value: '—', sub: '有打卡记录' }
    ]
  }
  const activeDays = data.dates.filter((_, index) => {
    const hasWeight = data.weight?.[index] !== null && data.weight?.[index] !== undefined
    const hasFat = data.bodyFat?.[index] !== null && data.bodyFat?.[index] !== undefined
    const hasSport = Number(data.sportDuration?.[index]) > 0
    const hasDiet = Number(data.calorie?.[index]) > 0
    return hasWeight || hasFat || hasSport || hasDiet
  }).length
  return [
    { label: '体重变化', value: signed(changeOf(data.weight), ' kg'), sub: '区间首末对比' },
    { label: '体脂变化', value: signed(changeOf(data.bodyFat), '%'), sub: '区间首末对比' },
    { label: '日均运动', value: `${Math.round(sum(data.sportDuration) / count)} 分钟`, sub: '按所选天数平均' },
    { label: '日均摄入', value: `${Math.round(sum(data.calorie) / count)} kcal`, sub: '按所选天数平均' },
    { label: '记录天数', value: `${activeDays} / ${count} 天`, sub: '有打卡记录' }
  ]
})

const renderWeight = (data) => {
  weightChart.setOption({
    tooltip: { trigger: 'axis' },
    legend: { data: ['体重(kg)', '体脂率(%)'], bottom: 0, itemGap: 24 },
    grid: { left: 55, right: 55, top: 30, bottom: 55 },
    xAxis: { type: 'category', data: data.dates, boundaryGap: false },
    yAxis: [
      { type: 'value', name: 'kg', scale: true },
      { type: 'value', name: '%', scale: true }
    ],
    series: [
      {
        name: '体重(kg)', type: 'line', smooth: true, connectNulls: true,
        data: data.weight, itemStyle: { color: '#1c5546' }
      },
      {
        name: '体脂率(%)', type: 'line', smooth: true, connectNulls: true,
        yAxisIndex: 1, data: data.bodyFat, itemStyle: { color: '#d4a56f' }
      }
    ]
  }, true)
}

const renderEnergy = (data) => {
  const intake = data.calorie || []
  // 消耗画在 0 轴下方，形成收支对比
  const burn = (data.burnCalorie || []).map((value) => -(Number(value) || 0))
  const net = intake.map((value, index) => {
    return Math.round(((Number(value) || 0) - Math.abs(burn[index] || 0)) * 10) / 10
  })
  energyChart.setOption({
    tooltip: {
      trigger: 'axis',
      formatter: (params) => {
        const lines = params.map((item) => `${item.marker}${item.seriesName}：${Math.abs(item.value)} kcal`)
        return [params[0]?.axisValue || '', ...lines].join('<br/>')
      }
    },
    legend: { data: ['摄入(kcal)', '消耗(kcal)', '净摄入(kcal)'], bottom: 0, itemGap: 16 },
    grid: { left: 55, right: 25, top: 30, bottom: 55 },
    xAxis: { type: 'category', data: data.dates },
    yAxis: { type: 'value', name: 'kcal', axisLabel: { formatter: (value) => Math.abs(value) } },
    series: [
      {
        name: '摄入(kcal)', type: 'bar', stack: 'energy', barMaxWidth: 16,
        data: intake, itemStyle: { color: '#2b6a55', borderRadius: [4, 4, 0, 0] }
      },
      {
        name: '消耗(kcal)', type: 'bar', stack: 'energy', barMaxWidth: 16,
        data: burn, itemStyle: { color: '#d4a56f', borderRadius: [0, 0, 4, 4] }
      },
      {
        name: '净摄入(kcal)', type: 'line', smooth: true, symbolSize: 5,
        data: net, itemStyle: { color: '#1e2b26' }, lineStyle: { width: 2 }
      }
    ]
  }, true)
}

const renderMacro = (data) => {
  macroChart.setOption({
    tooltip: { trigger: 'axis', valueFormatter: (value) => `${value} g` },
    legend: { data: ['蛋白质(g)', '碳水(g)', '脂肪(g)'], bottom: 0, itemGap: 16 },
    grid: { left: 48, right: 20, top: 24, bottom: 55 },
    xAxis: { type: 'category', data: data.dates },
    yAxis: { type: 'value', name: 'g' },
    series: [
      {
        name: '蛋白质(g)', type: 'bar', stack: 'macro', barMaxWidth: 16,
        data: data.protein, itemStyle: { color: '#2b6a55' }
      },
      {
        name: '碳水(g)', type: 'bar', stack: 'macro',
        data: data.carb, itemStyle: { color: '#8da898' }
      },
      {
        name: '脂肪(g)', type: 'bar', stack: 'macro',
        data: data.fat, itemStyle: { color: '#d4a56f', borderRadius: [4, 4, 0, 0] }
      }
    ]
  }, true)
}

const renderMacroPie = (data) => {
  // 供能比：蛋白质、碳水按 4 kcal/g，脂肪按 9 kcal/g
  const proteinEnergy = sum(data.protein) * 4
  const carbEnergy = sum(data.carb) * 4
  const fatEnergy = sum(data.fat) * 9
  const totalEnergy = proteinEnergy + carbEnergy + fatEnergy
  if (!totalEnergy) {
    macroPieChart.setOption({
      title: {
        text: '暂无饮食数据',
        left: 'center',
        top: 'center',
        textStyle: { color: '#9aa6a0', fontSize: 12, fontWeight: 'normal' }
      }
    }, true)
    return
  }
  macroPieChart.setOption({
    tooltip: { trigger: 'item', formatter: '{b}：{c} kcal（{d}%）' },
    legend: { bottom: 0, itemGap: 14 },
    series: [
      {
        type: 'pie',
        radius: ['46%', '68%'],
        center: ['50%', '44%'],
        avoidLabelOverlap: true,
        itemStyle: { borderColor: '#ffffff', borderWidth: 2 },
        label: { formatter: '{d}%', fontSize: 11, color: '#4a6154' },
        data: [
          { name: '蛋白质', value: Math.round(proteinEnergy), itemStyle: { color: '#2b6a55' } },
          { name: '碳水', value: Math.round(carbEnergy), itemStyle: { color: '#8da898' } },
          { name: '脂肪', value: Math.round(fatEnergy), itemStyle: { color: '#d4a56f' } }
        ]
      }
    ]
  }, true)
}

const render = (data) => {
  trend.value = data
  renderWeight(data)
  renderEnergy(data)
  renderMacro(data)
  renderMacroPie(data)
}

const load = async () => {
  try {
    const res = await getTrend(days.value)
    render(res.data)
  } catch (e) {
    ElMessage.error(e.message || '加载失败')
  }
}

const resize = () => {
  weightChart && weightChart.resize()
  energyChart && energyChart.resize()
  macroChart && macroChart.resize()
  macroPieChart && macroPieChart.resize()
}

onMounted(() => {
  weightChart = echarts.init(weightRef.value)
  energyChart = echarts.init(energyRef.value)
  macroChart = echarts.init(macroRef.value)
  macroPieChart = echarts.init(macroPieRef.value)
  window.addEventListener('resize', resize)
  load()
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', resize)
  weightChart && weightChart.dispose()
  energyChart && energyChart.dispose()
  macroChart && macroChart.dispose()
  macroPieChart && macroPieChart.dispose()
})
</script>

<style scoped>
.chart-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.kpi-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(140px, 1fr));
  gap: 10px;
  margin-bottom: 18px;
}

.kpi-item {
  padding: 12px 14px;
  border: 1px solid var(--line);
  border-radius: 9px;
  background: #f8faf7;
}

.kpi-label {
  display: block;
  font-size: 11.5px;
  color: #7b8f82;
}

.kpi-value {
  display: block;
  margin-top: 6px;
  font-size: 19px;
  line-height: 1.3;
  color: #1f3d30;
  font-variant-numeric: tabular-nums;
}

.kpi-sub {
  display: block;
  margin-top: 3px;
  font-size: 11px;
  color: #9aa6a0;
}

.chart-title {
  margin: 6px 0 4px;
  font-size: 12.5px;
  font-weight: 600;
  letter-spacing: 0.02em;
  color: #4a6154;
}

.chart {
  width: 100%;
}

.chart-main {
  height: 320px;
}

.chart-sub {
  height: 300px;
}

.chart-pair {
  display: grid;
  grid-template-columns: 1.35fr 1fr;
  gap: 18px;
  margin-top: 6px;
}

.chart-macro,
.chart-pie {
  height: 280px;
}

@media (max-width: 900px) {
  .chart-pair {
    grid-template-columns: 1fr;
    gap: 10px;
  }
}

@media (max-width: 768px) {
  .chart-main {
    height: 260px;
  }

  .chart-sub {
    height: 250px;
  }

  .chart-macro,
  .chart-pie {
    height: 240px;
  }

  .range-group {
    margin-right: 0;
  }

  .chart-head {
    gap: 8px;
  }

  .kpi-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 8px;
    margin-bottom: 14px;
  }

  .kpi-item {
    padding: 10px 12px;
  }

  .kpi-item:last-child {
    grid-column: span 2;
  }

  .kpi-value {
    font-size: 17px;
  }
}
</style>
