<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { Icon } from '@iconify/vue'
import * as echarts from 'echarts'
import { attemptApi, exportApi, kpApi, masteryApi } from '../api'
import { useAuthStore } from '../stores/auth'
import { toast, wip } from '../utils/toast'

const auth = useAuthStore()

const INK = '#16202f'
const MUTED = '#616976'
const chartText = { fontFamily: '"PingFang SC", "Microsoft YaHei", system-ui, sans-serif', color: MUTED, fontSize: 11.5 }

const radarRows = ref<any[]>([])
const weekly = ref<any>(null)
const freq = ref<any[]>([])
const mastery = ref<any[]>([])
const history = ref<any[]>([])
const loading = ref(true)

const exportTasks = ref<any[]>([])
const exportBusy = ref('')
const EXPORT_LABEL: Record<string, string> = {
  MASTERY_CSV: '学情 CSV',
  REPORT_PDF: '报告 PDF',
  WRONG_BOOK_PDF: '错题 PDF'
}
const EXPORT_STATUS: Record<string, string> = {
  PENDING: '排队中',
  RUNNING: '生成中',
  DONE: '有效期内',
  FAILED: '生成失败，需重新生成',
  EXPIRED: '已过期，需重新生成'
}

function exportKindLabel(kind: string) {
  return EXPORT_LABEL[kind] || kind
}

function exportTime(value: any) {
  return String(value || '').replace('T', ' ').slice(0, 16)
}

function exportMeta(task: any) {
  const parts = [exportTime(task.createdAt)]
  if (task.status === 'DONE' && task.fileSize != null) {
    parts.push(`${Math.max(1, Math.round(Number(task.fileSize) / 1024))} KB`)
  }
  parts.push(EXPORT_STATUS[task.status] || task.status)
  return parts.join(' · ')
}

async function loadExports() {
  try {
    const page = await exportApi.tasks(1, 10)
    exportTasks.value = page?.list || []
  } catch {
    exportTasks.value = []
  }
}

async function createExport(kind: string) {
  if (exportBusy.value) return
  exportBusy.value = kind
  try {
    await exportApi.create(kind)
    toast(`已创建导出任务：${kind} · 完成后在「我的导出任务」下载`)
    await loadExports()
  } catch (error: any) {
    toast(error?.message || '创建导出任务失败')
  } finally {
    exportBusy.value = ''
  }
}

async function downloadTask(task: any) {
  if (exportBusy.value) return
  if (task.status === 'EXPIRED' || task.status === 'FAILED') {
    await createExport(task.kind)
    return
  }
  if (task.status !== 'DONE') return
  exportBusy.value = `task-${task.id}`
  try {
    const fresh = await exportApi.detail(task.id)
    if (fresh.status !== 'DONE') {
      await loadExports()
      toast('导出文件已过期，请重新导出')
      return
    }
    const filename = await exportApi.download(fresh)
    toast(`开始下载：${filename}`)
    await loadExports()
  } catch (error: any) {
    toast(error?.message || '下载失败')
  } finally {
    exportBusy.value = ''
  }
}

const radarEl = ref<HTMLElement | null>(null)
const trendEl = ref<HTMLElement | null>(null)
let radarChart: echarts.ECharts | null = null
let trendChart: echarts.ECharts | null = null

const avgP = computed(() => (weekly.value?.masteryAvg == null ? null : Number(weekly.value.masteryAvg)))
const rate = computed(() => (weekly.value?.correctRate == null ? null : Math.round(Number(weekly.value.correctRate) * 100)))
const weeklyCount = computed(() => Number(weekly.value?.questionCount || 0))
const activeDays = computed(() => Number(weekly.value?.activeDays || 0))
const masteredCount = computed(() => Number(weekly.value?.masteredKpCount || 0))

const freqMap = computed(() => {
  const map = new Map<number, any>()
  for (const row of freq.value) {
    map.set(Number(row.kpId), row)
  }
  return map
})

const masteryMap = computed(() => {
  const map = new Map<number, any>()
  for (const row of mastery.value) {
    map.set(Number(row.kpId), row)
  }
  return map
})

