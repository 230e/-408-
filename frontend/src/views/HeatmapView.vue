<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Icon } from '@iconify/vue'
import { masteryApi, questionApi, statsApi } from '../api'
import { useAuthStore } from '../stores/auth'

const auth = useAuthStore()
const router = useRouter()

type ExamKey = 'NUM1' | 'NUM2' | 'NUM3'
const EXAMS: { value: ExamKey; label: string }[] = [
  { value: 'NUM1', label: '数学一' },
  { value: 'NUM2', label: '数学二' },
  { value: 'NUM3', label: '数学三' }
]
const EXAM_SHORT: Record<string, string> = { NUM1: '数一', NUM2: '数二', NUM3: '数三' }
const EXAM_HINT: Record<ExamKey, string> = {
  NUM1: '按 <code>exam_type=NUM1</code> 单独聚合：高数 56% · 线代 22% · 概率 22%。',
  NUM2: '按 <code>exam_type=NUM2</code> 单独聚合：已隐藏概率统计、曲线曲面积分与无穷级数；数二不考的内容不会出现在图里。',
  NUM3: '按 <code>exam_type=NUM3</code> 单独聚合：已隐藏曲线曲面积分；概率统计保留。'
}
const DEFAULT_HINT = '按 <code>exam_type=NUM1</code> 单独聚合。数二不考概率统计与无穷级数，混算会把考生导向不存在的大纲考点。'

const exam = ref<ExamKey>((auth.examType as ExamKey) || 'NUM1')
const overlay = ref(false)
const hintTouched = ref(false)
const loading = ref(true)
const errorMsg = ref('')
const refreshedAt = ref('')
const data = ref<any>({ examType: exam.value, kpLevel: 3, years: [], kps: [], cells: [] })
const masteryList = ref<any[]>([])
const selected = ref<{ kpId: number | null; year: number | null }>({ kpId: null, year: null })
const cellQuestions = ref<any[]>([])
const questionsLoading = ref(false)

const years = computed<number[]>(() => data.value.years || [])
const kps = computed<any[]>(() => data.value.kps || [])
const examHint = computed(() => (hintTouched.value ? EXAM_HINT[exam.value] : DEFAULT_HINT))
const cols = computed(() => `minmax(172px,1.4fr) repeat(${years.value.length || 1}, minmax(0,1fr))`)

const masteryMap = computed(() => {
  const map = new Map<number, number>()
  for (const row of masteryList.value) {
    map.set(Number(row.kpId), Number(row.p))
  }
  return map
})

const cellMap = computed(() => {
  const map = new Map<string, any>()
  for (const cell of data.value.cells || []) {
    map.set(`${cell.kpId}:${cell.year}`, cell)
  }
  return map
})

function cellOf(kpId: number, year: number) {
  return cellMap.value.get(`${kpId}:${year}`)
}

function scoreOf(kpId: number, year: number) {
  return Number(cellOf(kpId, year)?.score || 0)
}

function pOf(kpId: number) {
  return masteryMap.value.get(Number(kpId)) ?? 0.2
}

function colorFor(v: number) {
  if (!v) return '#f4f1ea'
  if (v <= 5) return 'rgba(194,64,42,.18)'
  if (v <= 10) return 'rgba(194,64,42,.38)'
  return 'rgba(194,64,42,.62)'
}

function bubbleStyle(v: number) {
  const size = v <= 5 ? 10 : v <= 10 ? 16 : 20
  return {
    width: `${size}px`,
    height: `${size}px`,
    background: v > 10 ? 'rgba(255,255,255,.9)' : 'rgba(194,64,42,.65)'
  }
}

function cellStyle(row: any, year: number) {
  const v = scoreOf(Number(row.kpId), year)
  const isSelected = selected.value.kpId === Number(row.kpId) && selected.value.year === year
  const weak = overlay.value && pOf(row.kpId) < 0.5
  let style = `background:${colorFor(v)};color:${v > 10 ? '#fff' : '#16202f'};`
  if (isSelected) style += 'box-shadow:inset 0 0 0 2px #16202f;'
  if (weak) style += 'outline:1px dashed rgba(194,64,42,.55);outline-offset:1px;'
  return style
}

