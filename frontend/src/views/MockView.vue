<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { Icon } from '@iconify/vue'
import * as echarts from 'echarts'
import { mockApi, questionApi } from '../api'
import { useAuthStore } from '../stores/auth'
import { renderLatex } from '../utils/latex'
import { toast, wip } from '../utils/toast'

const auth = useAuthStore()

const EXAM_LABEL: Record<string, string> = { NUM1: '数学一', NUM2: '数学二', NUM3: '数学三' }
const TYPE_LABEL: Record<number, string> = { 1: '选择题', 2: '填空题', 3: '解答题' }
const DURATION_MIN = 180

interface StepAnswer {
  seq: number
  selfRate?: string
  keyExpr?: string
}

const view = ref<'start' | 'exam' | 'report'>('start')
const loading = ref(true)
const papers = ref<any[]>([])
const history = ref<any[]>([])
const selectedPaperId = ref<number | null>(null)
const starting = ref(false)
const submitting = ref(false)

const session = ref<any>(null)
const answers = reactive<Record<number, { answer: string; stepResults: StepAnswer[]; selfRating?: number }>>({})
const flags = reactive(new Set<number>())
const currentIdx = ref(0)
const nowMs = ref(Date.now())
const enterAt = ref(Date.now())
const costMap = reactive<Record<number, number>>({})
const reportFull = ref<any>(null)
let tickId: number | undefined
let autoSubmitted = false
const chartEl = ref<HTMLDivElement | null>(null)
let chart: echarts.ECharts | null = null

const examLabel = computed(() => EXAM_LABEL[auth.examType] || '数学一')
const paperStatusMap = computed(() => {
  const map = new Map<number, any>()
  for (const row of history.value) {
    if (!map.has(Number(row.paperId))) map.set(Number(row.paperId), row)
  }
  return map
})
const lastSubmitted = computed(() => history.value.find((row) => row.status === 'SUBMITTED') || null)
const selectedPaper = computed(() => papers.value.find((p) => Number(p.id) === Number(selectedPaperId.value)) || null)
const selectedStatus = computed(() => (selectedPaper.value ? paperStatus(selectedPaper.value) : null))
const questions = computed<any[]>(() => session.value?.questions || [])
const currentQ = computed<any | null>(() => questions.value[currentIdx.value] || null)
const currentAnswer = computed<any>(() => (currentQ.value ? answers[currentQ.value.questionId] : null))
const remainingSec = computed(() => {
  if (!session.value?.deadlineAt) return 0
  return Math.max(0, Math.floor((new Date(session.value.deadlineAt).getTime() - nowMs.value) / 1000))
})
const remainingText = computed(() => {
  const s = remainingSec.value
  return `${String(Math.floor(s / 60)).padStart(2, '0')}:${String(s % 60).padStart(2, '0')}`
})
const answeredCount = computed(() => questions.value.filter((q) => isAnswered(q)).length)
const sessionPaperLabel = computed(() => {
  const p = session.value?.paper
  return p ? `${p.year} · ${EXAM_LABEL[p.examType] || '数学'}` : ''
})

const report = computed(() => {
  const data = reportFull.value
  if (!data) return null
  const stats = data.stats || {}
  const objectiveScore = Number(data.objectiveScore || 0)
  const subjectiveRate = data.subjectiveRate == null ? null : Number(data.subjectiveRate)
  const subjectiveFull = Number(stats.subjectiveFull || 0)
  const refScore = Math.round(objectiveScore + (subjectiveRate || 0) * subjectiveFull)
  const list = data.questions || []
  const wrongObjective = list.filter((q: any) => Number(q.qType) !== 3 && q.correct === 0)
  const lowSubjective = list.filter((q: any) => Number(q.qType) === 3 && stepRateOf(q) < 0.8)
  return {
    data,
    stats,
    objectiveScore,
    subjectiveRate,
    subjectiveFull,
    refScore,
    paper: data.paper || {},
    list,
    wrongObjective,
    lowSubjective,
    unanswered: Number(stats.unanswered || 0),
    isExpired: data.status === 'EXPIRED'
  }
})

