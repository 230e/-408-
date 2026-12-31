<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { Icon } from '@iconify/vue'
import { profileApi } from '../api'
import { useAuthStore } from '../stores/auth'
import { renderLatex } from '../utils/latex'
import { toast } from '../utils/toast'

const auth = useAuthStore()

const PROGRESS_OPTIONS = [
  {
    value: 'NOT_STARTED',
    title: '还没开始',
    chip: '基础未过一轮',
    chipCls: 'bg-[#f1eee6] text-muted',
    desc: '课本忘得差不多，先补概念再刷题，诊断卷会偏基础。',
    foot: ['建议每日 120 分钟', 'BASE 阶段 4 周']
  },
  {
    value: 'TOO_MANY_WRONG',
    title: '错太多',
    chip: '一听就懂，一做就懵',
    chipCls: 'bg-accent/10 text-accent-ink',
    desc: '先把错因分清：概念没懂、算错、还是前置知识没打牢。',
    foot: ['建议每日 150 分钟', '先做错题归因']
  },
  {
    value: 'GAP_FILL',
    title: '查漏补缺',
    chip: '已过一轮',
    chipCls: 'bg-[#f1eee6] text-muted',
    desc: '整体有框架，个别考点不稳，用真题定位薄弱点。',
    foot: ['建议每日 150 分钟', 'REINFORCE 阶段起步']
  },
  {
    value: 'FRESHMAN',
    title: '我是大一 / 基础薄弱',
    chip: '先啃课本例题',
    chipCls: 'bg-[#f1eee6] text-muted',
    desc: '从考点图谱最底层节点开始，每个考点配公式卡与模板。',
    foot: ['建议每日 90 分钟', 'BASE 阶段 6 周']
  }
]

const EXAM_OPTIONS = [
  { value: 'NUM1', label: '数学一（高数 56% · 线代 22% · 概率 22%）' },
  { value: 'NUM2', label: '数学二（高数 78% · 线代 22% · 不考概率）' },
  { value: 'NUM3', label: '数学三（微积分 56% · 线代 22% · 概率 22%）' }
]

const QUESTIONS = [
  {
    q: 1,
    type: '选择',
    kp: '函数与极限',
    kpFull: '等价无穷小（泰勒展开）',
    diff: '●●○',
    stem: '当 \\(x\\to 0\\) 时，\\(\\dfrac{\\ln(1+x)-x}{x^2}\\) 的极限为（　　）',
    options: [
      { key: 'A', text: '\\(-\\dfrac{1}{2}\\)' },
      { key: 'B', text: '\\(\\dfrac{1}{2}\\)' },
      { key: 'C', text: '\\(-1\\)' },
      { key: 'D', text: '\\(0\\)' }
    ],
    answer: 'A'
  },
  {
    q: 2,
    type: '选择',
    kp: '线性代数',
    kpFull: '伴随与逆矩阵的行列式',
    diff: '●●○',
    stem: '设 \\(A\\) 为 3 阶矩阵，且 \\(|A| = 2\\)，则 \\(|2A^{-1}| =\\) （　　）',
    options: [
      { key: 'A', text: '\\(4\\)' },
      { key: 'B', text: '\\(2\\)' },
      { key: 'C', text: '\\(1\\)' },
      { key: 'D', text: '\\(8\\)' }
    ],
    answer: 'A'
  },
  {
    q: 3,
    type: '填空',
    kp: '定积分计算',
    kpFull: '分部积分法',
    diff: '●○○',
    stem: '计算 \\(\\displaystyle\\int_0^1 x e^{x}\\,\\mathrm{d}x =\\) （　　）',
    options: [],
    answer: '1'
  },
  {
    q: 4,
    type: '选择',
    kp: '多元函数微分',
    kpFull: '二元函数极值判别',
    diff: '●●○',
    stem: '函数 \\(f(x,y)=x^{2}-y^{2}\\) 在点 \\((0,0)\\) 处（　　）',
    options: [
      { key: 'A', text: '有极大值' },
      { key: 'B', text: '有极小值' },
      { key: 'C', text: '无极值' },
      { key: 'D', text: '不连续' }
    ],
    answer: 'C'
  },
  {
    q: 5,
    type: '选择',
    kp: '概率论',
    kpFull: '正态分布与标准化',
    diff: '●●○',
    stem: '设随机变量 \\(X\\sim N(0,1)\\)，\\(\\Phi(1)=0.8413\\)，则 \\(P(|X|<1) =\\) （　　）',
    options: [
      { key: 'A', text: '\\(0.3413\\)' },
      { key: 'B', text: '\\(0.6826\\)' },
      { key: 'C', text: '\\(0.9544\\)' },
      { key: 'D', text: '\\(0.5\\)' }
    ],
    answer: 'B'
  },
  {
    q: 6,
    type: '填空',
    kp: '重要极限',
    kpFull: '重要极限 · 第二个重要极限',
    diff: '●○○',
    stem: '\\(\\displaystyle\\lim_{n\\to\\infty}\\left(1+\\frac{2}{n}\\right)^{n} =\\) （　　）',
    options: [],
    answer: 'e^2'
  }
]