const roiRows = computed(() => {
  return freq.value
    .map((row) => {
      const kpId = Number(row.kpId)
      const p = Number(masteryMap.value.get(kpId)?.p ?? 0.2)
      const frequency = Number(row.examFrequency || 0)
      const difficulty = Number(row.difficultyAvg ?? 1) || 1
      const gap = frequency * (1 - p) * difficulty
      return {
        kpId,
        name: row.name,
        frequency,
        p,
        gap,
        action: p < 0.35 ? '概念补漏' : p < 0.5 ? '补漏 + 变式' : '变式 2 题',
        tone: p < 0.5 ? 'bg-accent/10 text-accent-ink' : 'bg-[#eef2f8] text-sky'
      }
    })
    .sort((a, b) => b.gap - a.gap)
    .slice(0, 5)
})

const weakest = computed(() => (weekly.value?.weakTop5 || [])[0] || null)

const WRONG_TYPE_LABEL: Record<string, string> = {
  CONCEPT: '概念没懂',
  COMPUTE: '计算失误',
  CARELESS: '粗心',
  DECAYED: '遗忘'
}
const wrongDistText = computed(() => {
  const rows = (weekly.value?.wrongTypeDist || []) as any[]
  if (!rows.length) return '近 7 天暂无错因记录'
  return rows.map((row) => `${WRONG_TYPE_LABEL[String(row.wrongType)] || '其他'} ${row.cnt}`).join(' · ')
})

const weakestDetail = computed(() => {
  const row = weakest.value
  if (!row) return null
  const frequency = Number(freqMap.value.get(Number(row.kpId))?.examFrequency ?? 0)
  const lastReview = row.lastReviewAt ? new Date(String(row.lastReviewAt).replace(' ', 'T')) : null
  const days = lastReview ? Math.max(0, Math.floor((Date.now() - lastReview.getTime()) / 86400000)) : null
  return {
    name: row.kpName,
    p: Number(row.p),
    frequency,
    days
  }
})

function pad(value: number) {
  return String(value).padStart(2, '0')
}

function weekStart(date: Date) {
  const start = new Date(date)
  const day = (start.getDay() + 6) % 7
  start.setDate(start.getDate() - day)
  start.setHours(0, 0, 0, 0)
  return start
}

const weeks = computed(() => {
  const thisWeek = weekStart(new Date())
  const buckets: { key: number; label: string; count: number; correct: number }[] = []
  for (let i = 7; i >= 0; i -= 1) {
    const start = new Date(thisWeek)
    start.setDate(start.getDate() - i * 7)
    buckets.push({ key: start.getTime(), label: `${pad(start.getMonth() + 1)}-${pad(start.getDate())}`, count: 0, correct: 0 })
  }
  const index = new Map(buckets.map((bucket) => [bucket.key, bucket]))
  for (const attempt of history.value) {
    const created = new Date(String(attempt.createdAt || '').replace(' ', 'T'))
    if (Number.isNaN(created.getTime())) continue
    const bucket = index.get(weekStart(created).getTime())
    if (!bucket) continue
    bucket.count += 1
    if (attempt.correct === 1) bucket.correct += 1
  }
  return buckets.map((bucket) => ({
    label: bucket.label,
    count: bucket.count,
    rate: bucket.count ? Math.round((bucket.correct / bucket.count) * 100) : null
  }))
})

