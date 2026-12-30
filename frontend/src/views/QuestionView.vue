<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Icon } from '@iconify/vue'
import { aiApi, attemptApi, kpApi, masteryApi, planApi, questionApi } from '../api'
import { renderLatex } from '../utils/latex'
import { FORMULA_CARDS } from '../data/formulaCards'
import { toast, wip } from '../utils/toast'

const route = useRoute()
const router = useRouter()

const EXAM_LABEL: Record<string, string> = { NUM1: '数学一', NUM2: '数学二', NUM3: '数学三' }
const TYPE_LABEL: Record<number, string> = { 1: '选择', 2: '填空', 3: '解答' }
const NEXT_ACTION_LABEL: Record<string, string> = {
  ADVANCE: '进阶变式',
  STEP_GUIDE: '分步引导（STEP_GUIDE）',
  ANTI_FORGET_REVIEW: '抗遗忘复习',
  WRONG_REDO: '错题重做',
  CONCEPT_REVIEW: '概念补漏',
  PLAN_NEXT: '按计划继续',
  MOCK_EXAM: '整卷模考'
}
const WRONG_LABEL: Record<string, string> = {
  CONCEPT: 'CONCEPT 概念没懂',
  COMPUTE: 'COMPUTE 计算失误',
  CARELESS: 'CARELESS 粗心',
  DECAYED: 'DECAYED 遗忘'
}

const q = ref<any>(null)
const fullDetail = ref<any>(null)
const kpInfo = ref<any>(null)
const ancestors = ref<any[]>([])
const cells = ref<any[]>([])
const loading = ref(true)
const errorMsg = ref('')

const submitting = ref(false)
const submitted = ref(false)
const objectiveResult = ref<any>(null)
const subjectiveResult = ref<any>(null)
const submittedAnswer = ref('')

const picked = ref('')
const fillAnswer = ref('')
const rates = reactive<Record<number, string>>({})
const keyExprs = reactive<Record<number, string>>({})
const hideSteps = ref(false)
const bookmarked = ref(false)

/* 问智能体：真实 /api/ai/ask（带 questionId / attemptId / stuckStepNo，thread 按题目续接） */
const aiOpen = ref(false)
const aiLoading = ref(false)
const aiInput = ref('')
const aiThreadId = ref('')
const aiMessages = ref<{ role: 'USER' | 'ASSISTANT'; content: string; guideRound?: number; citations?: string[] }[]>([])

async function askAi(message?: string) {
  const text = (message ?? aiInput.value).trim()
  if (!text || aiLoading.value || !q.value) return
  if (message === undefined) aiInput.value = ''
  aiOpen.value = true
  aiMessages.value.push({ role: 'USER', content: text })
  aiLoading.value = true
  try {
    const res = await aiApi.ask({
      questionId: Number(q.value.id),
      attemptId: objectiveResult.value?.attemptId ?? subjectiveResult.value?.attemptId ?? undefined,
      stuckStepNo: subjectiveResult.value?.stuckStepNo ?? undefined,
      entryPoint: entryPoint.value,
      message: text,
      threadId: aiThreadId.value || undefined
    })
    aiThreadId.value = res?.threadId || aiThreadId.value
    aiMessages.value.push({
      role: 'ASSISTANT',
      content: res?.hint || '',
      guideRound: Number(res?.guideRound || 1),
      citations: res?.citations || []
    })
  } catch (error: any) {
    aiMessages.value.push({ role: 'ASSISTANT', content: `答疑失败：${error?.message || 'AI 服务不可用'}` })
    toast(error?.message || 'AI 答疑失败')
  } finally {
    aiLoading.value = false
  }
}

async function exportAiNote() {
  const kpId = q.value?.kpIds?.[0]
  if (!kpId) {
    toast('该题未关联考点，无法生成 AI 笔记')
    return
  }
  try {
    const res = await aiApi.exportNotes({
      kpId,
      exportType: 'MARKDOWN',
      scope: { includeSteps: true, includePitfalls: true, includePersonalNote: true }
    })
    toast(`已生成 AI 笔记（引用 ${res?.citations?.length ?? 0} 条）`)
    if (res?.downloadUrl) window.open(res.downloadUrl, '_blank')
  } catch (error: any) {
    toast(error?.message || '导出笔记失败')
  }
}

const startedAt = ref(Date.now())
const now = ref(Date.now())
let timerId: number | undefined
let loadSeq = 0

const qType = computed(() => Number(q.value?.qType || 3))
const matchedFormulas = computed(() => {
  const text = `${q.value?.stem || ''} ${typeof q.value?.analysis === 'string' ? q.value.analysis : JSON.stringify(q.value?.analysis || {})}`
  return FORMULA_CARDS.filter((card) =>
    card.keywords.split(' ').some((kw) => kw.length > 1 && text.includes(kw))
  ).slice(0, 3)
})
const entryPoint = computed(() => (route.query.entry === 'PLAN' ? 'PLAN' : 'PRACTICE'))
/* 从计划任务进入（?taskId=xx）：交卷后自动把该任务标为已完成，形成「计划 → 做题 → 写回」闭环 */
const markedTaskId = ref<number | null>(null)
async function markPlanTaskDone() {
  const taskId = Number(route.query.taskId)
  if (!taskId || markedTaskId.value === taskId) return
  markedTaskId.value = taskId
  try {
    await planApi.updateToday([{ taskId, status: 'DONE' }])
    toast('任务已完成并写回计划')
  } catch {
    markedTaskId.value = null
  }
}
const isSubjective = computed(() => qType.value === 3)
const steps = computed<any[]>(() => q.value?.steps || [])
const examLabel = computed(() => EXAM_LABEL[q.value?.examType] || '数学一')

