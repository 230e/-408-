<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { Icon } from '@iconify/vue'
import { aiApi, kpApi, masteryApi, planApi } from '../api'
import { useAuthStore } from '../stores/auth'
import { toast } from '../utils/toast'

const auth = useAuthStore()

const EXAM_LABEL: Record<string, string> = { NUM1: '数学一', NUM2: '数学二', NUM3: '数学三' }
const STAGES = [
  {
    key: 'BASE',
    label: 'BASE · 打基础',
    desc: '补概念与模板，薄弱考点优先',
    detail:
      'BASE 阶段重点：把「考频高但 p 低」的考点补到 0.5 以上。每周节奏：3 天概念补漏 + 2 天变式 + 1 天阶段小测 + 1 天周复盘。前置缺口（p < 0.5 的祖先考点）会自动插为 KP_STUDY 补漏任务，同一前置 7 天内只补一次。'
  },
  {
    key: 'REINFORCE',
    label: 'REINFORCE · 强化',
    desc: '按专题刷真题，变式与模板固化',
    detail:
      'REINFORCE 阶段重点：按专题刷真题（2009—2026），每个考点配变式 2 题与模板固化；每周 1 次整卷限时模考，模考只做诊断、不写掌握度。'
  },
  {
    key: 'SPRINT',
    label: 'SPRINT · 冲刺',
    desc: '整卷限时模考 + 抗遗忘复习',
    detail:
      'SPRINT 阶段重点：每周 2 套整卷模考 + 抗遗忘复习卷，错题本只保留未攻克项；提分 ROI 沙盘每周重算，优先处理「考频高、p 低、边际难度适中」的考点。'
  }
]

const loading = ref(true)
const planData = ref<any>(null)
const freq = ref<any[]>([])
const mastery = ref<any[]>([])
const selectedStage = ref('BASE')
const adjustText = ref('')
const historyOpen = ref(false)
const historyLoading = ref(false)
const historyRows = ref<any[]>([])
const draftOpen = ref(false)
const draftBusy = ref(false)
const confirming = ref(false)
const draftData = ref<any>(null)
/* AI 计划生成表单：目标分 / 每日可用时间 / 重点考点 / 备注 */
const planFormOpen = ref(false)
const planForm = reactive({ targetScore: 110, dailyMinutes: 90, focusKpIds: [] as number[], note: '' })
const kpOptions = computed(() =>
  mastery.value
    .map((row) => ({ kpId: Number(row.kpId), kpName: String(row.kpName), p: Number(row.p ?? 0.2) }))
    .sort((a, b) => a.p - b.p)
)
const draftBasis = computed<any>(() => draftData.value?.basis || draftData.value?.draft?.basis || null)
const goals = computed<any>(() => week.value?.goals || null)

const plan = computed<any | null>(() => planData.value?.plan || null)
const week = computed<any>(() => planData.value?.week || { from: '', to: '', done: 0, total: 0, days: [] })
const profile = computed<any>(() => planData.value?.profile || {})
const examLabel = computed(() => EXAM_LABEL[profile.value.examType || auth.examType] || '数学一')
const currentStage = computed(() => String(profile.value.currentStage || 'BASE'))
const versionText = computed(() => (plan.value ? `v${plan.value.version}` : 'v—'))
const days = computed<any[]>(() => week.value.days || [])
const weekDone = computed(() => Number(week.value.done || 0))
const weekTotal = computed(() => Number(week.value.total || 0))
const weekPercent = computed(() => (weekTotal.value ? Math.round((weekDone.value / weekTotal.value) * 100) : 0))
const weekNo = computed<number | null>(() => {
  const start = plan.value?.startDate
  if (!start) return null
  const startDate = new Date(`${String(start).slice(0, 10)}T00:00:00`)
  if (Number.isNaN(startDate.getTime())) return null
  const today = new Date()
  today.setHours(0, 0, 0, 0)
  return Math.max(1, Math.floor((today.getTime() - startDate.getTime()) / (7 * 86400000)) + 1)
})
const currentStageDetail = computed(() => STAGES.find((s) => s.key === selectedStage.value)?.detail || '')

const masteryMap = computed(() => {
  const map = new Map<number, any>()
  for (const row of mastery.value) {
    map.set(Number(row.kpId), row)
  }
  return map
})

const roiRows = computed(() => {
  const rows = freq.value
    .map((row) => {
      const kpId = Number(row.kpId)
      const p = Number(masteryMap.value.get(kpId)?.p ?? 0.2)
      const frequency = Number(row.examFrequency || 0)
      const difficulty = Number(row.difficultyAvg ?? 1) || 1
      return { kpId, name: row.name, gap: frequency * (1 - p) * difficulty }
    })
    .sort((a, b) => b.gap - a.gap)
    .slice(0, 5)
  const max = rows[0]?.gap || 1
  return rows.map((row, idx) => ({
    ...row,
    width: Math.max(6, Math.round((row.gap / max) * 100)),
    color: idx < 2 ? '#c2402a' : idx === 2 ? '#d9563d' : '#b4791a'
  }))
})