const selectedRow = computed(() => kps.value.find((row) => Number(row.kpId) === Number(selected.value.kpId)))
const selectedCell = computed(() => {
  if (selected.value.kpId == null || selected.value.year == null) return null
  return cellOf(selected.value.kpId, selected.value.year) || null
})
const selectedScore = computed(() => Number(selectedCell.value?.score || 0))
const cellTitle = computed(() => `${selected.value.year ?? ''} 年 · ${selectedRow.value?.name || ''}`)
const cellMeta = computed(() => {
  if (!selectedCell.value || !selectedScore.value) {
    return '该年该考点未出题（或未收录），换个格子看看。'
  }
  const pText = pOf(Number(selected.value.kpId)).toFixed(2)
  const est = selectedCell.value.scoreEstimated ? '（含按题型估算的题，已标 *）' : ''
  return `该年该考点卷面分值 ${selectedScore.value} 分${est} · 我的掌握度 p ${pText}`
})
const practiceLink = computed(() => `/practice?examType=${exam.value}&year=${selected.value.year ?? ''}`)

const weakTop = computed(() => {
  const freqMap = new Map<number, number>()
  kps.value.forEach((row) => freqMap.set(Number(row.kpId), Number(row.examFrequency || 0)))
  return masteryList.value
    .filter((row) => Number(row.level) === 3 && Number(row.p) < 0.5)
    .sort((a, b) => (freqMap.get(Number(b.kpId)) || 0) - (freqMap.get(Number(a.kpId)) || 0))
    .slice(0, 4)
    .map((row) => ({ kpId: Number(row.kpId), name: row.kpName, p: Number(row.p) }))
})

function qTypeLabel(qType: number | null | undefined) {
  if (qType === 1) return '选择题'
  if (qType === 2) return '填空题'
  if (qType === 3) return '解答题'
  return '题目'
}

function scoreText(q: any) {
  if (q.score != null) return `${q.score} 分`
  return `${q.qType === 3 ? 10 : 5} 分（估算）`
}