const options = computed<{ key: string; text: string }[]>(() => {
  const raw = q.value?.tags?.options
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) {
    return []
  }
  return Object.entries(raw)
    .filter(([, value]) => value !== null && value !== undefined && String(value).trim() !== '')
    .sort(([a], [b]) => a.localeCompare(b))
    .map(([key, value]) => ({ key, text: String(value) }))
})
const isChoice = computed(() => qType.value === 1 && options.value.length > 0)

const difficulty = computed(() => {
  const value = Number(q.value?.difficulty ?? 0)
  return Math.min(3, Math.max(1, Math.round(value)))
})

const freqText = computed(() => {
  const freq = kpInfo.value?.examFrequency
  return freq == null ? '考频 —' : `${Number(freq).toFixed(0)} 分 / 年（历年平均）`
})

const kpName = computed(() => kpInfo.value?.kpName || '未挂载考点')
const kpP = computed(() => Number(kpInfo.value?.p ?? 0.2))
const kpLevel = computed(() => Number(kpInfo.value?.level ?? 1))
const kpColor = computed(() => {
  if (kpP.value >= 0.65) return '#1e6b62'
  if (kpP.value >= 0.5) return '#2e5a8f'
  if (kpP.value >= 0.35) return '#b4791a'
  return '#c2402a'
})

const wrongDist = computed<{ type: string; cnt: number }[]>(() => {
  const raw = kpInfo.value?.wrongTypeDist
  if (!raw) return []
  if (Array.isArray(raw)) {
    return raw.map((row: any) => ({ type: String(row.wrongType || row.type || ''), cnt: Number(row.cnt || 0) }))
  }
  if (typeof raw === 'object') {
    return Object.entries(raw).map(([key, value]) => ({ type: key, cnt: Number(value || 0) }))
  }
  return []
})

const currentIndex = computed(() => cells.value.findIndex((cell) => Number(cell.questionId) === Number(q.value?.id)))
const prevCell = computed(() => (currentIndex.value > 0 ? cells.value[currentIndex.value - 1] : null))
const nextCell = computed(() =>
  currentIndex.value >= 0 && currentIndex.value < cells.value.length - 1 ? cells.value[currentIndex.value + 1] : null
)

const timerText = computed(() => {
  const seconds = Math.max(0, Math.floor((now.value - startedAt.value) / 1000))
  return `${String(Math.floor(seconds / 60)).padStart(2, '0')}:${String(seconds % 60).padStart(2, '0')}`
})

const elapsedMs = () => Math.max(0, Date.now() - startedAt.value)

const passRateText = computed(() => {
  const value = subjectiveResult.value?.stepPassRate
  return value == null ? '—' : Number(value).toFixed(2)
})
const passRatePass = computed(() => Number(subjectiveResult.value?.stepPassRate ?? 0) >= 0.8)
const passRateNote = computed(() =>
  passRatePass.value ? '通过率 ≥ 0.80，折算为一次「答对」观测' : '通过率 < 0.80，本次不写「答对」观测'
)

const resultMastery = computed(() => {
  const mastery = (subjectiveResult.value || objectiveResult.value)?.mastery
  if (!mastery) return null
  return {
    before: Number(mastery.pBefore ?? 0).toFixed(2),
    after: Number(mastery.pAfter ?? 0).toFixed(2),
    level: mastery.level
  }
})

const objectiveCorrect = computed(() => Number(objectiveResult.value?.correct) === 1)

const analysisPitfalls = computed<string[]>(() => {
  const list = fullDetail.value?.analysis?.pitfalls
  return Array.isArray(list) ? list.filter((item: any) => String(item || '').trim()) : []
})
const analysisTemplate = computed(() => {
  const template = fullDetail.value?.analysis?.template
  if (typeof template === 'string' && template.trim()) return template
  const candidates = fullDetail.value?.analysis?.keyExpressionCandidates
  if (Array.isArray(candidates) && candidates.length) return candidates.join('；')
  return ''
})

function resetState() {
  q.value = null
  fullDetail.value = null
  kpInfo.value = null
  ancestors.value = []
  cells.value = []
  errorMsg.value = ''
  submitted.value = false
  objectiveResult.value = null
  subjectiveResult.value = null
  submittedAnswer.value = ''
  picked.value = ''
  fillAnswer.value = ''
  hideSteps.value = route.query.hide === '1'
  bookmarked.value = false
  Object.keys(rates).forEach((key) => delete rates[Number(key)])
  Object.keys(keyExprs).forEach((key) => delete keyExprs[Number(key)])
}