function fmtNum(value: any) {
  if (value == null) return '—'
  const n = Number(value)
  return Number.isInteger(n) ? String(n) : n.toFixed(1)
}
function isObjective(q: any) {
  return Number(q.qType) !== 3
}
function ensureAnswer(qid: number) {
  if (!answers[qid]) {
    answers[qid] = { answer: '', stepResults: [] }
  }
  return answers[qid]
}
function isAnswered(q: any) {
  const a = answers[q.questionId]
  if (!a) return false
  if (isObjective(q)) return String(a.answer || '').trim() !== ''
  return (a.stepResults || []).some((s) => Boolean(s.selfRate))
}
function stepRateOf(q: any) {
  const total = (q.steps || []).length || 1
  const ok = (q.stepResults || []).filter((s: any) => s.selfRate === 'OK').length
  return Math.min(1, ok / total)
}
function paperStatus(paper: any) {
  const row = paperStatusMap.value.get(Number(paper.id))
  if (!row) {
    return { label: '未做过 · 建议用于阶段小测', chip: '可选', chipCls: 'bg-[#f1eee6] text-ink-soft', mockId: null as number | null }
  }
  if (row.status === 'RUNNING') {
    const mins = Math.max(1, Math.round(Number(row.remainingSec || 0) / 60))
    return { label: `上次中断 · 剩余 ${mins} 分钟，可恢复现场`, chip: '可恢复', chipCls: 'bg-[#fdf3e1] text-[#7a5010]', mockId: Number(row.mockId) }
  }
  if (row.status === 'SUBMITTED') {
    return { label: `已做过 · 客观题 ${fmtNum(row.objectiveScore)} 分`, chip: '重做', chipCls: 'bg-[#f1eee6] text-ink-soft', mockId: null as number | null }
  }
  return { label: '上次超时未交卷', chip: '重做', chipCls: 'bg-[#f1eee6] text-ink-soft', mockId: null as number | null }
}
function lastUsedText(row: any) {
  const mins = Math.max(1, Math.round(Number(row.usedSec || 0) / 60))
  return `${mins} 分钟`
}
function lastRateText(row: any) {
  return row.subjectiveRate == null ? '—' : Number(row.subjectiveRate).toFixed(2)
}
function difficultyDots(difficulty: any) {
  const d = Number(difficulty || 1)
  const on = Math.min(3, Math.max(1, Math.ceil((d * 3) / 5)))
  return '●'.repeat(on) + '○'.repeat(3 - on)
}
function optionEntries(q: any) {
  const options = q?.tags?.options
  if (!options || typeof options !== 'object') return []
  return Object.entries(options).map(([key, text]) => ({ key, text: String(text) }))
}
function formatTime(value: any) {
  return String(value || '').replace('T', ' ').slice(0, 16)
}

async function loadStart() {
  loading.value = true
  try {
    const [papersRes, historyRes] = await Promise.allSettled([
      questionApi.papers(auth.examType),
      mockApi.history(1, 20)
    ])
    papers.value = papersRes.status === 'fulfilled' ? papersRes.value || [] : []
    history.value = historyRes.status === 'fulfilled' ? historyRes.value?.list || [] : []
    if (papers.value.length) {
      const untouched = papers.value.find((p) => !paperStatusMap.value.has(Number(p.id)))
      selectedPaperId.value = Number((untouched || papers.value[0]).id)
    } else {
      selectedPaperId.value = null
    }
  } finally {
    loading.value = false
  }
}

function pickPaper(paper: any) {
  selectedPaperId.value = Number(paper.id)
}

function enterExam(data: any) {
  session.value = data
  for (const key of Object.keys(answers)) {
    delete answers[Number(key)]
  }
  flags.clear()
  for (const q of data.questions || []) {
    const a = ensureAnswer(q.questionId)
    a.answer = q.answerSnapshot || ''
    a.stepResults = Array.isArray(q.stepResults) ? q.stepResults : []
    a.selfRating = q.selfRating ?? undefined
    costMap[q.questionId] = Number(q.costMs || 0)
  }
  currentIdx.value = 0
  enterAt.value = Date.now()
  nowMs.value = Date.now()
  autoSubmitted = false
  view.value = 'exam'
  window.clearInterval(tickId)
  tickId = window.setInterval(() => {
    nowMs.value = Date.now()
    if (remainingSec.value <= 0 && !autoSubmitted) {
      autoSubmitted = true
      toast('模考超时，系统自动交卷')
      void submitExam(true)
    }
  }, 1000)
  window.scrollTo({ top: 0 })
}

async function beginExam() {
  const paper = selectedPaper.value
  if (!paper) return
  const status = paperStatus(paper)
  if (status.mockId) {
    await resumeExam(status.mockId)
    return
  }
  if (starting.value) return
  starting.value = true
  try {
    const data = await mockApi.start(Number(paper.id))
    enterExam(data)
  } catch (error: any) {
    toast(error?.message || '开始模考失败')
  } finally {
    starting.value = false
  }
}

async function viewReport(mockId: number) {
  try {
    const data = await mockApi.resume(mockId)
    if (data.status === 'RUNNING') {
      enterExam(data)
      return
    }
    reportFull.value = data
    view.value = 'report'
    window.scrollTo({ top: 0 })
    await nextTick()
    drawChart()
  } catch (error: any) {
    toast(error?.message || '加载模考报告失败')
  }
}

async function resumeExam(mockId: number) {
  await viewReport(mockId)
}

function flushTime() {
  const q = currentQ.value
  if (!q) return
  costMap[q.questionId] = (costMap[q.questionId] || 0) + Math.max(0, Date.now() - enterAt.value)
  enterAt.value = Date.now()
}
function currentCost(qid: number) {
  const base = costMap[qid] || 0
  return base + (currentQ.value?.questionId === qid ? Math.max(0, Date.now() - enterAt.value) : 0)
}