function renderCharts() {
  if (radarEl.value) {
    radarChart = radarChart || echarts.init(radarEl.value)
    const indicators = radarRows.value.length
      ? radarRows.value.map((row) => ({ name: `${row.chapterName} ${Math.round(Number(row.p) * 100)}%`, max: 1 }))
      : [{ name: '暂无数据', max: 1 }]
    radarChart.setOption({
      textStyle: chartText,
      tooltip: { trigger: 'item', backgroundColor: INK, borderWidth: 0, textStyle: { color: '#fff', fontSize: 12 } },
      radar: {
        radius: '66%',
        center: ['50%', '54%'],
        splitNumber: 4,
        indicator: indicators,
        axisName: { color: '#3d4a5c', fontSize: 11.5 },
        splitLine: { lineStyle: { color: '#e4dfd4' } },
        splitArea: { areaStyle: { color: ['#ffffff', '#faf8f2'] } },
        axisLine: { lineStyle: { color: '#e4dfd4' } }
      },
      series: [
        {
          type: 'radar',
          symbolSize: 4,
          data: [
            {
              value: radarRows.value.length ? radarRows.value.map((row) => Number(row.p)) : [0],
              name: '当前掌握度',
              lineStyle: { color: '#c2402a', width: 2 },
              itemStyle: { color: '#c2402a' },
              areaStyle: { color: 'rgba(194,64,42,0.16)' }
            },
            {
              value: radarRows.value.length ? radarRows.value.map(() => 0.6) : [0.6],
              name: '目标线 0.60',
              lineStyle: { color: '#2e5a8f', width: 1, type: 'dashed' },
              itemStyle: { color: '#2e5a8f' },
              symbol: 'none'
            }
          ]
        }
      ]
    })
  }
  if (trendEl.value) {
    trendChart = trendChart || echarts.init(trendEl.value)
    trendChart.setOption({
      textStyle: chartText,
      grid: { left: 42, right: 46, top: 26, bottom: 28 },
      tooltip: { trigger: 'axis', backgroundColor: INK, borderWidth: 0, textStyle: { color: '#fff', fontSize: 12 } },
      legend: { top: 0, right: 0, itemWidth: 10, itemHeight: 10, textStyle: { color: MUTED, fontSize: 11.5 } },
      xAxis: { type: 'category', data: weeks.value.map((week) => week.label), axisLine: { lineStyle: { color: '#e4dfd4' } }, axisTick: { show: false }, axisLabel: { color: MUTED } },
      yAxis: [
        { type: 'value', name: '正确率 %', min: 0, max: 100, nameTextStyle: { color: MUTED, fontSize: 11 }, splitLine: { lineStyle: { color: '#efebe3' } }, axisLabel: { color: MUTED } },
        { type: 'value', name: '题数', min: 0, nameTextStyle: { color: MUTED, fontSize: 11 }, splitLine: { show: false }, axisLabel: { color: MUTED } }
      ],
      series: [
        { name: '有效刷题量', type: 'bar', yAxisIndex: 1, barWidth: 14, data: weeks.value.map((week) => week.count), itemStyle: { color: '#d9d2c3', borderRadius: [4, 4, 0, 0] } },
        { name: '正确率', type: 'line', smooth: true, symbolSize: 5, data: weeks.value.map((week) => week.rate), lineStyle: { color: '#c2402a', width: 2.4 }, itemStyle: { color: '#c2402a' }, areaStyle: { color: 'rgba(194,64,42,0.08)' } },
        { name: '目标 70%', type: 'line', data: weeks.value.map(() => 70), symbol: 'none', lineStyle: { color: '#2e5a8f', type: 'dashed', width: 1 }, tooltip: { show: false } }
      ]
    })
  }
}

function resizeCharts() {
  radarChart?.resize()
  trendChart?.resize()
}

async function load() {
  loading.value = true
  const results = await Promise.allSettled([
    masteryApi.radar(),
    masteryApi.weekly(),
    kpApi.frequency(auth.examType),
    masteryApi.kps(),
    attemptApi.history()
  ])
  radarRows.value = results[0].status === 'fulfilled' ? (results[0].value as any[]) || [] : []
  weekly.value = results[1].status === 'fulfilled' ? results[1].value : null
  freq.value = results[2].status === 'fulfilled' ? (results[2].value as any[]) || [] : []
  mastery.value = results[3].status === 'fulfilled' ? (results[3].value as any[]) || [] : []
  history.value = results[4].status === 'fulfilled' ? (results[4].value as any[]) || [] : []
  loading.value = false
  await loadExports()
  await nextTick()
  renderCharts()
}