function mmdd(value: any) {
  return String(value || '').slice(5, 10)
}
function stageRange(key: string) {
  if (key === 'BASE' && plan.value) {
    return `${String(plan.value.startDate || '').slice(0, 10)} → ${String(plan.value.endDate || '').slice(0, 10)}`
  }
  return '待阶段规划'
}
function stageProgress(key: string) {
  if (key === 'BASE' && plan.value) return weekPercent.value
  return 0
}
function stageFoot(key: string) {
  if (key === 'BASE' && plan.value) return `共 1 周 · 完成 ${weekPercent.value}%`
  return '尚未开始'
}
function stageActive(key: string) {
  return key === currentStage.value && Boolean(plan.value)
}
function taskChipClass(task: any, day: any) {
  if (task.status === 'DONE') return 'bg-[#e7f1ee] text-teal'
  if (day.isToday) return 'bg-[#fdf3e1] text-[#7a5010]'
  return 'bg-[#eef2f8] text-sky'
}
function taskLabel(task: any) {
  const name = task.kpName ? ` ${task.kpName}` : ''
  const minutes = task.estMinutes ? ` ${task.estMinutes}′` : ''
  const done = task.status === 'DONE' ? ' ✓' : ''
  return `${task.taskType || 'TASK'}${name}${minutes}${done}`
}
function taskStart(task: any) {
  const ids = task.questionIds
  return Array.isArray(ids) && ids.length ? `/question/${ids[0]}?entry=PLAN&taskId=${task.taskId}` : '/kp'
}
function dayStart(day: any) {
  const task = (day.tasks || []).find(
    (t: any) => t.status !== 'DONE' && Array.isArray(t.questionIds) && t.questionIds.length
  )
  return task ? taskStart(task) : '/home'
}
function goalPercent(done: any, target: any) {
  const t = Number(target || 0)
  if (!t) return 0
  return Math.min(100, Math.round((Number(done || 0) / t) * 100))
}
const draftDays = computed<any[]>(() => {
  const tasks = draftData.value?.draft?.weeklyTasks || []
  const map = new Map<string, any[]>()
  for (const task of tasks) {
    const date = String(task.date || '').slice(0, 10)
    if (!map.has(date)) map.set(date, [])
    map.get(date)!.push(task)
  }
  return Array.from(map.entries()).map(([date, list]) => ({ date, tasks: list }))
})
const draftTotalMinutes = computed(() =>
  (draftData.value?.draft?.weeklyTasks || []).reduce((sum: number, t: any) => sum + Number(t.estMinutes || 0), 0)
)

function openPlanForm() {
  planForm.targetScore = Number(profile.value.targetScore ?? auth.profile?.targetScore ?? 110)
  planForm.dailyMinutes = Number(profile.value.dailyMinutes ?? 90) || 90
  planForm.focusKpIds = []
  planForm.note = ''
  planFormOpen.value = true
}

function toggleFocus(kpId: number) {
  const index = planForm.focusKpIds.indexOf(kpId)
  if (index >= 0) {
    planForm.focusKpIds.splice(index, 1)
  } else if (planForm.focusKpIds.length < 6) {
    planForm.focusKpIds.push(kpId)
  } else {
    toast('重点考点最多选 6 个')
  }
}

async function submitPlanForm() {
  if (draftBusy.value) return
  const targetScore = Number(planForm.targetScore)
  const dailyMinutes = Number(planForm.dailyMinutes)
  if (!targetScore || targetScore < 60 || targetScore > 150) {
    toast('目标分请在 60~150 之间')
    return
  }
  if (!dailyMinutes || dailyMinutes < 20 || dailyMinutes > 480) {
    toast('每日可用时间请在 20~480 分钟之间')
    return
  }
  draftBusy.value = true
  try {
    const res = await aiApi.planGenerate({
      targetScore,
      dailyMinutes,
      focusKpIds: [...planForm.focusKpIds],
      note: planForm.note.trim()
    })
    draftData.value = res
    planFormOpen.value = false
    draftOpen.value = true
    toast('AI 已按你的目标、错题与备注生成计划草案，请确认后写入')
  } catch (error: any) {
    toast(error?.message || 'AI 生成计划草案失败')
  } finally {
    draftBusy.value = false
  }
}