const step = ref(1)
const progress = ref('NOT_STARTED')
const examType = ref(auth.profile?.examType || 'NUM1')
const targetScore = ref(Number(auth.profile?.targetScore || 130))
const dailyMinutes = ref(Number(auth.profile?.dailyMinutes || 150))
const answers = ref<Record<number, string>>({ 1: '', 2: '', 3: '', 4: '', 5: '', 6: '' })
const saving = ref(false)
const submitting = ref(false)
const startedAt = ref(0)
const elapsed = ref(0)
let timerId: number | undefined

const result = ref<any>(null)
const planResult = ref<any>(null)

const progressName = computed(() => PROGRESS_OPTIONS.find((item) => item.value === progress.value)?.title || '还没开始')
const examLabel = computed(() => ({ NUM1: '数学一', NUM2: '数学二', NUM3: '数学三' } as Record<string, string>)[examType.value] || '数学一')
const targetOptions = computed(() => {
  const base = [110, 130, 140]
  const cur = Number(auth.profile?.targetScore || 0)
  return cur && !base.includes(cur) ? [...base, cur].sort((a, b) => a - b) : base
})
const dailyOptions = computed(() => {
  const base = [90, 150, 210]
  const cur = Number(auth.profile?.dailyMinutes || 0)
  return cur && !base.includes(cur) ? [...base, cur].sort((a, b) => a - b) : base
})
const answeredCount = computed(() => Object.values(answers.value).filter((v) => String(v).trim() !== '').length)
const timerText = computed(() => {
  const s = Math.floor(elapsed.value / 1000)
  return `${String(Math.floor(s / 60)).padStart(2, '0')}:${String(s % 60).padStart(2, '0')}`
})
const usedText = computed(() => {
  const s = Number(result.value?.used || 0)
  return `${Math.floor(s / 60)}′${String(s % 60).padStart(2, '0')}″`
})
const TASK_TYPE_LABEL: Record<string, string> = {
  KP_STUDY: '考点学习',
  VARIANT_DRILL: '变式训练',
  REVIEW: '复习巩固',
  DAILY: '每日一题',
  MOCK: '整卷模考'
}
function taskTypeLabel(type: any) {
  return TASK_TYPE_LABEL[String(type || '')] || '学习任务'
}
const planDays = computed(() => {
  const tasks = planResult.value?.tasks || []
  const map = new Map<string, any[]>()
  for (const task of tasks) {
    const date = String(task.taskDate || '').slice(0, 10)
    if (!map.has(date)) map.set(date, [])
    map.get(date)!.push(task)
  }
  return [...map.entries()].map(([date, list], idx) => ({ label: `D${idx + 1}`, date, tasks: list }))
})