async function persist(q: any) {
  if (!session.value || session.value.status !== 'RUNNING') return
  const a = ensureAnswer(q.questionId)
  const body: any = {
    questionId: q.questionId,
    answerSnapshot: a.answer || null,
    costMs: currentCost(q.questionId)
  }
  if (!isObjective(q)) {
    body.stepResults = (a.stepResults || []).length ? a.stepResults : null
    const total = (q.steps || []).length || 1
    const okCount = (a.stepResults || []).filter((s) => s.selfRate === 'OK').length
    body.selfRating = okCount > 0 ? Math.max(1, Math.round((okCount / total) * 5)) : null
  }
  try {
    await mockApi.saveAnswer(session.value.mockId, body)
  } catch {
    // 超时等错误由计时器与交卷流程处理
  }
}

function selectOption(q: any, key: string) {
  ensureAnswer(q.questionId).answer = key
  void persist(q)
}
function onBlankInput(q: any, value: string) {
  ensureAnswer(q.questionId).answer = value
}
function onBlankCommit(q: any) {
  void persist(q)
}
function setRate(q: any, seq: number, rate: string) {
  const a = ensureAnswer(q.questionId)
  const row = a.stepResults.find((s) => s.seq === seq)
  if (row) {
    row.selfRate = rate
  } else {
    a.stepResults.push({ seq, selfRate: rate })
  }
  a.stepResults.sort((x, y) => x.seq - y.seq)
  void persist(q)
}
function setKeyExpr(q: any, seq: number, value: string) {
  const a = ensureAnswer(q.questionId)
  const row = a.stepResults.find((s) => s.seq === seq)
  if (row) {
    row.keyExpr = value
  } else {
    a.stepResults.push({ seq, keyExpr: value })
  }
}
function stepRateOfCurrent(q: any, seq: number) {
  return ensureAnswer(q.questionId).stepResults.find((s) => s.seq === seq)?.selfRate || ''
}
function stepKeyExpr(q: any, seq: number) {
  return ensureAnswer(q.questionId).stepResults.find((s) => s.seq === seq)?.keyExpr || ''
}
function toggleFlag(q: any) {
  if (flags.has(q.qNo)) {
    flags.delete(q.qNo)
  } else {
    flags.add(q.qNo)
  }
}
function goTo(index: number) {
  if (index < 0 || index >= questions.value.length) return
  flushTime()
  currentIdx.value = index
  enterAt.value = Date.now()
}
function prevQ() {
  goTo(currentIdx.value - 1)
}
function nextQ() {
  goTo(currentIdx.value + 1)
}

async function submitExam(auto = false) {
  if (submitting.value || !session.value) return
  const unanswered = questions.value.filter((q) => !isAnswered(q)).length
  if (!auto && !window.confirm(unanswered > 0 ? `还有 ${unanswered} 题未作答，确认交卷吗？交卷后不能修改。` : '确认交卷吗？交卷后不能修改。')) {
    return
  }
  submitting.value = true
  window.clearInterval(tickId)
  try {
    flushTime()
    for (const q of questions.value) {
      await persist(q)
    }
    await mockApi.submit(session.value.mockId)
    const full = await mockApi.resume(session.value.mockId)
    reportFull.value = full
    view.value = 'report'
    window.scrollTo({ top: 0 })
    await nextTick()
    drawChart()
  } catch (error: any) {
    toast(error?.message || '交卷失败')
    try {
      const full = await mockApi.resume(session.value.mockId)
      if (full.status !== 'RUNNING') {
        reportFull.value = full
        view.value = 'report'
        window.scrollTo({ top: 0 })
        await nextTick()
        drawChart()
      }
    } catch {
      // ignore
    }
  } finally {
    submitting.value = false
  }
}

function backToStart() {
  window.clearInterval(tickId)
  session.value = null
  reportFull.value = null
  view.value = 'start'
  window.scrollTo({ top: 0 })
  void loadStart()
}

function drawChart() {
  const data = report.value
  if (!data || !chartEl.value) return
  chart = chart || echarts.init(chartEl.value)
  const labels: string[] = []
  const inSuggest: number[] = []
  const over: number[] = []
  for (const q of data.list) {
    const minutes = Number((Number(q.costMs || 0) / 60000).toFixed(1))
    const suggest = Number(q.qType) === 3 ? 12 : 3
    labels.push(`Q${q.qNo}`)
    inSuggest.push(Math.min(minutes, suggest))
    over.push(Number(Math.max(0, minutes - suggest).toFixed(1)))
  }
  chart.setOption({
    tooltip: {
      trigger: 'axis',
      backgroundColor: '#16202f',
      borderWidth: 0,
      textStyle: { color: '#f4f1ea', fontSize: 12 },
      formatter: (params: any[]) => {
        const label = params?.[0]?.axisValue || ''
        const total = params.reduce((sum, item) => sum + Number(item.value || 0), 0)
        return `${label} · 用时 ${total.toFixed(1)} 分钟`
      }
    },
    legend: {
      right: 0,
      top: 0,
      itemWidth: 10,
      itemHeight: 10,
      textStyle: { color: '#616976', fontSize: 11 },
      data: ['建议内', '超出建议']
    },
    grid: { left: 36, right: 8, top: 30, bottom: 24 },
    xAxis: {
      type: 'category',
      data: labels,
      axisLine: { lineStyle: { color: '#e4dfd4' } },
      axisTick: { show: false },
      axisLabel: { color: '#616976', fontSize: 10, interval: 0, rotate: labels.length > 12 ? 45 : 0 }
    },
    yAxis: {
      type: 'value',
      name: '分钟',
      nameTextStyle: { color: '#616976', fontSize: 11 },
      splitLine: { lineStyle: { color: '#efebe3' } },
      axisLabel: { color: '#616976', fontSize: 11 }
    },
    series: [
      { name: '建议内', type: 'bar', stack: 'time', barMaxWidth: 16, itemStyle: { color: '#2e5a8f' }, data: inSuggest },
      { name: '超出建议', type: 'bar', stack: 'time', barMaxWidth: 16, itemStyle: { color: '#c2402a' }, data: over }
    ]
  })
}