async function submitAdjust() {
  const text = adjustText.value.trim()
  if (!text) {
    toast('先用一句话说说想怎么调整')
    return
  }
  if (draftBusy.value) return
  draftBusy.value = true
  try {
    const res = await aiApi.planAdjust(text, draftData.value?.draftId)
    draftData.value = res
    draftOpen.value = true
    toast('AI 已按你的要求调整草案，请确认后写入')
  } catch (error: any) {
    toast(error?.message || 'AI 调整计划失败')
  } finally {
    draftBusy.value = false
  }
}

function pickPrompt(text: string) {
  adjustText.value = text
}

async function confirmDraft() {
  const draftId = draftData.value?.draftId
  if (!draftId || confirming.value) return
  confirming.value = true
  try {
    const res = await planApi.confirmDraft(draftId)
    toast(`草案已写入正式计划 v${res?.version ?? '—'}（${res?.taskCount ?? 0} 个任务）`)
    draftOpen.value = false
    draftData.value = null
    await load()
  } catch (error: any) {
    toast(error?.message || '确认草案失败')
  } finally {
    confirming.value = false
  }
}

async function openHistory() {
  historyOpen.value = true
  historyLoading.value = true
  try {
    historyRows.value = (await planApi.history()) || []
  } catch (error: any) {
    historyRows.value = []
    toast(error?.message || '版本历史加载失败')
  } finally {
    historyLoading.value = false
  }
}

function historyTime(value: any) {
  return String(value || '').replace('T', ' ').slice(0, 16)
}

async function load() {
  loading.value = true
  const [weekRes, freqRes, masteryRes] = await Promise.allSettled([
    planApi.week(),
    kpApi.frequency(auth.examType),
    masteryApi.kps()
  ])
  planData.value = weekRes.status === 'fulfilled' ? weekRes.value : null
  freq.value = freqRes.status === 'fulfilled' ? freqRes.value || [] : []
  mastery.value = masteryRes.status === 'fulfilled' ? masteryRes.value || [] : []
  selectedStage.value = currentStage.value
  loading.value = false
}

onMounted(load)
</script>