function scoreLabel(v: number) {
  if (v === 110) return '110 分（过线稳妥）'
  if (v === 130) return '130 分（工科主流名校）'
  if (v === 140) return '140 分以上（冲刺顶尖）'
  return `${v} 分`
}
function dailyLabel(v: number) {
  if (v === 90) return '90 分钟'
  if (v === 150) return '150 分钟'
  if (v === 210) return '210 分钟以上'
  return `${v} 分钟`
}
function normalize(v: string) {
  return String(v).trim().toLowerCase().replace(/\s+/g, '').replace(/²/g, '^2').replace(/−/g, '-')
}
function showStep(n: number) {
  step.value = n
  window.scrollTo({ top: 0, behavior: 'smooth' })
}
function pickOption(q: number, key: string) {
  answers.value[q] = key
}
function pickBlank(q: number, value: string) {
  answers.value[q] = value
}

async function toStep2() {
  if (saving.value) return
  saving.value = true
  try {
    await profileApi.update({
      examType: examType.value,
      targetScore: targetScore.value,
      dailyMinutes: dailyMinutes.value
    })
    await auth.fetchMe().catch(() => undefined)
  } catch (error: any) {
    toast(error?.message || '保存档案失败，请稍后重试')
    saving.value = false
    return
  }
  saving.value = false
  showStep(2)
  startedAt.value = Date.now()
  elapsed.value = 0
  window.clearInterval(timerId)
  timerId = window.setInterval(() => {
    elapsed.value = Date.now() - startedAt.value
  }, 1000)
}

async function submitDiag() {
  if (submitting.value) return
  window.clearInterval(timerId)
  const allEmpty = Object.values(answers.value).every((v) => String(v).trim() === '')
  if (allEmpty && !window.confirm('还没有作答任何题目，仍要交卷吗？')) {
    timerId = window.setInterval(() => {
      elapsed.value = Date.now() - startedAt.value
    }, 1000)
    return
  }
  const used = Math.max(1, Math.round((Date.now() - startedAt.value) / 1000))
  let right = 0
  const rows = QUESTIONS.map((item) => {
    const mine = normalize(answers.value[item.q] || '')
    const ok = mine !== '' && mine === normalize(item.answer)
    if (ok) right += 1
    const displayKey = item.answer === 'e^2' ? 'e^{2}' : item.answer
    return { q: item.q, ok, answered: mine !== '', kp: item.kpFull, key: displayKey }
  })
  result.value = { score: right * 5, right, wrong: QUESTIONS.length - right, used, rows }
  submitting.value = true
  try {
    const data = await profileApi.diagnose(progress.value)
    planResult.value = data?.plan || null
    await auth.fetchMe().catch(() => undefined)
    toast('诊断完成：已生成首周学习计划')
  } catch (error: any) {
    planResult.value = null
    toast(error?.message || '诊断结果保存失败，请稍后重试')
  } finally {
    submitting.value = false
  }
  showStep(3)
}

function backStep1() {
  window.clearInterval(timerId)
  showStep(1)
}

onMounted(() => {
  if (auth.profile?.examType) {
    examType.value = auth.profile.examType
  }
})
onBeforeUnmount(() => window.clearInterval(timerId))
</script>