async function loadExtra(question: any, seq: number) {
  const tasks: Promise<void>[] = []
  if (question.paperId) {
    tasks.push(
      questionApi
        .grid(question.paperId)
        .then((grid) => {
          if (seq !== loadSeq) return
          cells.value = grid?.cells || []
        })
        .catch(() => {
          cells.value = []
        })
    )
  }
  const kpId = question.kpIds?.[0]
  if (kpId) {
    tasks.push(
      masteryApi
        .kp(Number(kpId))
        .then((data) => {
          if (seq !== loadSeq) return
          kpInfo.value = data
        })
        .catch(() => {
          kpInfo.value = null
        })
    )
    tasks.push(
      kpApi
        .ancestors(Number(kpId))
        .then((list) => {
          if (seq !== loadSeq) return
          ancestors.value = (list || []).slice(0, 3)
        })
        .catch(() => {
          ancestors.value = []
        })
    )
  }
  await Promise.all(tasks)
}

async function refreshKp() {
  const kpId = q.value?.kpIds?.[0]
  if (!kpId) return
  try {
    kpInfo.value = await masteryApi.kp(Number(kpId))
  } catch {
    // 掌握度刷新失败不影响作答结果展示
  }
}

async function load(id: number) {
  const seq = ++loadSeq
  loading.value = true
  resetState()
  startedAt.value = Date.now()
  now.value = Date.now()
  try {
    const detail = await questionApi.detail(id, true)
    if (seq !== loadSeq) return
    q.value = detail
    await loadExtra(detail, seq)
  } catch (error: any) {
    if (seq !== loadSeq) return
    errorMsg.value = error?.message || '题目加载失败'
  } finally {
    if (seq === loadSeq) {
      loading.value = false
    }
  }
}

function setRate(seq: number, rate: string) {
  rates[seq] = rate
}

async function submitObjective() {
  if (submitting.value || submitted.value) return
  const answer = isChoice.value ? picked.value : fillAnswer.value.trim()
  if (!answer) {
    toast(isChoice.value ? '请先选择一个选项' : '请先填写答案')
    return
  }
  submitting.value = true
  try {
    const data = await attemptApi.submit({
      questionId: Number(q.value.id),
      answer,
      costMs: elapsedMs(),
      entryPoint: entryPoint.value
    })
    submittedAnswer.value = answer
    objectiveResult.value = data
    submitted.value = true
    try {
      fullDetail.value = await questionApi.detail(Number(q.value.id), false)
    } catch {
      fullDetail.value = null
    }
    await refreshKp()
    toast(Number(data.correct) === 1 ? '答对：已写入掌握度观测' : '答错：已加入错题本并排入复习')
    await markPlanTaskDone()
    window.setTimeout(() => document.getElementById('q-result')?.scrollIntoView({ behavior: 'smooth', block: 'center' }), 60)
  } catch (error: any) {
    toast(error?.message || '提交失败，请稍后重试')
  } finally {
    submitting.value = false
  }
}

async function submitSubjective() {
  if (submitting.value || submitted.value) return
  if (!steps.value.length) {
    toast('该题未配置分步解析，暂不支持在线提交')
    return
  }
  const missing = steps.value.some((step) => !rates[step.seq])
  if (missing) {
    toast('请先给每一步选一档自评（做对 / 卡住 / 完全不会）')
    return
  }
  const okCount = steps.value.filter((step) => rates[step.seq] === 'OK').length
  const selfRating = Math.max(1, Math.round((okCount / steps.value.length) * 5))
  const stuckStepNo = steps.value.find((step) => rates[step.seq] !== 'OK')?.seq
  const stepResults = steps.value.map((step) => ({
    seq: Number(step.seq),
    selfRate: rates[step.seq] as 'OK' | 'STUCK' | 'UNKNOWN',
    keyExpr: (keyExprs[step.seq] || '').trim() || undefined
  }))
  submitting.value = true
  try {
    const data = await attemptApi.submit({
      questionId: Number(q.value.id),
      costMs: elapsedMs(),
      selfRating,
      stepResults,
      stuckStepNo,
      entryPoint: entryPoint.value
    })
    subjectiveResult.value = data
    submitted.value = true
    try {
      fullDetail.value = await questionApi.detail(Number(q.value.id), false)
    } catch {
      fullDetail.value = null
    }
    await refreshKp()
    toast(Number(data.stepPassRate) >= 0.8 ? '已提交：通过率达标' : '已提交：通过率未达标')
    await markPlanTaskDone()
    window.setTimeout(() => document.getElementById('q-result')?.scrollIntoView({ behavior: 'smooth', block: 'center' }), 60)
  } catch (error: any) {
    toast(error?.message || '提交失败，请稍后重试')
  } finally {
    submitting.value = false
  }
}

function toggleBookmark() {
  bookmarked.value = !bookmarked.value
  toast(bookmarked.value ? '已收藏（题单功能建设中，仅本地标记）' : '已取消收藏')
}

function goSibling(cell: any) {
  if (!cell) return
  router.push(`/question/${cell.questionId}`)
}

function reviewToast() {
  const summary = (subjectiveResult.value || objectiveResult.value)?.actionSummary
  toast(Array.isArray(summary) && summary.length ? summary.join('；') : '已由服务端自动处理')
}

watch(
  () => route.params.id,
  (id) => {
    const numeric = Number(id)
    if (numeric) {
      load(numeric)
    }
  },
  { immediate: true }
)

onMounted(() => {
  timerId = window.setInterval(() => {
    now.value = Date.now()
  }, 1000)
})