<template>
  <div class="mx-auto max-w-[1240px] px-7 py-6">
    <!-- 计划头 -->
    <section class="rounded-2xl border border-line bg-white p-5">
      <div class="flex flex-wrap items-end justify-between gap-4">
        <div>
          <p class="text-[11.5px] tracking-[0.16em] text-muted">
            {{ examLabel }} · 目标 {{ profile.targetScore ?? auth.profile?.targetScore ?? '—' }} 分 · 每日 {{ profile.dailyMinutes ?? '—' }} 分钟
          </p>
          <h2 class="mt-1.5 font-serif text-[23px] font-semibold">备考计划 {{ versionText }}</h2>
          <p class="mt-1 text-[12.5px] text-muted">
            由学习计划智能体生成草案，<b class="font-medium text-ink-soft">你确认后</b>才写入数据库；每次写入版本号 +1，保留历史版本可对比。
          </p>
        </div>
        <div class="flex flex-wrap gap-2">
          <button type="button" class="btn btn-ghost h-9" :disabled="draftBusy" @click="openPlanForm">
            <Icon icon="lucide:refresh-cw" class="text-[14px]" aria-hidden="true" />{{ draftBusy ? 'AI 生成中…' : '重新生成计划草案' }}
          </button>
          <button type="button" class="btn btn-ghost h-9" @click="openHistory">
            <Icon icon="lucide:clock" class="text-[14px]" aria-hidden="true" />版本历史
          </button>
        </div>
      </div>

      <!-- 三阶段 -->
      <div class="mt-5 grid gap-3 md:grid-cols-3" role="tablist" aria-label="三阶段">
        <button
          v-for="stage in STAGES"
          :key="stage.key"
          type="button"
          role="tab"
          class="phase rounded-2xl border border-line p-4 text-left transition hover:border-[#c9c2b3] aria-selected:border-ink aria-selected:bg-[#faf8f2]"
          :aria-selected="String(selectedStage === stage.key)"
          @click="selectedStage = stage.key"
        >
          <span class="flex items-center justify-between text-[12px] text-muted">
            <span class="tracking-[0.14em]">{{ stage.label }}</span>
            <span class="chip" :class="stageActive(stage.key) ? 'bg-ink text-white' : 'bg-[#f1eee6] text-muted'">
              {{ stageActive(stage.key) ? '进行中' : '未开始' }}
            </span>
          </span>
          <span class="mt-2 block font-serif text-[17px] font-semibold">{{ stageRange(stage.key) }}</span>
          <span class="mt-1.5 block text-[12.5px] text-ink-soft">{{ stage.desc }}</span>
          <span class="mbar mt-3 block"><span :style="{ width: `${stageProgress(stage.key)}%`, background: '#16202f' }"></span></span>
          <span class="mt-1.5 block text-[11.5px] text-muted">{{ stageFoot(stage.key) }}</span>
        </button>
      </div>
      <div class="mt-3 rounded-xl bg-[#faf8f2] px-4 py-3 text-[12.5px] leading-relaxed text-ink-soft">{{ currentStageDetail }}</div>
    </section>

    <div class="mt-5 grid gap-5 xl:grid-cols-[minmax(0,1fr)_306px]">
      <div class="min-w-0 space-y-5">
        <!-- 本周任务 -->
        <section class="rounded-2xl border border-line bg-white">
          <div class="flex flex-wrap items-end justify-between gap-3 border-b border-line px-5 py-4">
            <div>
              <h3 class="text-[15px] font-semibold">
                本周任务 · {{ mmdd(week.from) }} 至 {{ mmdd(week.to) }}（{{ currentStage }}{{ weekNo ? ` 第 ${weekNo} 周` : '' }}）
              </h3>
              <p class="mt-0.5 text-[12px] text-muted">周目标：按考纲推进薄弱考点，完成本周计划任务并消除到期复习点</p>
            </div>
            <span class="chip bg-[#f1eee6] text-ink-soft">本周完成 {{ weekDone }} / {{ weekTotal }} 个任务</span>
          </div>

          <!-- 周目标量化：一周学多少 -->
          <div v-if="goals" class="grid grid-cols-2 gap-2 border-b border-line px-5 py-3 sm:grid-cols-4">
            <div class="rounded-xl bg-[#faf8f2] px-3 py-2">
              <p class="text-[11.5px] text-muted">掌握考点</p>
              <p class="tabular mt-0.5 text-[15px] font-semibold">
                {{ goals.kpDone }}<span class="text-[12px] font-normal text-muted"> / {{ goals.kpTarget }}</span>
              </p>
              <div class="mbar mt-1.5"><span :style="{ width: `${goalPercent(goals.kpDone, goals.kpTarget)}%`, background: '#16202f' }"></span></div>
            </div>
            <div class="rounded-xl bg-[#faf8f2] px-3 py-2">
              <p class="text-[11.5px] text-muted">本周刷题</p>
              <p class="tabular mt-0.5 text-[15px] font-semibold">
                {{ goals.questionDone }}<span class="text-[12px] font-normal text-muted"> / {{ goals.questionTarget }}</span>
              </p>
              <div class="mbar mt-1.5"><span :style="{ width: `${goalPercent(goals.questionDone, goals.questionTarget)}%`, background: '#2e5a8f' }"></span></div>
            </div>
            <div class="rounded-xl bg-[#faf8f2] px-3 py-2">
              <p class="text-[11.5px] text-muted">消灭错题任务</p>
              <p class="tabular mt-0.5 text-[15px] font-semibold">
                {{ goals.wrongDone }}<span class="text-[12px] font-normal text-muted"> / {{ goals.wrongTarget }}</span>
              </p>
              <div class="mbar mt-1.5"><span :style="{ width: `${goalPercent(goals.wrongDone, goals.wrongTarget)}%`, background: '#c2402a' }"></span></div>
            </div>
            <div class="rounded-xl bg-[#faf8f2] px-3 py-2">
              <p class="text-[11.5px] text-muted">学习时长（分钟）</p>
              <p class="tabular mt-0.5 text-[15px] font-semibold">
                {{ goals.minutesDone }}<span class="text-[12px] font-normal text-muted"> / {{ goals.minutesTarget }}</span>
              </p>
              <div class="mbar mt-1.5"><span :style="{ width: `${goalPercent(goals.minutesDone, goals.minutesTarget)}%`, background: '#b4791a' }"></span></div>
            </div>
          </div>

          <p v-if="loading" class="px-5 py-4 text-[12.5px] text-muted">正在加载本周计划…</p>

          <ul v-else-if="weekTotal" class="divide-y divide-[#efebe3]">
            <li
              v-for="day in days"
              :key="day.date"
              class="flex flex-wrap items-center gap-x-4 gap-y-2 px-5 py-3.5"
              :class="day.isToday ? 'bg-[#fdf8f0]' : ''"
            >
              <div class="w-[92px] flex-none text-[12.5px]">
                <b class="font-medium" :class="day.isToday ? 'text-accent-ink' : ''">{{ day.weekday }}{{ day.isToday ? ' · 今天' : '' }}</b>
                <span class="block text-[11.5px] text-muted">{{ mmdd(day.date) }}</span>
              </div>
              <div class="flex min-w-0 flex-1 flex-wrap gap-2">
                <template v-for="task in day.tasks" :key="task.taskId">
                  <router-link
                    v-if="task.status !== 'DONE' && Array.isArray(task.questionIds) && task.questionIds.length"
                    :to="taskStart(task)"
                    class="chip transition hover:ring-1 hover:ring-[#c9c2b3]"
                    :class="taskChipClass(task, day)"
                    :title="task.why || '点击去做题，交卷后自动完成该任务'"
                  >{{ taskLabel(task) }} →</router-link>
                  <span v-else class="chip" :class="taskChipClass(task, day)" :title="task.why || ''">{{ taskLabel(task) }}</span>
                </template>
                <span v-if="!day.tasks.length" class="text-[11.5px] text-muted">无任务</span>
              </div>
              <router-link v-if="day.isToday && day.tasks.length" :to="dayStart(day)" class="btn btn-ghost h-8 px-3 text-[12.5px]">去完成</router-link>
            </li>
          </ul>

          <div v-else class="px-5 py-4">
            <div class="rounded-2xl border border-dashed border-[#d6cfbf] bg-white/60 px-4 py-3 text-[12.5px] leading-relaxed text-muted">
              本周暂无计划任务：完成新手诊断后系统会按考纲生成 7 天计划（每天 2 个考点任务，逐条附推荐理由）。
              <router-link to="/diagnostic" class="text-sky hover:underline">去完成新手诊断</router-link>
            </div>
          </div>
        </section>

        <!-- 对话式改计划 -->
        <section id="adjust" class="rounded-2xl border border-line bg-white p-5">
          <div class="flex items-start gap-3">
            <span class="grid size-8 flex-none place-items-center rounded-lg bg-[#eef2f8] text-sky">
              <Icon icon="lucide:message-square" class="text-[16px]" aria-hidden="true" />
            </span>
            <div class="min-w-0 flex-1">
              <h3 class="text-[15px] font-semibold">用一句话改计划</h3>
              <p class="mt-1 text-[12.5px] leading-relaxed text-ink-soft">
                说清你的实际情况，智能体会读当前计划与掌握度快照，生成重排草案。<b class="font-medium text-ink-soft">草案需要你点确认才会生效。</b>
              </p>
            </div>
          </div>

          <div class="mt-3 flex flex-wrap gap-2">
            <button type="button" class="rounded-full border border-line bg-white px-3 py-1.5 text-[12.5px] text-ink-soft hover:border-[#c9c2b3] hover:text-ink" @click="pickPrompt('这周高数进度乱了，怎么调？')">这周高数进度乱了，怎么调？</button>
            <button type="button" class="rounded-full border border-line bg-white px-3 py-1.5 text-[12.5px] text-ink-soft hover:border-[#c9c2b3] hover:text-ink" @click="pickPrompt('周四有课，把任务压到 25 分钟')">周四有课，把任务压到 25 分钟</button>
            <button type="button" class="rounded-full border border-line bg-white px-3 py-1.5 text-[12.5px] text-ink-soft hover:border-[#c9c2b3] hover:text-ink" @click="pickPrompt('把本周错题排进计划')">把本周错题排进计划</button>
          </div>

          <form class="mt-3 flex items-end gap-2" @submit.prevent="submitAdjust">
            <label class="sr-only" for="plan-input">输入调整要求</label>
            <input id="plan-input" v-model="adjustText" type="text" class="field flex-1" placeholder="例如：这周高数进度乱了，怎么调？">
            <button type="submit" class="btn btn-primary h-10 px-5" :disabled="draftBusy">{{ draftBusy ? '生成中…' : '生成草案' }}</button>
          </form>
        </section>
      </div>

      <!-- 右栏 -->
      <aside class="min-w-0 space-y-5">
        <section class="rounded-2xl border border-line bg-white p-5">
          <h3 class="text-[14px] font-semibold">当前版本</h3>
          <ul v-if="plan" class="mt-3 space-y-2.5 text-[12.5px]">
            <li class="flex items-center justify-between">
              <span>
                <b class="font-medium">v{{ plan.version }}</b> · {{ String(plan.createdAt || '').slice(0, 16).replace('T', ' ') }}
                <span class="block text-[11.5px] text-muted">初始学习计划（按考纲 7 天）</span>
              </span>
              <span class="chip bg-ink text-white">当前</span>
            </li>
          </ul>
          <p v-else class="mt-3 text-[12.5px] text-muted">暂无计划版本：完成新手诊断后生成首个学习计划。</p>
        </section>

        <section class="rounded-2xl border border-line bg-white p-5">
          <h3 class="text-[14px] font-semibold">提分 ROI 沙盘（Top 5）</h3>
          <p class="mt-1 text-[11.5px] text-muted">回答「这 20% 精力该投到哪」</p>
          <ul v-if="roiRows.length" class="mt-3 space-y-3 text-[12.5px]">
            <li v-for="row in roiRows" :key="row.kpId">
              <div class="flex justify-between">
                <span>{{ row.name }}</span>
                <span class="tabular text-muted">gap {{ row.gap.toFixed(1) }}</span>
              </div>
              <div class="mbar mt-1.5"><span :style="{ width: `${row.width}%`, background: row.color }"></span></div>
            </li>
          </ul>
          <p v-else class="mt-3 text-[12.5px] text-muted">暂无考频数据：到管理后台导入题源后生成。</p>
          <p class="mt-3 text-[11.5px] leading-relaxed text-muted">gap = 考频 × (1 − p) × 难度均值</p>
        </section>

        <section class="rounded-2xl bg-ink p-5 text-white">
          <p class="text-[11.5px] tracking-[0.16em] text-white/45">每日自动重排</p>
          <p class="mt-2 text-[13px] leading-relaxed">
            SpringBoot <code class="rounded bg-white/10 px-1 py-0.5 text-[11.5px]">@Scheduled</code> 每日 04:00 触发，Redis 锁防并发；<b>LLM 出草案、Java 落库与调度</b>。
          </p>
          <ul class="mt-3 space-y-1.5 text-[12px] text-white/60">
            <li>· 读 mastery 与 plan_task 完成率</li>
            <li>· 完成率 &lt; 60% 时生成重排草案</li>
            <li>· AI 服务不可用时降级为规则模板</li>
          </ul>
          <div class="mt-4 rounded-xl bg-white/[0.07] p-3 text-[12px]">
            <div class="flex justify-between">
              <span class="text-white/60">本周任务完成率</span>
              <span class="tabular font-semibold">{{ weekPercent }}%</span>
            </div>
            <div class="mt-2 h-1.5 overflow-hidden rounded-full bg-white/15">
              <span class="block h-full rounded-full bg-[#ef876f]" :style="{ width: `${weekPercent}%` }"></span>
            </div>
          </div>
        </section>
      </aside>
    </div>

    <!-- AI 生成计划草案：先收集目标分 / 每日时长 / 重点考点 / 备注 -->
    <div v-if="planFormOpen" class="fixed inset-0 z-50 flex items-center justify-center bg-black/30 p-4" @click.self="planFormOpen = false">
      <div class="flex max-h-[88vh] w-full max-w-[560px] flex-col rounded-2xl border border-line bg-white p-5 shadow-xl" role="dialog" aria-modal="true" aria-label="生成 AI 计划草案">
        <div class="flex items-center justify-between">
          <h3 class="font-serif text-[17px] font-semibold">生成 AI 计划草案</h3>
          <button type="button" class="text-muted hover:text-ink" aria-label="关闭" @click="planFormOpen = false">
            <Icon icon="lucide:x" class="text-[16px]" aria-hidden="true" />
          </button>
        </div>
        <p class="mt-1 text-[12px] leading-relaxed text-muted">AI 会结合你下面填写的目标分、每日可用时间、重点考点与备注，以及近 7 天错题本、薄弱考点、到期复习和完成率来生成 7 天草案。</p>
        <div class="mt-4 min-h-0 flex-1 space-y-3.5 overflow-y-auto pr-1">
          <div class="grid grid-cols-2 gap-3">
            <div>
              <label class="block text-[12px] font-medium text-ink-soft" for="plan-target">目标分（满分 150）</label>
              <input id="plan-target" v-model.number="planForm.targetScore" type="number" min="60" max="150" class="field mt-1.5 h-10 w-full text-[13px]" />
            </div>
            <div>
              <label class="block text-[12px] font-medium text-ink-soft" for="plan-minutes">每日可用时间（分钟）</label>
              <input id="plan-minutes" v-model.number="planForm.dailyMinutes" type="number" min="20" max="480" step="10" class="field mt-1.5 h-10 w-full text-[13px]" />
            </div>
          </div>
          <div>
            <p class="text-[12px] font-medium text-ink-soft">重点补漏考点（可多选，最多 6 个；按掌握度升序）</p>
            <div class="mt-1.5 flex max-h-36 flex-wrap gap-1.5 overflow-y-auto">
              <button
                v-for="kp in kpOptions"
                :key="kp.kpId"
                type="button"
                class="rounded-full border px-2.5 py-1 text-[12px]"
                :class="planForm.focusKpIds.includes(kp.kpId) ? 'border-[#2e5a8f] bg-[#eef2f8] text-[#2e5a8f]' : 'border-line bg-white text-ink-soft hover:border-[#c9c2b3]'"
                @click="toggleFocus(kp.kpId)"
              >{{ kp.kpName }}（p={{ kp.p.toFixed(2) }}）</button>
              <span v-if="!kpOptions.length" class="text-[12px] text-muted">暂无掌握度数据，可直接生成。</span>
            </div>
          </div>
          <div>
            <label class="block text-[12px] font-medium text-ink-soft" for="plan-note">我的计划要求 / 备注（AI 必须遵守）</label>
            <textarea
              id="plan-note"
              v-model="planForm.note"
              rows="3"
              maxlength="300"
              class="field mt-1.5 w-full resize-none py-2.5 text-[13px] leading-6"
              placeholder="例如：这周先把极限和导数补起来；周三晚上有课没空，当天少排一点；每科交替着学"
            ></textarea>
          </div>
        </div>
        <div class="mt-4 flex items-center justify-end gap-2 border-t border-line-2 pt-3.5">
          <button type="button" class="btn btn-ghost h-9" @click="planFormOpen = false">取消</button>
          <button type="button" class="btn btn-primary h-9" :disabled="draftBusy" @click="submitPlanForm">{{ draftBusy ? 'AI 生成中…' : 'AI 生成草案' }}</button>
        </div>
      </div>
    </div>

    <!-- AI 计划草案确认（interrupt 人工确认，确认后才写正式表） -->
    <div v-if="draftOpen && draftData" class="fixed inset-0 z-50 flex items-center justify-center bg-black/30 p-4" @click.self="draftOpen = false">
      <div class="flex max-h-[86vh] w-full max-w-[640px] flex-col rounded-2xl border border-line bg-white p-5 shadow-xl" role="dialog" aria-modal="true" aria-label="AI 计划草案">
        <div class="flex items-center justify-between">
          <h3 class="font-serif text-[17px] font-semibold">AI 计划草案 · 待确认</h3>
          <button type="button" class="text-muted hover:text-ink" aria-label="关闭" @click="draftOpen = false">
            <Icon icon="lucide:x" class="text-[16px]" aria-hidden="true" />
          </button>
        </div>
        <p class="mt-1 text-[12px] text-muted">
          草案不写正式表；确认后 study_plan.version + 1 并写入 plan_task。
          <template v-if="draftData.reason"> 调整依据：{{ draftData.reason }}</template>
        </p>
        <div class="mt-3 flex flex-wrap gap-x-4 gap-y-1 text-[12px] text-ink-soft">
          <span>共 <b class="tabular font-medium text-ink">{{ draftData.draft?.weeklyTasks?.length ?? 0 }}</b> 个任务</span>
          <span>预计总时长 <b class="tabular font-medium text-ink">{{ draftTotalMinutes }}</b> 分钟</span>
          <span>阶段：{{ (draftData.draft?.stages || []).join(' → ') || '—' }}</span>
        </div>
        <div v-if="draftBasis" class="mt-3 rounded-xl border border-line-2 bg-[#faf8f2] px-3.5 py-2.5 text-[12px] leading-relaxed text-ink-soft">
          <p class="font-medium text-ink-soft">本次生成依据（AI 按以下输入安排）</p>
          <div class="mt-1.5 flex flex-wrap gap-x-4 gap-y-1">
            <span>目标分 <b class="tabular font-medium text-ink">{{ draftBasis.targetScore }}</b></span>
            <span>每日 <b class="tabular font-medium text-ink">{{ draftBasis.dailyMinutes }}</b> 分钟</span>
            <span>近 7 天错题 <b class="tabular font-medium text-ink">{{ draftBasis.wrongTotal }}</b> 道</span>
            <span>到期复习 <b class="tabular font-medium text-ink">{{ draftBasis.dueReviews }}</b> 个</span>
            <span>近 7 天完成 <b class="tabular font-medium text-ink">{{ draftBasis.recentDone }}/{{ draftBasis.recentTotal }}</b></span>
          </div>
          <p v-if="draftBasis.wrongTop?.length" class="mt-1.5">
            错题集中考点：<span v-for="(w, i) in draftBasis.wrongTop" :key="i" class="mr-2 inline-block">{{ w.kpName }} × {{ w.count }}</span>
          </p>
          <p v-if="draftBasis.focus?.length" class="mt-1">
            指定重点：<span v-for="f in draftBasis.focus" :key="f.kpId" class="mr-2 inline-block">{{ f.kpName }}</span>
          </p>
          <p v-if="draftBasis.note" class="mt-1">我的要求：{{ draftBasis.note }}</p>
        </div>
        <div class="mt-3 min-h-0 flex-1 overflow-y-auto pr-1">
          <div v-for="day in draftDays" :key="day.date" class="mb-2.5 rounded-xl border border-line-2 px-3.5 py-2.5">
            <p class="text-[12px] font-medium text-ink-soft">{{ day.date }}</p>
            <ul class="mt-1.5 space-y-1.5">
              <li v-for="(task, idx) in day.tasks" :key="idx" class="flex items-start justify-between gap-3 text-[12.5px]">
                <span class="flex min-w-0 flex-col">
                  <span class="flex min-w-0 items-center gap-2">
                    <span class="chip" :class="task.taskType === 'REVIEW' ? 'bg-[#e7f1ee] text-teal' : task.taskType === 'VARIANT_DRILL' ? 'bg-accent/10 text-accent-ink' : 'bg-[#eef2f8] text-sky'">{{ task.taskType }}</span>
                    <span class="truncate">{{ task.kpName || `考点 #${task.kpId ?? '—'}` }}</span>
                  </span>
                  <span v-if="task.why" class="mt-0.5 text-[11px] leading-relaxed text-muted">{{ task.why }}</span>
                </span>
                <span class="tabular flex-none text-muted">{{ task.estMinutes }}′</span>
              </li>
            </ul>
          </div>
          <div v-if="draftData.draft?.roiRank?.length" class="mt-1 rounded-xl bg-[#faf8f2] px-3.5 py-2.5">
            <p class="text-[12px] font-medium text-ink-soft">提分 ROI 排序（gap 越大越优先）</p>
            <p class="mt-1 text-[12px] text-muted">
              <span v-for="(item, idx) in draftData.draft.roiRank" :key="item.kpId" class="mr-3 inline-block">#{{ idx + 1 }} 考点 {{ item.kpId }}（gap {{ item.gap }}）</span>
            </p>
          </div>
        </div>
        <div class="mt-4 flex items-center justify-end gap-2 border-t border-line-2 pt-3.5">
          <button type="button" class="btn btn-ghost h-9" @click="draftOpen = false">先不写入</button>
          <button type="button" class="btn btn-primary h-9" :disabled="confirming" @click="confirmDraft">
            {{ confirming ? '写入中…' : '确认写入计划' }}
          </button>
        </div>
      </div>
    </div>

    <!-- 版本历史 -->
    <div v-if="historyOpen" class="fixed inset-0 z-50 flex items-center justify-center bg-black/30 p-4" @click.self="historyOpen = false">
      <div class="w-full max-w-[560px] rounded-2xl border border-line bg-white p-5 shadow-xl" role="dialog" aria-modal="true" aria-label="计划版本历史">
        <div class="flex items-center justify-between">
          <h3 class="font-serif text-[17px] font-semibold">计划版本历史</h3>
          <button type="button" class="text-muted hover:text-ink" aria-label="关闭" @click="historyOpen = false">
            <Icon icon="lucide:x" class="text-[16px]" aria-hidden="true" />
          </button>
        </div>
        <p class="mt-1 text-[12px] text-muted">每次重排或确认草案后 study_plan.version + 1，保留历史版本便于对比。</p>
        <div class="mt-3 max-h-[360px] overflow-y-auto">
          <p v-if="historyLoading" class="py-8 text-center text-[12.5px] text-muted">加载中…</p>
          <p v-else-if="!historyRows.length" class="py-8 text-center text-[12.5px] text-muted">暂无历史版本：完成新手诊断或重排计划后生成。</p>
          <ul v-else class="space-y-2.5">
            <li v-for="row in historyRows" :key="row.planId" class="rounded-xl border border-line-2 px-3.5 py-3">
              <div class="flex flex-wrap items-center gap-2">
                <b class="text-[13px] font-medium">v{{ row.version }}</b>
                <span v-if="row.current" class="chip bg-ink text-white">当前</span>
                <span class="text-[11.5px] text-muted">{{ historyTime(row.createdAt) }}</span>
                <span class="ml-auto text-[11.5px] text-muted">完成 {{ row.doneCount }} / {{ row.taskCount }} 个任务</span>
              </div>
              <p class="mt-1.5 text-[12px] text-ink-soft">
                {{ String(row.startDate || '').slice(0, 10) }} → {{ String(row.endDate || '').slice(0, 10) }}
                <template v-if="row.goal?.dailyMinutes"> · 每日 {{ row.goal.dailyMinutes }} 分钟</template>
                <template v-if="row.goal?.examType"> · {{ EXAM_LABEL[row.goal.examType] || row.goal.examType }}</template>
              </p>
              <div v-if="row.taskTypes?.length" class="mt-1.5 flex flex-wrap gap-1.5">
                <span v-for="type in row.taskTypes" :key="type" class="chip bg-[#f1eee6] text-ink-soft">{{ type }}</span>
              </div>
            </li>
          </ul>
        </div>
      </div>
    </div>
  </div>
</template>