function fmtNow() {
  const d = new Date()
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`
}

async function loadCellQuestions() {
  const kpId = selected.value.kpId
  const year = selected.value.year
  if (!kpId || !year) {
    cellQuestions.value = []
    return
  }
  questionsLoading.value = true
  try {
    const page = await questionApi.list({ examType: exam.value, year, kpId, page: 1, size: 20 })
    cellQuestions.value = page?.list || []
  } catch {
    cellQuestions.value = []
  } finally {
    questionsLoading.value = false
  }
}

function pickDefaultCell() {
  const ys = [...(data.value.years || [])].reverse()
  for (const y of ys) {
    for (const row of data.value.kps || []) {
      const cell = cellOf(Number(row.kpId), y)
      if (cell && Number(cell.count) > 0) {
        selected.value = { kpId: Number(row.kpId), year: y }
        loadCellQuestions()
        return
      }
    }
  }
  selected.value = { kpId: data.value.kps?.[0] ? Number(data.value.kps[0].kpId) : null, year: ys[0] ?? null }
  cellQuestions.value = []
}

async function loadHeatmap() {
  loading.value = true
  errorMsg.value = ''
  try {
    const res = await statsApi.heatmap({ examType: exam.value })
    data.value = res || { examType: exam.value, kpLevel: 3, years: [], kps: [], cells: [] }
    refreshedAt.value = fmtNow()
    pickDefaultCell()
  } catch (error: any) {
    errorMsg.value = error?.message || '热力图加载失败'
    data.value = { examType: exam.value, kpLevel: 3, years: [], kps: [], cells: [] }
    selected.value = { kpId: null, year: null }
    cellQuestions.value = []
  } finally {
    loading.value = false
  }
}

function switchExam(type: ExamKey) {
  if (exam.value === type) return
  exam.value = type
  hintTouched.value = true
  loadHeatmap()
}

function selectCell(kpId: number, year: number) {
  selected.value = { kpId, year }
  loadCellQuestions()
}

onMounted(async () => {
  masteryApi
    .kps()
    .then((rows) => {
      masteryList.value = rows || []
    })
    .catch(() => {
      masteryList.value = []
    })
  await loadHeatmap()
})
</script>

<template>
  <div class="mx-auto max-w-[1240px] px-7 py-6">
    <!-- 控制条 -->
    <section class="rounded-2xl border border-line bg-white p-5">
      <div class="flex flex-wrap items-center gap-x-4 gap-y-3">
        <div>
          <h2 class="font-serif text-[20px] font-semibold">年份 × 考点热力图</h2>
          <p class="mt-0.5 text-[12.5px] text-muted">颜色深浅 = 该年该考点分值（卷面分），圆点大小同上；点格子筛出当年真题。</p>
        </div>
        <div class="ml-auto flex flex-wrap items-center gap-2">
          <div class="flex items-center gap-1 rounded-xl bg-[#f4f1ea] p-1" role="group" aria-label="科类">
            <button
              v-for="item in EXAMS"
              :key="item.value"
              type="button"
              class="h-8 rounded-lg px-3.5 text-[13px] font-medium text-ink-soft aria-pressed:bg-white aria-pressed:text-ink aria-pressed:shadow-sm"
              :aria-pressed="String(exam === item.value)"
              @click="switchExam(item.value)"
            >
              {{ item.label }}
            </button>
          </div>
          <label class="inline-flex cursor-pointer items-center gap-2 rounded-lg border border-line px-3 py-2 text-[12.5px] text-ink-soft">
            <input v-model="overlay" type="checkbox" class="size-4 accent-[#c2402a]">叠加我的薄弱（p &lt; 0.5）
          </label>
        </div>
      </div>
      <p class="mt-3 rounded-lg bg-[#faf8f2] px-3 py-2 text-[12px] leading-relaxed text-muted" v-html="examHint"></p>
    </section>

    <!-- 热力图 -->
    <section class="mt-5 rounded-2xl border border-line bg-white p-5">
      <div class="overflow-x-auto">
        <div class="min-w-[860px]">
          <div v-if="loading" class="rounded-xl border border-dashed border-line px-4 py-10 text-center text-[12.5px] text-muted">正在聚合年份 × 考点矩阵…</div>
          <div v-else-if="errorMsg" class="rounded-xl border border-dashed border-line px-4 py-10 text-center text-[12.5px] text-accent-ink">{{ errorMsg }}</div>
          <div v-else-if="!years.length || !kps.length" class="rounded-xl border border-dashed border-line px-4 py-10 text-center text-[12.5px] text-muted">
            该科类暂无已导入的真题，先在管理后台导入题源 JSON 后即可生成热力图。
          </div>
          <div v-else class="space-y-1.5">
            <div class="grid items-center gap-1.5" :style="{ gridTemplateColumns: cols }">
              <span class="text-[11.5px] text-muted">考点 \ 年份</span>
              <span
                v-for="(y, ci) in years"
                :key="y"
                class="text-center text-[11.5px] tabular"
                :class="ci === years.length - 1 ? 'font-semibold text-accent-ink' : 'text-muted'"
              >{{ String(y).slice(2) }}</span>
            </div>
            <div class="mt-1 space-y-1.5">
              <div v-for="row in kps" :key="row.kpId" class="grid items-center gap-1.5" :style="{ gridTemplateColumns: cols }">
                <span class="flex min-w-0 items-center justify-end pr-1 text-right text-[12.5px] leading-tight">
                  <span class="truncate">{{ row.name }}</span>
                  <span v-if="overlay && pOf(row.kpId) < 0.5" class="chip ml-1.5 bg-accent/10 text-accent-ink">薄弱</span>
                </span>
                <button
                  v-for="y in years"
                  :key="y"
                  type="button"
                  class="hcell relative flex h-10 items-center justify-center rounded-lg text-[11.5px] tabular transition hover:ring-2 hover:ring-[#c9c2b3]"
                  :style="cellStyle(row, y)"
                  :aria-label="`${row.name} ${y} 年 ${scoreOf(row.kpId, y)} 分`"
                  @click="selectCell(Number(row.kpId), y)"
                >
                  <span v-if="scoreOf(row.kpId, y)" class="bubble rounded-full" :style="bubbleStyle(scoreOf(row.kpId, y))"></span>
                  <span v-if="cellOf(Number(row.kpId), y)?.scoreEstimated && scoreOf(row.kpId, y)" class="absolute right-1 top-0.5 text-[10px] text-accent">*</span>
                </button>
              </div>
            </div>
          </div>
        </div>
      </div>
      <div class="mt-4 flex flex-wrap items-center gap-x-5 gap-y-2 border-t border-line-2 pt-3.5 text-[11.5px] text-muted">
        <span class="inline-flex items-center gap-1.5"><i class="size-3 rounded-[3px] ring-1 ring-line" style="background:#f4f1ea"></i>未考</span>
        <span class="inline-flex items-center gap-1.5"><i class="size-3 rounded-[3px]" style="background:rgba(194,64,42,.18)"></i>5 分</span>
        <span class="inline-flex items-center gap-1.5"><i class="size-3 rounded-[3px]" style="background:rgba(194,64,42,.38)"></i>10 分</span>
        <span class="inline-flex items-center gap-1.5"><i class="size-3 rounded-[3px]" style="background:rgba(194,64,42,.62)"></i>12 分</span>
        <span class="inline-flex items-center gap-1.5"><span class="text-accent">*</span>录入时 score 为空，按题型估算（scoreEstimated=true）</span>
        <span class="ml-auto">最近刷新：{{ refreshedAt || '—' }} · 缓存 <code class="rounded bg-[#f1eee6] px-1 py-0.5">cache:heatmap:{{ exam }}</code></span>
      </div>
    </section>

    <div class="mt-5 grid gap-5 xl:grid-cols-[minmax(0,1fr)_306px]">
      <!-- 选中格子的真题 -->
      <section class="min-w-0 rounded-2xl border border-line bg-white p-5">
        <div class="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h3 class="text-[15px] font-semibold">{{ cellTitle }}</h3>
            <p class="mt-1 text-[12.5px] text-muted">{{ cellMeta }}</p>
          </div>
          <router-link :to="practiceLink" class="btn btn-primary h-9">去做 {{ selected.year ?? '' }} 年这套卷</router-link>
        </div>
        <ul class="mt-4 space-y-3">
          <li v-if="questionsLoading" class="rounded-xl border border-dashed border-line px-4 py-6 text-center text-[12.5px] text-muted">正在加载该格子的真题…</li>
          <template v-else-if="cellQuestions.length">
            <li v-for="q in cellQuestions" :key="q.id" class="flex flex-wrap items-center gap-3 rounded-xl border border-line-2 p-3.5">
              <span class="min-w-0 flex-1 text-[13px] font-medium">
                {{ q.year }} · {{ EXAM_SHORT[q.examType] || '数一' }} · 第 {{ q.qNo }} 题 · {{ qTypeLabel(q.qType) }} · {{ scoreText(q) }}
              </span>
              <div class="flex gap-2">
                <router-link :to="`/question/${q.id}`" class="btn btn-ghost h-8 px-3 text-[12px]">去做题</router-link>
                <button type="button" class="btn btn-ghost h-8 px-3 text-[12px]" @click="router.push({ path: '/tutor', query: { kpId: selected.kpId } })">
                  <Icon icon="lucide:sparkles" class="text-[13px] text-sky" aria-hidden="true" />问智能体
                </button>
              </div>
            </li>
          </template>
          <li v-else class="rounded-xl border border-dashed border-line px-4 py-6 text-center text-[12.5px] text-muted">这一年这一考点没有题目记录，点击其他格子继续。</li>
        </ul>
      </section>

      <aside class="min-w-0 space-y-5">
        <section class="rounded-2xl border border-line bg-white p-5">
          <h3 class="text-[14px] font-semibold">怎么读这张图</h3>
          <ul class="mt-3 space-y-2 text-[12.5px] leading-relaxed text-ink-soft">
            <li>· 横向看一个考点历年的出题节奏：是年年考，还是隔年考。</li>
            <li>· 纵向看一年里分值集中在哪里，判断整套卷的复习重心。</li>
            <li>· 叠加「我的薄弱」后，深色格 + 红框的考点就是提分 ROI 最高的位置。</li>
          </ul>
          <p class="mt-3 text-[11.5px] leading-relaxed text-muted">考频「历年平均分值」与卷面分值口径分开：热力图用卷面分值真值，列表里的「考频」是统计量。</p>
        </section>
        <section class="rounded-2xl border border-line bg-white p-5">
          <h3 class="text-[14px] font-semibold">上榜的薄弱 × 高频</h3>
          <ul v-if="weakTop.length" class="mt-3 space-y-3 text-[12.5px]">
            <li v-for="item in weakTop" :key="item.kpId">
              <div class="flex justify-between"><span>{{ item.name }}</span><span class="tabular text-muted">p {{ item.p.toFixed(2) }}</span></div>
              <div class="mbar mt-1.5"><span :style="{ width: `${Math.round(item.p * 100)}%`, background: '#c2402a' }"></span></div>
            </li>
          </ul>
          <p v-else class="mt-3 text-[12.5px] leading-relaxed text-muted">暂无明显薄弱考点（p &lt; 0.5），先去做几套真题让模型观测你的掌握度。</p>
          <router-link to="/plan" class="btn btn-ghost mt-4 h-9 w-full">让计划优先排这些考点</router-link>
        </section>
      </aside>
    </div>
  </div>
</template>