onBeforeUnmount(() => {
  if (timerId) window.clearInterval(timerId)
})
</script>

<template>
  <div class="mx-auto max-w-[1240px] px-7 py-6">
    <!-- 题目副栏 -->
    <div class="flex flex-wrap items-center gap-x-4 gap-y-3">
      <router-link to="/practice" class="btn btn-quiet h-8 px-2.5 text-[12.5px]">
        <Icon icon="lucide:arrow-left" class="text-[14px]" aria-hidden="true" />题号墙
      </router-link>
      <div v-if="q" class="flex flex-wrap items-center gap-1.5">
        <span class="chip bg-ink text-white">{{ q.year }} · {{ examLabel }}</span>
        <span class="chip bg-accent/10 text-accent-ink">
          第 {{ q.qNo }} 题 · {{ TYPE_LABEL[qType] }}题 · {{ q.score == null ? '分值待补' : `${q.score} 分` }}
        </span>
        <span class="chip bg-[#f1eee6] text-ink-soft">难度 {{ '●'.repeat(difficulty) }}{{ '○'.repeat(3 - difficulty) }}</span>
        <span class="chip bg-[#f1eee6] text-ink-soft">{{ freqText }}</span>
        <router-link to="/kp" class="chip bg-[#eef2f8] text-sky">考点：{{ kpName }}</router-link>
      </div>
      <div class="ml-auto flex items-center gap-2">
        <span class="tb-chip">
          <Icon icon="lucide:clock" class="text-[14px]" aria-hidden="true" />本题用时 <b class="tabular text-ink">{{ timerText }}</b>
        </span>
        <button type="button" class="btn btn-ghost h-8 px-3 text-[12.5px]" :disabled="!prevCell" @click="goSibling(prevCell)">上一题</button>
        <button type="button" class="btn btn-ghost h-8 px-3 text-[12.5px]" :disabled="!nextCell" @click="goSibling(nextCell)">下一题</button>
      </div>
    </div>

    <p v-if="loading" class="mt-5 rounded-2xl border border-dashed border-line bg-white p-12 text-center text-[13px] text-muted">正在加载题目…</p>
    <p v-else-if="errorMsg" class="mt-5 rounded-2xl border border-dashed border-line bg-white p-12 text-center text-[13px] text-muted">
      题目加载失败：{{ errorMsg }}
    </p>

    <div v-else-if="q" class="mt-5 grid gap-5 xl:grid-cols-[minmax(0,1fr)_318px]">
      <!-- 主区 -->
      <div class="min-w-0 space-y-5">
        <!-- 题干 -->
        <section class="rounded-2xl border border-line bg-white p-7" aria-labelledby="q-title">
          <div class="flex items-start justify-between gap-4">
            <h2 id="q-title" class="font-serif text-[21px] font-semibold leading-snug">
              第 {{ q.qNo }} 题 · {{ TYPE_LABEL[qType] }}题
            </h2>
            <div class="flex flex-none items-center gap-2">
              <button
                type="button"
                class="btn btn-ghost h-8 px-2.5 text-[12.5px]"
                :class="bookmarked ? 'border-amber bg-[#fdf3e1] text-[#7a5010]' : ''"
                :aria-pressed="String(bookmarked)"
                @click="toggleBookmark"
              >
                <Icon icon="lucide:star" class="text-[14px]" aria-hidden="true" />{{ bookmarked ? '已收藏' : '收藏' }}
              </button>
              <button type="button" class="tb-icon-btn size-8" aria-label="更多操作" @click="wip('更多操作')">
                <Icon icon="lucide:ellipsis" class="text-[16px]" aria-hidden="true" />
              </button>
            </div>
          </div>
          <p class="mt-1.5 text-[12px] text-muted">题源：{{ q.year }} 年全国硕士研究生招生考试{{ examLabel }} · 本站录入 · 解析为本站原创</p>
          <div class="math-block mt-5 text-[15.5px] leading-[2]" v-html="renderLatex(q.stem)"></div>
        </section>

        <!-- 作答：解答题（分步自评） -->
        <section v-if="isSubjective" class="rounded-2xl border border-line bg-white p-7" aria-labelledby="subj-title">
          <div class="flex flex-wrap items-end justify-between gap-3">
            <div>
              <h3 id="subj-title" class="text-[15px] font-semibold">分步对照 + 步骤自评</h3>
              <p class="mt-1 text-[12.5px] text-muted">
                解答题不设「AI 打分」。每一步选一档自评，关键结论填 LaTeX 后由服务端做符号等价校验并计入通过率；不填按「未验证」处理。
              </p>
            </div>
            <label class="inline-flex cursor-pointer items-center gap-2 text-[12.5px] text-ink-soft">
              <input v-model="hideSteps" type="checkbox" class="size-4 accent-[#c2402a]" />遮住解析（二刷模式）
            </label>
          </div>

          <p v-if="!steps.length" class="mt-4 rounded-xl border border-dashed border-line p-6 text-center text-[13px] text-muted">
            该题暂无分步解析（题源未提供 analysisSteps），暂不支持在线提交；可先自评后联系管理员补录。
          </p>

          <ol v-else class="mt-4 space-y-3">
            <li
              v-for="step in steps"
              :key="step.seq"
              class="rounded-xl border border-line p-4"
              :class="
                submitted && rates[step.seq]
                  ? rates[step.seq] === 'OK'
                    ? 'border-teal'
                    : rates[step.seq] === 'STUCK'
                      ? 'border-amber'
                      : 'border-accent'
                  : ''
              "
            >
              <div class="flex flex-wrap items-center gap-2">
                <span class="grid size-6 flex-none place-items-center rounded-full bg-ink text-[12px] font-semibold text-white">{{ step.seq }}</span>
                <p class="text-[14px] font-medium">{{ step.action || `第 ${step.seq} 步` }}</p>
                <span v-if="step.expectedMs" class="chip ml-auto bg-[#f1eee6] text-ink-soft">约 {{ Math.round(Number(step.expectedMs) / 1000) }} 秒</span>
              </div>
              <div
                class="step-body mt-3 transition"
                :class="hideSteps ? 'select-none blur-[6px]' : ''"
                :title="hideSteps ? '二刷模式：鼠标移开解析，先自己写一遍' : ''"
              >
                <div v-if="step.latex" class="math-block rounded-lg bg-[#faf8f2] px-4 py-2.5 text-[13px] leading-relaxed text-ink-soft" v-html="renderLatex(step.latex)"></div>
                <p v-else class="text-[13px] text-muted">该步骤暂无解析文本。</p>
              </div>
              <div class="mt-3 flex flex-wrap items-center gap-2.5">
                <div class="flex gap-1.5" role="group" :aria-label="`第 ${step.seq} 步自评`">
                  <button
                    type="button"
                    class="h-8 rounded-lg border px-3 text-[12.5px] text-ink-soft hover:border-teal"
                    :class="rates[step.seq] === 'OK' ? 'border-teal bg-[#e7f1ee] text-teal' : 'border-line'"
                    :aria-pressed="String(rates[step.seq] === 'OK')"
                    :disabled="submitted"
                    @click="setRate(step.seq, 'OK')"
                  >
                    做对
                  </button>
                  <button
                    type="button"
                    class="h-8 rounded-lg border px-3 text-[12.5px] text-ink-soft hover:border-amber"
                    :class="rates[step.seq] === 'STUCK' ? 'border-amber bg-[#fdf3e1] text-[#7a5010]' : 'border-line'"
                    :aria-pressed="String(rates[step.seq] === 'STUCK')"
                    :disabled="submitted"
                    @click="setRate(step.seq, 'STUCK')"
                  >
                    卡住
                  </button>
                  <button
                    type="button"
                    class="h-8 rounded-lg border px-3 text-[12.5px] text-ink-soft hover:border-accent"
                    :class="rates[step.seq] === 'UNKNOWN' ? 'border-accent bg-accent/10 text-accent-ink' : 'border-line'"
                    :aria-pressed="String(rates[step.seq] === 'UNKNOWN')"
                    :disabled="submitted"
                    @click="setRate(step.seq, 'UNKNOWN')"
                  >
                    完全不会
                  </button>
                </div>
                <input
                  v-model="keyExprs[step.seq]"
                  type="text"
                  class="field h-8 max-w-[300px] flex-1 text-[12.5px]"
                  placeholder="关键结论（不填按未验证处理），如 1/3"
                  :aria-label="`第 ${step.seq} 步关键结论 LaTeX`"
                  :disabled="submitted"
                />
              </div>
            </li>
          </ol>

          <div class="mt-5 flex flex-wrap items-center gap-3">
            <button type="button" class="btn btn-primary h-10 px-5" :disabled="submitting || submitted || !steps.length" @click="submitSubjective">
              {{ submitting ? '正在提交…' : submitted ? '已提交' : '提交本题' }}
            </button>
            <button type="button" class="btn btn-ghost h-10" :disabled="aiLoading" @click="askAi('这步我没懂，请引导我')">
              <Icon icon="lucide:sparkles" class="text-[15px] text-sky" aria-hidden="true" />{{ aiLoading ? '智能体思考中…' : '这步没懂，问智能体' }}
            </button>
            <p class="text-[12.5px] text-muted">提交后写入作答记录，并按步骤通过率折算一次掌握度观测。</p>
          </div>

          <!-- 解答题判分结果 -->
          <div
            v-if="subjectiveResult"
            id="q-result"
            class="mt-5 rounded-2xl border p-5"
            :class="passRatePass ? 'border-[#bcd9d2] bg-[#f2f8f6]' : 'border-[#eec4b8] bg-[#fdf5f2]'"
            role="status"
          >
            <div class="flex flex-wrap items-start justify-between gap-4">
              <div>
                <p class="text-[12.5px]" :class="passRatePass ? 'text-teal' : 'text-accent-ink'">已提交 · 分步对照结果</p>
                <p class="mt-1 font-serif text-[24px] font-semibold leading-none">
                  步骤通过率 {{ passRateText }}<span class="text-[14px] font-normal text-muted"> / 0.80</span>
                </p>
                <p class="mt-2 text-[13px] leading-relaxed text-ink-soft">
                  {{ passRateNote }}
                  <template v-if="resultMastery">
                    ：掌握度 p {{ resultMastery.before }} → <b>{{ resultMastery.after }}</b>，下一步：{{
                      NEXT_ACTION_LABEL[subjectiveResult.nextAction] || subjectiveResult.nextAction
                    }}。
                  </template>
                </p>
              </div>
              <div class="grid gap-1.5 text-[12.5px]">
                <p v-if="fullDetail?.answer">正确结果：<span v-html="renderLatex(fullDetail.answer)"></span></p>
                <p class="text-amber">
                  {{ subjectiveResult.stuckStepNo ? `首个卡点：第 ${subjectiveResult.stuckStepNo} 步` : '没有卡住的步骤' }}
                </p>
                <p class="text-ink-soft">
                  规则输出：NEXT_ACTION = {{ subjectiveResult.nextAction }}
                </p>
              </div>
            </div>
            <div v-if="(subjectiveResult.stepResults || []).length" class="mt-3 flex flex-wrap gap-1.5 text-[12px] text-ink-soft">
              <span
                v-for="step in subjectiveResult.stepResults"
                :key="step.seq"
                class="chip bg-white"
                :class="step.verified === true ? 'text-teal' : step.verified === false ? 'text-accent-ink' : 'text-muted'"
              >
                第 {{ step.seq }} 步：{{ step.verified === true ? '校验通过' : step.verified === false ? '校验未通过' : '未验证（未填关键结论）' }}
              </span>
            </div>
            <div v-if="(subjectiveResult.actionSummary || []).length" class="mt-3 flex flex-wrap gap-1.5 text-[12px] text-ink-soft">
              <span v-for="item in subjectiveResult.actionSummary" :key="item" class="chip bg-white text-ink-soft">{{ item }}</span>
            </div>
            <div class="mt-4 flex flex-wrap items-center gap-2 border-t pt-4" :class="passRatePass ? 'border-[#cfe3de]' : 'border-[#f0d9d1]'">
              <button type="button" class="btn btn-ghost h-8 px-3 text-[12.5px]" @click="reviewToast">加入错题本 / 复习状态</button>
              <router-link to="/wrong" class="btn btn-ghost h-8 px-3 text-[12.5px]">去错题本</router-link>
              <button type="button" class="btn btn-ghost h-8 px-3 text-[12.5px]" @click="exportAiNote">导出笔记</button>
              <button type="button" class="btn btn-primary h-8 px-3 text-[12.5px]" @click="goSibling(nextCell)">
                {{ nextCell ? `下一题：第 ${nextCell.qNo} 题` : '下一题' }}
              </button>
            </div>
          </div>
        </section>

        <!-- 作答：客观题 -->
        <section v-else class="rounded-2xl border border-line bg-white p-7" aria-labelledby="obj-title">
          <h3 id="obj-title" class="text-[15px] font-semibold">{{ isChoice ? '选择作答' : '填写答案' }}</h3>
          <p class="mt-1 text-[12.5px] text-muted">选择 / 填空按规则比对唯一真源答案，判分由服务端完成。</p>

          <div v-if="isChoice" class="mt-4 grid gap-2.5 sm:grid-cols-2" role="radiogroup" aria-label="选项">
            <button
              v-for="option in options"
              :key="option.key"
              type="button"
              class="flex items-center gap-3 rounded-xl border px-4 py-3 text-left text-[14.5px] hover:border-[#c9c2b3]"
              :class="picked === option.key ? 'border-accent bg-[#fdf6f3]' : 'border-line'"
              :aria-pressed="String(picked === option.key)"
              :disabled="submitted"
              @click="picked = option.key"
            >
              <span class="grid size-7 flex-none place-items-center rounded-full border border-line text-[12.5px] font-semibold">{{ option.key }}</span>
              <span v-html="renderLatex(option.text)"></span>
            </button>
          </div>
          <div v-else class="mt-4">
            <label for="fill-answer" class="mb-1.5 block text-[12px] font-medium text-ink-soft">你的答案（支持 LaTeX）</label>
            <input
              id="fill-answer"
              v-model="fillAnswer"
              type="text"
              class="field max-w-[420px]"
              placeholder="请输入答案，如 1/2"
              :disabled="submitted"
              @keyup.enter="submitObjective"
            />
          </div>

          <div class="mt-5 flex flex-wrap items-center gap-3">
            <button type="button" class="btn btn-primary h-10 px-5" :disabled="submitting || submitted" @click="submitObjective">
              {{ submitting ? '正在提交…' : submitted ? '已提交' : '提交答案' }}
            </button>
            <button type="button" class="btn btn-ghost h-10" :disabled="aiLoading" @click="askAi('这道题我不知道怎么下手，请给点提示')">
              <Icon icon="lucide:sparkles" class="text-[15px] text-sky" aria-hidden="true" />{{ aiLoading ? '智能体思考中…' : '问智能体' }}
            </button>
          </div>

          <!-- 客观题判分结果 -->
          <div
            v-if="objectiveResult"
            id="q-result"
            class="mt-5 rounded-2xl border p-5"
            :class="objectiveCorrect ? 'border-[#bcd9d2] bg-[#f2f8f6]' : 'border-[#eec4b8] bg-[#fdf5f2]'"
            role="status"
          >
            <p class="text-[13px] font-medium">
              你的答案：<span class="tabular">{{ submittedAnswer }}</span>
              <span :class="objectiveCorrect ? 'text-teal' : 'text-accent-ink'">（{{ objectiveCorrect ? '正确' : '错误' }}）</span>
              　·　正确答案：<span class="tabular" v-html="renderLatex(fullDetail?.answer || '—')"></span>
            </p>
            <p v-if="fullDetail?.analysis?.rawLatex" class="math-block mt-2 text-[13px] leading-7 text-ink-soft" v-html="renderLatex(fullDetail.analysis.rawLatex)"></p>
            <div v-if="resultMastery" class="mt-2 flex flex-wrap gap-x-4 gap-y-1 text-[12.5px] text-ink-soft">
              <span>掌握度 p {{ resultMastery.before }} → <b>{{ resultMastery.after }}</b></span>
              <span>规则输出：NEXT_ACTION = {{ objectiveResult.nextAction }}</span>
              <span v-if="objectiveResult.wrongType">错因：{{ WRONG_LABEL[objectiveResult.wrongType] || objectiveResult.wrongType }}</span>
            </div>
            <div v-if="(objectiveResult.actionSummary || []).length" class="mt-2 flex flex-wrap gap-1.5 text-[12px] text-ink-soft">
              <span v-for="item in objectiveResult.actionSummary" :key="item" class="chip bg-white text-ink-soft">{{ item }}</span>
            </div>
            <div class="mt-3 flex flex-wrap items-center gap-2 border-t pt-3" :class="objectiveCorrect ? 'border-[#cfe3de]' : 'border-[#f0d9d1]'">
              <button type="button" class="btn btn-ghost h-8 px-3 text-[12.5px]" @click="reviewToast">加入错题本 / 复习状态</button>
              <router-link to="/wrong" class="btn btn-ghost h-8 px-3 text-[12.5px]">去错题本</router-link>
              <router-link to="/practice" class="btn btn-quiet h-8 px-3 text-[12.5px]">回到题号墙</router-link>
              <button type="button" class="btn btn-primary h-8 px-3 text-[12.5px]" @click="goSibling(nextCell)">
                {{ nextCell ? `下一题：第 ${nextCell.qNo} 题` : '下一题' }}
              </button>
            </div>
          </div>
        </section>

        <!-- 易错陷阱 / 母题模板 -->
        <section class="rounded-2xl border border-line bg-white p-7">
          <div class="flex flex-wrap items-center justify-between gap-3">
            <h3 class="text-[15px] font-semibold">提交后可查看：易错陷阱与母题模板</h3>
            <span class="chip" :class="submitted ? 'bg-[#e7f1ee] text-teal' : 'bg-[#f1eee6] text-muted'">
              {{ submitted ? '已提交 · 解析已解锁' : '当前为未提交状态' }}
            </span>
          </div>
          <div v-if="!submitted" class="mt-4 rounded-xl bg-[#faf8f2] p-4 text-[12.5px] text-muted">
            提交本题后解锁该题的易错陷阱与母题模板。
          </div>
          <div v-else class="mt-4 grid gap-3 md:grid-cols-2">
            <div class="rounded-xl bg-[#faf8f2] p-4">
              <p class="text-[12.5px] font-medium text-ink-soft">易错陷阱（来自题目解析）</p>
              <ul v-if="analysisPitfalls.length" class="mt-2 space-y-1.5 text-[12.5px] leading-relaxed text-ink-soft">
                <li v-for="(item, index) in analysisPitfalls" :key="index" class="math-block" v-html="`· ${renderLatex(item)}`"></li>
              </ul>
              <p v-else class="mt-2 text-[12.5px] text-muted">暂无易错陷阱记录。</p>
            </div>
            <div class="rounded-xl bg-[#faf8f2] p-4">
              <p class="text-[12.5px] font-medium text-ink-soft">母题模板 / 关键结论</p>
              <p v-if="analysisTemplate" class="math-block mt-2 text-[12.5px] leading-relaxed text-ink-soft" v-html="renderLatex(analysisTemplate)"></p>
              <p v-else class="mt-2 text-[12.5px] text-muted">暂无母题模板。</p>
            </div>
          </div>
        </section>
      </div>

      <!-- 右侧栏 -->
      <aside class="min-w-0 space-y-5" aria-label="辅助面板">
        <section class="rounded-2xl border border-line bg-white p-5">
          <div class="flex items-center gap-2">
            <span class="grid size-8 place-items-center rounded-lg bg-[#eef2f8] text-sky">
              <Icon icon="lucide:sparkles" class="text-[16px]" aria-hidden="true" />
            </span>
            <div>
              <h3 class="text-[14px] font-semibold">问智能体</h3>
              <p class="text-[11.5px] text-muted">苏格拉底式三轮引导 · 不直接给答案</p>
            </div>
          </div>
          <p class="mt-3 text-[12.5px] leading-relaxed text-ink-soft">带上你的作答、卡住的步骤与本考点近 7 次错因发问；服务端自动补全上下文，你只传 ids。</p>
          <button type="button" class="btn btn-primary mt-4 h-9 w-full" :disabled="aiLoading" @click="askAi('请一步步引导我解决这道题')">
            <Icon icon="lucide:message-square" class="text-[15px]" aria-hidden="true" />{{ aiLoading ? '智能体思考中…' : '一键专属解答' }}
          </button>
          <ol class="mt-4 space-y-2 text-[12px] text-muted">
            <li class="flex items-center gap-2"><span class="grid size-4 place-items-center rounded-full bg-[#f1eee6] text-[10px] font-semibold">1</span>思路提示：该用哪个定理 / 公式</li>
            <li class="flex items-center gap-2"><span class="grid size-4 place-items-center rounded-full bg-[#f1eee6] text-[10px] font-semibold">2</span>分步框架：不给数值</li>
            <li class="flex items-center gap-2"><span class="grid size-4 place-items-center rounded-full bg-[#f1eee6] text-[10px] font-semibold">3</span>完整解析 + 陷阱 + 模板</li>
          </ol>
          <div v-if="aiOpen" class="mt-3 space-y-2.5">
            <div v-for="(msg, index) in aiMessages" :key="index">
              <p v-if="msg.role === 'USER'" class="ml-auto w-fit max-w-[92%] rounded-xl rounded-br-md bg-ink px-3 py-2 text-[12.5px] leading-relaxed text-white" v-html="renderLatex(msg.content)"></p>
              <div v-else class="rounded-xl border border-line-2 bg-[#faf8f2] px-3 py-2.5">
                <p v-if="msg.guideRound" class="mb-1 text-[11px] text-muted">第 {{ msg.guideRound }} 轮{{ msg.guideRound >= 3 ? ' · 完整解析' : ' · 引导提示' }}</p>
                <div class="text-[12.5px] leading-7 text-ink-soft" v-html="renderLatex(msg.content)"></div>
                <p v-if="msg.citations?.length" class="mt-1.5 text-[11px] text-muted">引用：{{ msg.citations.map((c) => `[${c}]`).join(' ') }}</p>
              </div>
            </div>
            <p v-if="aiLoading" class="text-[12px] text-muted">AI 正在检索题库并组织回答…</p>
          </div>
          <form class="mt-3 flex items-center gap-2" @submit.prevent="askAi()">
            <label class="sr-only" for="q-ai-input">继续追问</label>
            <input id="q-ai-input" v-model="aiInput" type="text" class="field h-9 flex-1 text-[12.5px]" placeholder="继续追问，或描述卡住的地方" :disabled="aiLoading" />
            <button type="submit" class="btn btn-ghost h-9 px-3 text-[12.5px]" :disabled="aiLoading || !aiInput.trim()">发送</button>
          </form>
          <p class="mt-2 rounded-lg bg-[#faf8f2] px-3 py-2 text-[11.5px] leading-relaxed text-muted">回答基于题库与解析检索生成（DeepSeek），以真题答案与本站解析为准。</p>
        </section>

        <section class="rounded-2xl border border-line bg-white p-5">
          <div class="flex items-center justify-between">
            <h3 class="text-[14px] font-semibold">公式速查（做题侧栏）</h3>
            <router-link to="/formulas" class="text-[12px] text-sky hover:underline">全部</router-link>
          </div>
          <ul v-if="matchedFormulas.length" class="mt-3 space-y-2">
            <li v-for="card in matchedFormulas" :key="card.id">
              <router-link :to="`/formulas#${card.id}`" class="block rounded-lg border border-line-2 px-3 py-2 text-[12.5px] text-ink hover:border-[#c9c2b3]">
                <span class="font-medium" v-html="renderLatex(card.title)"></span>
              </router-link>
            </li>
          </ul>
          <p v-else class="mt-3 text-[12.5px] leading-relaxed text-muted">本题未匹配到公式卡：到公式速查查看 12 张原创卡片。</p>
        </section>

        <section class="rounded-2xl border border-line bg-white p-5">
          <div class="flex items-center justify-between">
            <h3 class="text-[14px] font-semibold">本考点掌握度</h3>
            <router-link to="/kp" class="text-[12px] text-sky hover:underline">考点详情</router-link>
          </div>
          <div class="mt-3">
            <div class="flex items-baseline justify-between text-[13px]">
              <span>{{ kpName }}</span>
              <span class="tabular text-muted">p {{ kpP.toFixed(2) }}</span>
            </div>
            <div class="mbar mt-2">
              <span :style="{ width: `${Math.round(kpP * 100)}%`, background: kpColor }"></span>
            </div>
            <p class="mt-2 text-[12px] text-ink-soft">
              等级 {{ kpLevel }} / 5 · 已作答 {{ kpInfo?.attemptCount ?? 0 }} 次，答对 {{ kpInfo?.correctCount ?? 0 }} 次
              <template v-if="wrongDist.length"> · 错因 {{ wrongDist.map((row) => `${row.type}（${row.cnt}）`).join('、') }}</template>
            </p>
          </div>
          <div v-if="ancestors.length" class="hairline mt-4 pt-3">
            <p class="text-[12px] font-medium text-ink-soft">前置依赖（kp_closure）</p>
            <ul class="mt-2 space-y-2 text-[12.5px]">
              <li v-for="node in ancestors" :key="node.kpId" class="flex items-center justify-between">
                <router-link to="/kp" class="hover:text-sky">{{ node.name }}</router-link>
                <span class="tabular" :class="Number(node.p ?? 0.2) >= 0.5 ? 'text-teal' : 'text-amber'">p {{ Number(node.p ?? 0.2).toFixed(2) }}</span>
              </li>
            </ul>
          </div>
        </section>
      </aside>
    </div>
  </div>
</template>