onMounted(loadStart)
onBeforeUnmount(() => {
  window.clearInterval(tickId)
  chart?.dispose()
  chart = null
})
</script>

<template>
  <div class="mx-auto max-w-[1240px] px-7 py-6">
    <!-- ===== 考前须知 ===== -->
    <template v-if="view === 'start'">
      <div class="grid gap-5 xl:grid-cols-[1.25fr_1fr]">
        <section class="rounded-2xl border border-line bg-white p-6">
          <div class="flex flex-wrap items-center gap-2">
            <span class="chip bg-ink text-white">{{ examLabel }} · 整卷模考</span>
            <span class="chip bg-[#f1eee6] text-ink-soft">{{ selectedPaper ? `${selectedPaper.year} 年真题` : '暂无试卷' }}</span>
          </div>
          <h2 class="mt-4 font-serif text-[26px] font-semibold leading-tight">
            {{ selectedPaper ? `${selectedPaper.year} 年 · ${examLabel}真题（整卷模考）` : '整卷模考' }}
          </h2>
          <p class="mt-2 text-[13.5px] leading-relaxed text-ink-soft">
            按考场规则限时 {{ DURATION_MIN }} 分钟，服务端计时与逐题答案快照；断线或关闭页面后回来可以恢复现场。
          </p>

          <div class="mt-5 grid gap-3 sm:grid-cols-3">
            <div class="rounded-xl bg-[#f7f4ec] p-3">
              <p class="text-[11.5px] text-muted">题量</p>
              <p class="tabular mt-1 text-[20px] font-semibold leading-none">{{ selectedPaper?.qCount ?? '—' }} <span class="text-[12px] font-normal text-muted">题</span></p>
            </div>
            <div class="rounded-xl bg-[#f7f4ec] p-3">
              <p class="text-[11.5px] text-muted">满分</p>
              <p class="tabular mt-1 text-[20px] font-semibold leading-none">150 <span class="text-[12px] font-normal text-muted">分</span></p>
            </div>
            <div class="rounded-xl bg-[#f7f4ec] p-3">
              <p class="text-[11.5px] text-muted">限时</p>
              <p class="tabular mt-1 text-[20px] font-semibold leading-none">{{ DURATION_MIN }} <span class="text-[12px] font-normal text-muted">分钟</span></p>
            </div>
          </div>

          <ul class="mt-5 space-y-2.5 text-[13px] leading-relaxed text-ink-soft">
            <li class="flex gap-2"><span class="mt-[7px] size-1.5 flex-none rounded-full bg-accent"></span>限时 {{ DURATION_MIN }} 分钟，服务端计时；超时后提交返回 4004。</li>
            <li class="flex gap-2"><span class="mt-[7px] size-1.5 flex-none rounded-full bg-accent"></span>模考不写掌握度、不进错题本、不进复习排期，只做诊断。</li>
            <li class="flex gap-2"><span class="mt-[7px] size-1.5 flex-none rounded-full bg-accent"></span>交卷幂等：重复提交返回首次结果，不重复扣分。</li>
            <li class="flex gap-2"><span class="mt-[7px] size-1.5 flex-none rounded-full bg-accent"></span>中途可逐题暂存，刷新/换设备可恢复现场（已答内容自动保存）。</li>
          </ul>

          <div class="mt-6 flex flex-wrap items-center gap-3">
            <button type="button" class="btn btn-primary h-11 px-6 text-[14.5px]" :disabled="!selectedPaper || starting" @click="beginExam">
              <Icon icon="lucide:play" class="text-[15px]" aria-hidden="true" />
              {{ selectedStatus?.mockId ? '恢复上次模考' : `开始考试（${DURATION_MIN} 分钟）` }}
            </button>
            <p v-if="!papers.length && !loading" class="text-[12.5px] text-muted">题库暂无试卷：到管理后台导入题源后自动出现。</p>
          </div>
          <p class="mt-3 text-[11.5px] leading-relaxed text-muted">
            POST /api/mock/exams 同卷重复开考返回 4006；有进行中的场次请点「恢复上次模考」。
          </p>
        </section>

        <aside class="min-w-0 space-y-5">
          <section class="rounded-2xl border border-line bg-white p-5">
            <div class="flex items-center justify-between">
              <h3 class="text-[14px] font-semibold">选择一套卷</h3>
              <span class="text-[11.5px] text-muted">{{ papers.length }} 套可用</span>
            </div>
            <div v-if="papers.length" class="mt-3 space-y-2">
              <button
                v-for="paper in papers"
                :key="paper.id"
                type="button"
                class="flex w-full items-center gap-3 rounded-xl border border-line px-3.5 py-3 text-left transition hover:border-[#c9c2b3] aria-pressed:border-ink aria-pressed:bg-[#faf8f2]"
                :aria-pressed="String(Number(selectedPaperId) === Number(paper.id))"
                @click="pickPaper(paper)"
              >
                <span class="min-w-0 flex-1">
                  <span class="block text-[13.5px] font-medium">{{ paper.year }} 年 · {{ EXAM_LABEL[paper.examType] || '数学' }}真题</span>
                  <span class="mt-0.5 block text-[11.5px] text-muted">{{ paperStatus(paper).label }}</span>
                </span>
                <span class="chip" :class="paperStatus(paper).chipCls">{{ paperStatus(paper).chip }}</span>
              </button>
            </div>
            <p v-else-if="loading" class="mt-3 text-[12.5px] text-muted">正在加载试卷…</p>
            <p v-else class="mt-3 text-[12.5px] text-muted">暂无试卷：到管理后台导入题源后自动出现。</p>
          </section>

          <section class="ink-panel rounded-2xl p-5 text-white">
            <p class="text-[11.5px] tracking-[0.16em] text-white/50">上次模考</p>
            <template v-if="lastSubmitted">
              <p class="mt-1.5 text-[12.5px] text-white/65">{{ lastSubmitted.year }} · {{ EXAM_LABEL[lastSubmitted.examType] || '数学' }}真题 · 已交卷</p>
              <p class="mt-2 text-[30px] font-semibold leading-none">
                {{ fmtNum(lastSubmitted.objectiveScore) }}<span class="text-[13px] font-normal text-white/50"> 分（客观题）</span>
              </p>
              <p class="mt-2 text-[12.5px] text-white/60">
                主观题折算 {{ lastRateText(lastSubmitted) }} · 用时 {{ lastUsedText(lastSubmitted) }} · 交卷 {{ formatTime(lastSubmitted.submittedAt) }}
              </p>
              <button type="button" class="btn mt-4 h-9 w-full border-white/20 bg-white/10 text-white hover:bg-white/15" @click="viewReport(Number(lastSubmitted.mockId))">查看上次报告</button>
            </template>
            <template v-else>
              <p class="mt-2 text-[13px] leading-relaxed text-white/65">暂无模考记录：完成一次整卷模考后这里会出现报告。</p>
              <button type="button" class="btn mt-4 h-9 w-full cursor-not-allowed border-white/10 bg-white/[0.06] text-white/40" disabled>暂无报告</button>
            </template>
          </section>
        </aside>
      </div>
    </template>

    <!-- ===== 考试中 ===== -->
    <template v-else-if="view === 'exam' && currentQ">
      <div class="flex flex-wrap items-center gap-3 rounded-2xl border border-line bg-white px-5 py-3">
        <span class="chip bg-ink text-white">{{ sessionPaperLabel }}</span>
        <span class="text-[12px] text-muted">服务端计时中 · 答案快照自动保存</span>
        <span class="chip tabular" :class="remainingSec <= 300 ? 'bg-accent/10 text-accent-ink' : 'bg-[#f1eee6] text-ink-soft'">
          <Icon icon="lucide:timer" class="text-[13px]" aria-hidden="true" />剩余 {{ remainingText }}
        </span>
        <button type="button" class="btn btn-primary ml-auto h-9 px-5" :disabled="submitting" @click="submitExam()">交卷</button>
      </div>

      <div class="mt-5 grid gap-5 xl:grid-cols-[minmax(0,1fr)_260px]">
        <section class="min-w-0 rounded-2xl border border-line bg-white p-6">
          <div class="flex flex-wrap items-center gap-2">
            <span class="chip bg-accent/10 text-accent-ink">第 {{ currentQ.qNo }} 题 · {{ TYPE_LABEL[Number(currentQ.qType)] || '题目' }} · {{ fmtNum(currentQ.score) }} 分{{ currentQ.scoreEstimated ? '（估算）' : '' }}</span>
            <span class="chip bg-[#f1eee6] text-ink-soft">难度 {{ difficultyDots(currentQ.difficulty) }}</span>
            <span class="chip bg-[#f1eee6] text-ink-soft">已答 {{ answeredCount }} / {{ questions.length }}</span>
            <button v-if="flags.has(currentQ.qNo)" type="button" class="chip bg-[#fdf3e1] text-[#7a5010]" @click="toggleFlag(currentQ)">已标记待查</button>
          </div>

          <div class="mt-5 text-[15.5px] leading-9" v-html="renderLatex(currentQ.stem)"></div>

          <!-- 选择题 -->
          <div v-if="Number(currentQ.qType) === 1" class="mt-5 grid gap-2.5 sm:grid-cols-2">
            <button
              v-for="opt in optionEntries(currentQ)"
              :key="opt.key"
              type="button"
              class="flex items-center gap-3 rounded-xl border border-line px-4 py-3 text-left text-[14px] hover:border-[#c9c2b3] aria-pressed:border-accent aria-pressed:bg-[#fdf6f3]"
              :aria-pressed="String(currentAnswer?.answer === opt.key)"
              @click="selectOption(currentQ, opt.key)"
            >
              <span class="grid size-6 flex-none place-items-center rounded-full border border-line text-[12px] font-semibold">{{ opt.key }}</span>
              <span v-html="renderLatex(opt.text)"></span>
            </button>
          </div>

          <!-- 填空题 -->
          <div v-else-if="Number(currentQ.qType) === 2" class="mt-5">
            <label class="mb-1.5 block text-[12.5px] font-medium text-ink-soft" :for="`blank-${currentQ.questionId}`">你的答案</label>
            <input
              :id="`blank-${currentQ.questionId}`"
              type="text"
              inputmode="text"
              autocomplete="off"
              class="field max-w-[300px]"
              placeholder="填写结果，提交后按规则判分"
              :value="currentAnswer?.answer || ''"
              @input="onBlankInput(currentQ, ($event.target as HTMLInputElement).value)"
              @change="onBlankCommit(currentQ)"
            >
          </div>

          <!-- 解答题 -->
          <div v-else class="mt-5">
            <div class="rounded-xl border border-line-2 bg-[#faf8f2] px-4 py-3 text-[12.5px] leading-relaxed text-ink-soft">
              解答题在模考中不展示解析：先按自己的思路作答，再逐步骤三档自评（做对 / 卡住 / 不会），交卷后按分步折算通过率。
            </div>
            <div v-if="currentQ.steps?.length" class="mt-4 space-y-3">
              <div v-for="step in currentQ.steps" :key="step.seq" class="rounded-xl border border-line px-4 py-3">
                <div class="flex flex-wrap items-center gap-2">
                  <span class="grid size-6 flex-none place-items-center rounded-full bg-ink text-[11.5px] font-semibold text-white">{{ step.seq }}</span>
                  <span class="min-w-0 flex-1 text-[13px] font-medium">{{ step.action || `步骤 ${step.seq}` }}</span>
                  <div class="flex gap-1.5">
                    <button type="button" class="rounded-lg border px-2.5 py-1 text-[12px]" :class="stepRateOfCurrent(currentQ, step.seq) === 'OK' ? 'border-teal bg-teal text-white' : 'border-line bg-white text-ink-soft hover:border-[#c9c2b3]'" @click="setRate(currentQ, step.seq, 'OK')">做对</button>
                    <button type="button" class="rounded-lg border px-2.5 py-1 text-[12px]" :class="stepRateOfCurrent(currentQ, step.seq) === 'HALF' ? 'border-[#b4791a] bg-[#b4791a] text-white' : 'border-line bg-white text-ink-soft hover:border-[#c9c2b3]'" @click="setRate(currentQ, step.seq, 'HALF')">卡住</button>
                    <button type="button" class="rounded-lg border px-2.5 py-1 text-[12px]" :class="stepRateOfCurrent(currentQ, step.seq) === 'MISS' ? 'border-accent bg-accent text-white' : 'border-line bg-white text-ink-soft hover:border-[#c9c2b3]'" @click="setRate(currentQ, step.seq, 'MISS')">不会</button>
                  </div>
                </div>
                <input
                  type="text"
                  class="field mt-2.5 h-9 text-[13px]"
                  placeholder="写下这一步的关键结论（可选）"
                  :value="stepKeyExpr(currentQ, step.seq)"
                  @input="setKeyExpr(currentQ, step.seq, ($event.target as HTMLInputElement).value)"
                >
              </div>
            </div>
            <p v-else class="mt-3 text-[12.5px] text-muted">该题暂无分步解析：先自行完成，交卷后按参考解答复盘。</p>
          </div>

          <div class="mt-7 flex flex-wrap items-center gap-2">
            <button type="button" class="btn btn-ghost h-9" :disabled="currentIdx === 0" @click="prevQ">上一题</button>
            <button type="button" class="btn btn-ghost h-9" @click="toggleFlag(currentQ)">
              <Icon icon="lucide:flag" class="text-[14px]" aria-hidden="true" />{{ flags.has(currentQ.qNo) ? '取消标记' : '标记待查' }}
            </button>
            <button type="button" class="btn btn-primary h-9" :disabled="currentIdx >= questions.length - 1" @click="nextQ">下一题</button>
            <router-link to="/practice" class="ml-auto text-[12.5px] text-sky hover:underline">先跳过，去刷题</router-link>
          </div>
        </section>

        <aside class="min-w-0">
          <div class="sticky top-4 space-y-4">
            <section class="rounded-2xl border border-line bg-white p-5">
              <div class="flex items-center justify-between">
                <h3 class="text-[14px] font-semibold">答题卡</h3>
                <span class="tabular text-[12px] text-muted">已答 {{ answeredCount }} / {{ questions.length }}</span>
              </div>
              <div class="mt-3 grid grid-cols-5 gap-2">
                <button
                  v-for="(q, idx) in questions"
                  :key="q.questionId"
                  type="button"
                  class="grid h-9 place-items-center rounded-lg border text-[12.5px] font-semibold transition"
                  :class="[
                    idx === currentIdx ? 'border-sky ring-1 ring-sky' : '',
                    flags.has(q.qNo) ? 'border-[#ead3a8] bg-[#fdf3e1] text-[#7a5010]' : isAnswered(q) ? 'border-[#bcd9d2] bg-[#e7f1ee] text-[#14514a]' : 'border-line bg-white text-ink'
                  ]"
                  @click="goTo(idx)"
                >
                  {{ q.qNo }}
                </button>
              </div>
              <div class="mt-3 flex flex-wrap gap-x-4 gap-y-1 text-[11.5px] text-muted">
                <span class="inline-flex items-center gap-1.5"><i class="size-2.5 rounded-sm bg-[#e7f1ee] ring-1 ring-[#bcd9d2]"></i>已答</span>
                <span class="inline-flex items-center gap-1.5"><i class="size-2.5 rounded-sm bg-white ring-1 ring-line"></i>未答</span>
                <span class="inline-flex items-center gap-1.5"><i class="size-2.5 rounded-sm bg-[#fdf3e1] ring-1 ring-[#ead3a8]"></i>标记待查</span>
                <span class="inline-flex items-center gap-1.5"><i class="size-2.5 rounded-sm bg-white ring-1 ring-sky"></i>当前</span>
              </div>
              <p class="mt-3 text-[11.5px] leading-relaxed text-muted">
                断线或关闭页面后回来可恢复现场（已答内容已自动保存）。交卷幂等：重复提交不会重复扣分。
              </p>
            </section>
          </div>
        </aside>
      </div>
    </template>

    <!-- ===== 模考报告 ===== -->
    <template v-else-if="view === 'report' && report">
      <div class="flex flex-wrap items-end justify-between gap-4">
        <div>
          <p class="text-[11.5px] tracking-[0.16em] text-muted">
            {{ report.paper.year }} · {{ EXAM_LABEL[report.paper.examType] || '数学' }} · 整卷模考（{{ report.isExpired ? '超时未交卷' : `提交于 ${formatTime(report.data.submittedAt)}` }}）
          </p>
          <h2 class="mt-1.5 font-serif text-[25px] font-semibold">
            {{ report.isExpired ? '模考已超时：以下为已保存的作答复盘' : '整卷模考报告' }}：参考分 {{ report.refScore }} / 150
          </h2>
          <p class="mt-1 text-[12.5px] text-muted">客观题规则判分 + 主观题分步折算，只作参考，不承诺精确分数。</p>
        </div>
        <button type="button" class="btn btn-ghost h-9" @click="backToStart">返回模考首页</button>
      </div>

      <div class="mt-5 grid gap-5 xl:grid-cols-[minmax(0,1fr)_320px]">
        <div class="min-w-0 space-y-5">
          <section class="rounded-2xl border border-line bg-white p-5">
            <div class="grid gap-3 sm:grid-cols-3">
              <div class="rounded-xl bg-[#f7f4ec] p-3.5">
                <p class="text-[11.5px] text-muted">客观题得分</p>
                <p class="tabular mt-1 text-[24px] font-semibold leading-none">{{ fmtNum(report.objectiveScore) }}<span class="text-[13px] font-normal text-muted"> / {{ fmtNum(report.stats.objectiveFull) }}</span></p>
                <p class="mt-1.5 text-[11.5px] text-muted">规则判分，与刷题判分一致</p>
              </div>
              <div class="rounded-xl bg-[#f7f4ec] p-3.5">
                <p class="text-[11.5px] text-muted">主观题折算率</p>
                <p class="tabular mt-1 text-[24px] font-semibold leading-none">{{ report.subjectiveRate == null ? '—' : report.subjectiveRate.toFixed(2) }}</p>
                <p class="mt-1.5 text-[11.5px] text-muted">按分步自评折算，只作参考</p>
              </div>
              <div class="rounded-xl bg-[#f7f4ec] p-3.5">
                <p class="text-[11.5px] text-muted">未作答</p>
                <p class="tabular mt-1 text-[24px] font-semibold leading-none">{{ report.unanswered }}<span class="text-[13px] font-normal text-muted"> 题</span></p>
                <p class="mt-1.5 text-[11.5px] text-muted">{{ report.isExpired ? '超时未交卷按已存作答统计' : '交卷时仍未作答的题数' }}</p>
              </div>
            </div>

            <div class="mt-4 grid gap-3 sm:grid-cols-3">
              <div class="rounded-xl border border-line-2 px-4 py-3">
                <div class="flex items-baseline justify-between">
                  <span class="text-[13px] font-medium">选择题</span>
                  <span class="tabular text-[13px] font-semibold">{{ fmtNum(report.stats.choice?.score) }} / {{ fmtNum(report.stats.choice?.total) }}</span>
                </div>
                <p class="mt-1 text-[12px] text-muted">
                  {{ report.stats.choice?.wrongQNos?.length ? `错 ${report.stats.choice.wrongQNos.length} 题：${report.stats.choice.wrongQNos.map((n: number) => `Q${n}`).join('、')}` : '全对' }}
                </p>
              </div>
              <div class="rounded-xl border border-line-2 px-4 py-3">
                <div class="flex items-baseline justify-between">
                  <span class="text-[13px] font-medium">填空题</span>
                  <span class="tabular text-[13px] font-semibold">{{ fmtNum(report.stats.blank?.score) }} / {{ fmtNum(report.stats.blank?.total) }}</span>
                </div>
                <p class="mt-1 text-[12px] text-muted">
                  {{ report.stats.blank?.wrongQNos?.length ? `错 ${report.stats.blank.wrongQNos.length} 题：${report.stats.blank.wrongQNos.map((n: number) => `Q${n}`).join('、')}` : '全对' }}
                </p>
              </div>
              <div class="rounded-xl border border-line-2 px-4 py-3">
                <div class="flex items-baseline justify-between">
                  <span class="text-[13px] font-medium">解答题</span>
                  <span class="tabular text-[13px] font-semibold">折算 {{ report.subjectiveRate == null ? '—' : report.subjectiveRate.toFixed(2) }}</span>
                </div>
                <p class="mt-1 text-[12px] text-muted">
                  {{ report.stats.subjective?.lowQNos?.length ? `${report.stats.subjective.lowQNos.length} 题步骤通过率 < 0.8` : '步骤自评整体良好' }}
                </p>
              </div>
            </div>
          </section>

          <div class="rounded-2xl border border-[#d8e0ee] bg-[#f2f6fc] px-4 py-3 text-[12.5px] leading-relaxed text-[#2b4468]">
            <b class="font-medium">模考只做诊断</b>：不写 mastery、不进错题本、不进复习排期。交卷幂等：重复提交返回首次结果，不重复扣分。
          </div>

          <section class="rounded-2xl border border-line bg-white p-5">
            <h3 class="text-[14px] font-semibold">逐题耗时分布</h3>
            <p class="mt-1 text-[12px] text-muted">超出建议用时的部分标红（选择/填空 3 分钟、解答 12 分钟）</p>
            <div ref="chartEl" class="mt-3 h-[240px] w-full"></div>
          </section>
        </div>

        <aside class="min-w-0 space-y-5">
          <section class="rounded-2xl border border-line bg-white p-5">
            <h3 class="text-[14px] font-semibold">交卷后的下一步</h3>
            <ul class="mt-3 space-y-2.5 text-[12.5px] leading-relaxed">
              <li v-for="q in report.wrongObjective.slice(0, 3)" :key="q.questionId" class="rounded-xl border border-line-2 px-3 py-2">
                <b class="font-medium">Q{{ q.qNo }} {{ TYPE_LABEL[Number(q.qType)] }}</b>：答错，建议到错题本重做（你的答案 {{ q.answerSnapshot || '—' }}，正确答案 {{ q.answer }}）。
              </li>
              <li v-for="q in report.lowSubjective.slice(0, 2)" :key="q.questionId" class="rounded-xl border border-line-2 px-3 py-2">
                <b class="font-medium">Q{{ q.qNo }} 解答题</b>：步骤通过率 {{ Math.round(stepRateOf(q) * 100) }}% &lt; 80%，建议先做变式 2 题。
              </li>
              <li v-if="report.unanswered > 0" class="rounded-xl border border-line-2 px-3 py-2">
                有 <b class="font-medium">{{ report.unanswered }} 题未作答</b>：下次先保证客观题全做，再回头攻解答题。
              </li>
              <li v-if="!report.wrongObjective.length && !report.lowSubjective.length && !report.unanswered" class="rounded-xl border border-line-2 px-3 py-2 text-ink-soft">
                本次没有明显卡点：保持节奏，去学情报告看提分 ROI 排序。
              </li>
            </ul>
            <div class="mt-4 flex flex-wrap gap-2">
              <button type="button" class="btn btn-primary h-9 px-4 text-[12.5px]" @click="wip('把错题加入错题本')">把错题加入错题本</button>
              <router-link to="/report" class="btn btn-ghost h-9 px-4 text-[12.5px]">看学情报告变化</router-link>
            </div>
          </section>

          <section class="rounded-2xl bg-ink p-5 text-white">
            <p class="text-[11.5px] tracking-[0.16em] text-white/45">模考规则提醒</p>
            <p class="mt-2 text-[13px] leading-relaxed text-white/80">
              模考只做诊断，不写掌握度、不进错题本、不进复习排期；复盘页可对错题「按正常作答再记一次」才写入 BKT 与错题本。
            </p>
            <ul class="mt-3 space-y-1.5 text-[12px] text-white/60">
              <li>· 交卷幂等：重复提交返回首次结果，不重复扣分</li>
              <li>· 服务端计时：超时提交返回 4004</li>
              <li>· 主观题按分步自评折算，只作参考</li>
            </ul>
          </section>
        </aside>
      </div>
    </template>

    <!-- 加载或空态兜底 -->
    <div v-else class="rounded-2xl border border-line bg-white p-6 text-[13px] text-muted">
      {{ loading ? '正在加载模考数据…' : '暂无可展示的模考内容。' }}
      <button v-if="!loading" type="button" class="ml-2 text-sky hover:underline" @click="backToStart">返回模考首页</button>
    </div>
  </div>
</template>