<template>
  <div class="min-h-full bg-paper text-ink">
    <header class="sticky top-0 z-20 border-b border-line bg-paper/90 backdrop-blur">
      <div class="mx-auto flex h-16 max-w-[1080px] items-center gap-6 px-6">
        <router-link to="/home" class="flex items-center gap-2.5 text-ink no-underline">
          <span class="app-brand-mark">数</span>
          <span class="text-[14px] font-semibold tracking-wide">数研 · 新手诊断</span>
        </router-link>
        <ol class="ml-auto flex items-center gap-2 text-[12.5px] text-muted" aria-label="诊断流程">
          <li class="flex items-center gap-2" :class="step === 1 ? 'font-semibold text-ink' : ''">
            <span class="grid size-5 place-items-center rounded-full text-[11px] font-semibold" :class="step >= 1 ? 'bg-ink text-white' : 'bg-[#e6e0d3] text-ink-soft'">1</span>自我介绍
          </li>
          <li aria-hidden="true" class="text-line">——</li>
          <li class="flex items-center gap-2" :class="step === 2 ? 'font-semibold text-ink' : ''">
            <span class="grid size-5 place-items-center rounded-full text-[11px] font-semibold" :class="step >= 2 ? 'bg-ink text-white' : 'bg-[#e6e0d3] text-ink-soft'">2</span>6 题诊断卷
          </li>
          <li aria-hidden="true" class="text-line">——</li>
          <li class="flex items-center gap-2" :class="step === 3 ? 'font-semibold text-ink' : ''">
            <span class="grid size-5 place-items-center rounded-full text-[11px] font-semibold" :class="step >= 3 ? 'bg-ink text-white' : 'bg-[#e6e0d3] text-ink-soft'">3</span>首周学习路径
          </li>
        </ol>
        <router-link to="/home" class="text-[12.5px] text-sky hover:underline">跳过，先去工作台</router-link>
      </div>
    </header>

    <main class="mx-auto max-w-[1080px] px-6 pb-24 pt-10">
      <!-- 第 1 步：四选一分流 -->
      <section v-show="step === 1" aria-labelledby="s1-title">
        <p class="text-[11.5px] tracking-[0.2em] text-muted">STEP 01 / 学习进度</p>
        <h1 id="s1-title" class="mt-2 font-serif text-[30px] font-semibold leading-tight">你的学习进度怎么样？</h1>
        <p class="mt-2 max-w-[620px] text-[14px] leading-relaxed text-ink-soft">
          选一项最接近的状态。我们会据此决定诊断卷的难度，并在交卷后给出首周学习路径与第一阶段（BASE）任务。
        </p>

        <div class="mt-7 grid gap-4 sm:grid-cols-2" role="radiogroup" aria-label="学习进度">
          <button
            v-for="item in PROGRESS_OPTIONS"
            :key="item.value"
            type="button"
            class="group rounded-2xl border border-line bg-white p-5 text-left transition hover:border-[#c9c2b3] hover:shadow-[0_10px_24px_-18px_rgba(22,32,47,0.5)] aria-pressed:border-accent aria-pressed:bg-[#fdf6f3]"
            role="radio"
            :aria-pressed="String(progress === item.value)"
            @click="progress = item.value"
          >
            <span class="flex items-center justify-between">
              <span class="font-serif text-[17px] font-semibold">{{ item.title }}</span>
              <span class="chip" :class="item.chipCls">{{ item.chip }}</span>
            </span>
            <span class="mt-2 block text-[13px] leading-relaxed text-ink-soft">{{ item.desc }}</span>
            <span class="mt-4 flex items-center gap-4 text-[12px] text-muted">
              <span v-for="foot in item.foot" :key="foot">{{ foot }}</span>
            </span>
          </button>
        </div>

        <div class="mt-8 grid gap-5 rounded-2xl border border-line bg-white p-6 md:grid-cols-3">
          <div>
            <label for="exam-type" class="mb-1.5 block text-[12.5px] font-medium text-ink-soft">报考科类</label>
            <select id="exam-type" v-model="examType" class="field">
              <option v-for="item in EXAM_OPTIONS" :key="item.value" :value="item.value">{{ item.label }}</option>
            </select>
          </div>
          <div>
            <label for="target-score" class="mb-1.5 block text-[12.5px] font-medium text-ink-soft">目标分数</label>
            <select id="target-score" v-model.number="targetScore" class="field">
              <option v-for="v in targetOptions" :key="v" :value="v">{{ scoreLabel(v) }}</option>
            </select>
          </div>
          <div>
            <label for="daily-min" class="mb-1.5 block text-[12.5px] font-medium text-ink-soft">每日可投入</label>
            <select id="daily-min" v-model.number="dailyMinutes" class="field">
              <option v-for="v in dailyOptions" :key="v" :value="v">{{ dailyLabel(v) }}</option>
            </select>
          </div>
        </div>

        <div class="mt-8 flex flex-wrap items-center gap-4">
          <button type="button" class="btn btn-primary h-11 px-6 text-[14.5px]" :disabled="saving" @click="toStep2">
            开始 6 题诊断卷（约 12 分钟）
          </button>
          <p class="text-[12.5px] text-muted">诊断卷只用于确定学习起点，不进错题本，也不影响掌握度统计。</p>
        </div>
      </section>

      <!-- 第 2 步：诊断卷 -->
      <section v-show="step === 2" aria-labelledby="s2-title">
        <div class="flex flex-wrap items-end justify-between gap-4">
          <div>
            <p class="text-[11.5px] tracking-[0.2em] text-muted">STEP 02 / 诊断卷</p>
            <h1 id="s2-title" class="mt-2 font-serif text-[30px] font-semibold leading-tight">高数 · 线代 · 概率各 2 题</h1>
            <p class="mt-2 text-[14px] text-ink-soft">
              已选：<b class="font-medium text-ink">{{ progressName }}</b> · {{ examLabel }} · 目标 {{ targetScore }} 分
            </p>
          </div>
          <div class="flex items-center gap-3">
            <span class="tb-chip"><Icon icon="lucide:clock" class="text-[14px]" aria-hidden="true" />已用 <b class="tabular text-ink">{{ timerText }}</b></span>
            <span class="tb-chip">已答 <b class="tabular text-ink">{{ answeredCount }}</b> / 6</span>
          </div>
        </div>

        <div class="mt-6 space-y-5">
          <article v-for="item in QUESTIONS" :key="item.q" class="rounded-2xl border border-line bg-white p-6">
            <div class="flex flex-wrap items-center gap-1.5">
              <span class="chip bg-ink text-white">第 {{ item.q }} 题 · {{ item.type }}</span>
              <span class="chip bg-[#f1eee6] text-ink-soft">{{ item.kp }}</span>
              <span class="chip bg-[#f1eee6] text-ink-soft">难度 {{ item.diff }}</span>
            </div>
            <p class="mt-4 text-[15px] leading-8" v-html="renderLatex(item.stem)"></p>
            <div v-if="item.options.length" class="mt-4 grid gap-2.5 sm:grid-cols-2">
              <button
                v-for="opt in item.options"
                :key="opt.key"
                type="button"
                class="flex items-center gap-3 rounded-xl border border-line px-4 py-3 text-left text-[14px] hover:border-[#c9c2b3] aria-pressed:border-accent aria-pressed:bg-[#fdf6f3]"
                :aria-pressed="String(answers[item.q] === opt.key)"
                @click="pickOption(item.q, opt.key)"
              >
                <span class="grid size-6 flex-none place-items-center rounded-full border border-line text-[12px] font-semibold">{{ opt.key }}</span>
                <span v-html="renderLatex(opt.text)"></span>
              </button>
            </div>
            <input
              v-else
              type="text"
              inputmode="text"
              autocomplete="off"
              class="field mt-4 max-w-[240px]"
              :placeholder="item.q === 3 ? '填写结果，如 1' : '填写结果，如 e^2'"
              :aria-label="`第 ${item.q} 题答案`"
              :value="answers[item.q]"
              @input="pickBlank(item.q, ($event.target as HTMLInputElement).value)"
            >
          </article>
        </div>

        <div class="mt-8 flex flex-wrap items-center gap-4">
          <button type="button" class="btn btn-primary h-11 px-6 text-[14.5px]" :disabled="submitting" @click="submitDiag">交卷并生成首周路径</button>
          <button type="button" class="btn btn-ghost h-11" @click="backStep1">返回上一步</button>
          <p class="text-[12.5px] text-muted">未作答的题按未答处理。</p>
        </div>
      </section>

      <!-- 第 3 步：结果与首周路径 -->
      <section v-show="step === 3" aria-labelledby="s3-title">
        <p class="text-[11.5px] tracking-[0.2em] text-muted">STEP 03 / 生成首周计划</p>
        <h1 id="s3-title" class="mt-2 font-serif text-[30px] font-semibold leading-tight">诊断完成：你的起点在「基础 + 薄弱」之间</h1>
        <p class="mt-2 max-w-[680px] text-[14px] leading-relaxed text-ink-soft">
          交卷后按考纲生成首周学习路径，并写入学习计划。
        </p>

        <div class="mt-7 grid gap-5 lg:grid-cols-[1.35fr_1fr]">
          <!-- 成绩卡 -->
          <div class="rounded-2xl border border-line bg-white p-6">
            <div class="flex flex-wrap items-start justify-between gap-4">
              <div>
                <p class="text-[12.5px] text-muted">诊断卷得分（6 题 · 每题 5 分）</p>
                <p class="mt-1 font-serif text-[40px] font-semibold leading-none">
                  {{ result?.score ?? 0 }}<span class="text-[16px] font-normal text-muted"> / 30</span>
                </p>
              </div>
              <div class="flex gap-2 text-right text-[12px] text-muted">
                <div class="rounded-xl bg-[#f7f4ec] px-3 py-2"><b class="block tabular text-[17px] font-semibold text-teal">{{ result?.right ?? 0 }}</b>答对</div>
                <div class="rounded-xl bg-[#f7f4ec] px-3 py-2"><b class="block tabular text-[17px] font-semibold text-accent">{{ result?.wrong ?? 0 }}</b>答错 / 未答</div>
                <div class="rounded-xl bg-[#f7f4ec] px-3 py-2"><b class="block tabular text-[17px] font-semibold text-ink">{{ usedText }}</b>用时</div>
              </div>
            </div>

            <div class="hairline mt-5 pt-5">
              <p class="text-[13px] font-medium">逐题反馈（按考点暴露薄弱点）</p>
              <ul class="mt-3 space-y-2 text-[13px]">
                <li
                  v-for="row in result?.rows || []"
                  :key="row.q"
                  class="flex flex-wrap items-center gap-x-3 gap-y-1 rounded-xl border border-line-2 px-3 py-2"
                >
                  <span class="tabular text-[12px] text-muted">Q{{ row.q }}</span>
                  <span class="chip" :class="row.ok ? 'text-teal bg-[#e7f1ee]' : row.answered ? 'text-accent-ink bg-accent/10' : 'text-muted bg-[#f1eee6]'">
                    {{ row.ok ? '答对' : row.answered ? '答错' : '未答' }}
                  </span>
                  <span class="min-w-0 flex-1">{{ row.kp }}</span>
                  <span class="text-[12px] text-muted">答案 <span v-html="renderLatex(`\\(${row.key}\\)`)"></span></span>
                </li>
              </ul>
            </div>
          </div>

          <!-- 首周路径 -->
          <div class="rounded-2xl border border-line bg-white p-6">
            <div class="flex items-center gap-2">
              <span class="grid size-7 place-items-center rounded-lg bg-[#eef2f8] text-sky">
                <Icon icon="lucide:sparkles" class="text-[15px]" aria-hidden="true" />
              </span>
              <p class="text-[13.5px] font-semibold">首周学习路径（BASE · 第 1 阶段）</p>
            </div>
            <ol v-if="planDays.length" class="mt-4 space-y-3 text-[13px]">
              <li v-for="day in planDays" :key="day.label" class="flex gap-3">
                <span class="mt-0.5 w-10 flex-none tabular text-[12px] font-semibold text-muted">{{ day.label }}</span>
                <span class="min-w-0">
                  <template v-for="(task, idx) in day.tasks" :key="task.taskId">
                    <b class="font-medium">{{ task.kpName || '考点任务' }}</b>
                    <span class="text-ink-soft"> · {{ taskTypeLabel(task.taskType) }} · {{ task.estMinutes }} 分钟</span>
                    <br v-if="idx < day.tasks.length - 1">
                  </template>
                </span>
              </li>
            </ol>
            <p v-else class="mt-4 text-[12.5px] leading-relaxed text-muted">首周学习路径暂未生成：可到学习计划页查看，或稍后重试。</p>
            <div class="mt-5 flex flex-wrap gap-3">
              <router-link to="/plan" class="btn btn-primary">确认并生成学习计划</router-link>
              <router-link to="/home" class="btn btn-ghost">先看看工作台</router-link>
            </div>
            <p class="mt-3 text-[11.5px] leading-relaxed text-muted">
              {{ planResult ? `已生成首周学习计划（v${planResult.version}），可在学习计划页查看。` : '计划生成失败时不会影响你的现有计划。' }}
            </p>
          </div>
        </div>
      </section>
    </main>
  </div>
</template>