onMounted(async () => {
  window.addEventListener('resize', resizeCharts)
  await load()
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', resizeCharts)
  radarChart?.dispose()
  trendChart?.dispose()
})
</script>

<template>
  <div class="mx-auto max-w-[1240px] px-7 py-6">
    <!-- 区间与导出 -->
    <div class="flex flex-wrap items-center gap-3">
      <div class="flex items-center gap-1 rounded-xl bg-white p-1 ring-1 ring-line" role="group" aria-label="统计区间">
        <button type="button" class="h-8 rounded-lg px-3.5 text-[13px] font-medium text-ink-soft" :class="'bg-ink text-white'" aria-pressed="true">本周</button>
        <button type="button" class="h-8 rounded-lg px-3.5 text-[13px] font-medium text-ink-soft" aria-pressed="false" @click="wip('近 30 天区间')">近 30 天</button>
        <button type="button" class="h-8 rounded-lg px-3.5 text-[13px] font-medium text-ink-soft" aria-pressed="false" @click="wip('备考至今区间')">备考至今</button>
      </div>
      <p class="text-[12.5px] text-muted">全部指标按{{ auth.examType === 'NUM2' ? '数学二' : auth.examType === 'NUM3' ? '数学三' : '数学一' }}大纲统计；模考只做诊断，不计入掌握度。</p>
      <div class="ml-auto flex flex-wrap gap-2">
        <button type="button" class="btn btn-ghost h-9" :disabled="exportBusy === 'MASTERY_CSV'" @click="createExport('MASTERY_CSV')">
          <Icon icon="lucide:download" class="text-[14px]" aria-hidden="true" />导出学情 CSV
        </button>
        <button type="button" class="btn btn-ghost h-9" :disabled="exportBusy === 'REPORT_PDF'" @click="createExport('REPORT_PDF')">
          <Icon icon="lucide:file-text" class="text-[14px]" aria-hidden="true" />导出报告 PDF
        </button>
      </div>
    </div>

    <!-- 关键指标 -->
    <section class="mt-4 grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
      <div class="rounded-2xl border border-line bg-white p-5">
        <div class="flex items-center justify-between">
          <p class="text-[12px] text-muted">平均掌握度</p>
          <span class="chip bg-[#e7f1ee] text-teal">{{ radarRows.length }} 章</span>
        </div>
        <p class="tabular mt-2 font-serif text-[34px] font-semibold leading-none">{{ avgP == null ? '—' : `${Math.round(avgP * 100)}%` }}</p>
        <div class="mbar mt-3"><span :style="{ width: `${Math.round((avgP ?? 0) * 100)}%`, background: 'linear-gradient(90deg,#2e5a8f,#1e6b62)' }"></span></div>
        <p class="mt-2 text-[11.5px] text-muted">已掌握 {{ masteredCount }} 个考点（掌握度 ≥ 70%）</p>
      </div>
      <div class="rounded-2xl border border-line bg-white p-5">
        <div class="flex items-center justify-between">
          <p class="text-[12px] text-muted">本周有效刷题量</p>
          <span class="chip bg-[#f1eee6] text-ink-soft">去重作答</span>
        </div>
        <p class="tabular mt-2 font-serif text-[34px] font-semibold leading-none">{{ weeklyCount }}</p>
        <p class="mt-3 text-[12px] text-ink-soft">活跃 {{ activeDays }} 天 · 正确率 {{ rate == null ? '—' : `${rate}%` }}</p>
        <p class="mt-1 text-[11.5px] text-muted">已排除重复提交与模考作答</p>
      </div>
      <div class="rounded-2xl border border-line bg-white p-5">
        <div class="flex items-center justify-between">
          <p class="text-[12px] text-muted">近 7 天正确率</p>
          <span class="chip bg-[#e7f1ee] text-teal">{{ weekly?.attemptCount ?? 0 }} 次作答</span>
        </div>
        <p class="tabular mt-2 font-serif text-[34px] font-semibold leading-none">{{ rate == null ? '—' : rate }}<span v-if="rate != null" class="text-[17px] font-normal">%</span></p>
        <p class="mt-3 text-[12px] text-ink-soft">客观题规则判分，解答题按步骤通过率折算</p>
      </div>
      <div class="rounded-2xl border border-line bg-white p-5">
        <div class="flex items-center justify-between">
          <p class="text-[12px] text-muted">最近模考</p>
          <button type="button" class="text-[11.5px] text-sky hover:underline" @click="wip('整卷模考')">看报告</button>
        </div>
        <p class="tabular mt-2 font-serif text-[34px] font-semibold leading-none">—</p>
        <p class="mt-3 text-[12px] text-ink-soft">还没有模考记录，整卷模考入口建设中</p>
      </div>
    </section>

    <!-- 图表 -->
    <section class="mt-5 grid gap-5 xl:grid-cols-[minmax(0,0.9fr)_minmax(0,1.1fr)]">
      <div class="rounded-2xl border border-line bg-white p-5">
        <div class="flex items-end justify-between">
          <div>
            <h3 class="text-[14.5px] font-semibold">分模块掌握度</h3>
            <p class="mt-0.5 text-[12px] text-muted">按专题加权平均；越靠近外圈越稳</p>
          </div>
          <span class="chip bg-[#f1eee6] text-ink-soft">掌握度</span>
        </div>
        <div v-show="!loading" ref="radarEl" class="mt-2 h-[300px] w-full" role="img" aria-label="分模块掌握度雷达图"></div>
        <p v-if="loading" class="mt-2 flex h-[300px] items-center justify-center text-[13px] text-muted">正在加载掌握度…</p>
      </div>
      <div class="rounded-2xl border border-line bg-white p-5">
        <div class="flex items-end justify-between">
          <div>
            <h3 class="text-[14.5px] font-semibold">正确率与有效刷题量（近 8 周）</h3>
            <p class="mt-0.5 text-[12px] text-muted">柱：有效刷题量　线：正确率</p>
          </div>
        </div>
        <div v-show="!loading" ref="trendEl" class="mt-2 h-[300px] w-full" role="img" aria-label="近 8 周正确率折线与有效刷题量柱状图"></div>
        <p v-if="loading" class="mt-2 flex h-[300px] items-center justify-center text-[13px] text-muted">正在加载趋势…</p>
      </div>
    </section>

    <!-- 薄弱与 ROI -->
    <section class="mt-5 grid gap-5 xl:grid-cols-[minmax(0,1.05fr)_minmax(0,0.95fr)]">
      <div class="rounded-2xl border border-line bg-white p-5">
        <div class="flex items-end justify-between">
          <div>
            <h3 class="text-[14.5px] font-semibold">提分 ROI 排序（该把精力投到哪）</h3>
            <p class="mt-0.5 text-[12px] text-muted">按「考频 × 未掌握程度 × 难度」综合排序</p>
          </div>
        </div>
        <div class="mt-3 overflow-x-auto">
          <table class="tbl">
            <thead>
              <tr><th>考点</th><th>考频</th><th>掌握度</th><th>提分优先级</th><th>建议动作</th></tr>
            </thead>
            <tbody>
              <tr v-for="row in roiRows" :key="row.kpId">
                <td><router-link to="/kp" class="font-medium hover:text-sky">{{ row.name }}</router-link></td>
                <td class="tabular">{{ row.frequency }}</td>
                <td class="tabular">{{ Math.round(row.p * 100) }}%</td>
                <td class="tabular font-semibold text-accent">{{ row.gap.toFixed(1) }}</td>
                <td><span class="chip" :class="row.tone">{{ row.action }}</span></td>
              </tr>
              <tr v-if="!roiRows.length">
                <td colspan="5" class="text-center text-[12.5px] text-muted">暂无考点数据，先去刷几道题吧。</td>
              </tr>
            </tbody>
          </table>
        </div>
        <p class="mt-3 text-[11.5px] leading-relaxed text-muted">考频为历年平均分值，仅作复习参考。</p>
      </div>

      <div class="space-y-5">
        <!-- 推荐理由 -->
        <div class="rounded-2xl border border-line bg-white p-5">
          <h3 class="text-[14.5px] font-semibold">一次推荐的完整理由</h3>
          <div v-if="weakestDetail" class="mt-3 rounded-xl bg-[#faf8f2] p-4">
            <div class="flex flex-wrap items-center gap-2">
              <span class="chip bg-accent/10 text-accent-ink">建议复习</span>
              <span class="chip bg-[#f1eee6] text-ink-soft">遗忘风险较高</span>
              <span class="text-[12.5px] font-medium">{{ weakestDetail.name }}</span>
            </div>
            <dl class="mt-3 grid grid-cols-2 gap-x-4 gap-y-2 text-[12.5px] sm:grid-cols-4">
              <div><dt class="text-muted">掌握度</dt><dd class="tabular font-semibold">{{ Math.round(weakestDetail.p * 100) }}%</dd></div>
              <div><dt class="text-muted">距上次复习</dt><dd class="tabular font-semibold">{{ weakestDetail.days ?? '—' }} 天</dd></div>
              <div><dt class="text-muted">历年平均考分</dt><dd class="tabular font-semibold">{{ weakestDetail.frequency.toFixed(1) }} 分</dd></div>
              <div><dt class="text-muted">掌握等级</dt><dd class="tabular font-semibold">Lv.{{ weakestDetail.p >= 0.8 ? 5 : weakestDetail.p >= 0.65 ? 4 : weakestDetail.p >= 0.5 ? 3 : weakestDetail.p >= 0.35 ? 2 : 1 }}</dd></div>
            </dl>
            <p class="mt-3 text-[12.5px] leading-relaxed text-ink-soft">错因分布：{{ wrongDistText }}</p>
            <p class="mt-2 text-[12.5px] leading-relaxed">
              推荐理由：「{{ weakestDetail.name }} 的掌握度现在是 {{ Math.round(weakestDetail.p * 100) }}%，已经 {{ weakestDetail.days ?? 0 }} 天没复习，它每年平均考 {{ weakestDetail.frequency.toFixed(0) }} 分，先做几题找回手感。」
            </p>
          </div>
          <p v-else class="mt-3 text-[12.5px] text-muted">还没有掌握度记录：先刷几道题，系统会生成推荐理由。</p>
          <p class="mt-2 text-[11.5px] leading-relaxed text-muted">推荐理由根据你的掌握度、复习间隔与考频自动生成。</p>
        </div>

        <!-- 导出任务 -->
        <div class="rounded-2xl border border-line bg-white p-5">
          <h3 class="text-[14.5px] font-semibold">我的导出任务</h3>
          <ul v-if="exportTasks.length" class="mt-3 space-y-2.5 text-[12.5px]">
            <li v-for="task in exportTasks" :key="task.id" class="flex items-center justify-between rounded-xl border border-line-2 px-3.5 py-3">
              <span>
                <b class="font-medium">{{ exportKindLabel(task.kind) }}</b>
                <span class="block text-[11.5px] text-muted">{{ exportMeta(task) }}</span>
              </span>
              <button
                v-if="task.status === 'DONE'"
                type="button"
                class="btn btn-ghost h-7 px-2.5 text-[12px]"
                :disabled="exportBusy === `task-${task.id}`"
                @click="downloadTask(task)"
              >下载</button>
              <button
                v-else-if="task.status === 'EXPIRED' || task.status === 'FAILED'"
                type="button"
                class="btn btn-ghost h-7 px-2.5 text-[12px]"
                :disabled="exportBusy === task.kind"
                @click="downloadTask(task)"
              >重新生成</button>
              <span v-else class="text-[11.5px] text-muted">生成中…</span>
            </li>
          </ul>
          <p v-else class="mt-3 text-[12.5px] text-muted">还没有导出任务：点击上方「导出学情 CSV / 导出报告 PDF」创建。</p>
          <p class="mt-2 text-[11.5px] leading-relaxed text-muted">下载链接默认 24 小时内有效；账号注销时会一并清理。</p>
        </div>
      </div>
    </section>
  </div>
</template>
