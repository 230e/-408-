<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Icon } from '@iconify/vue'
import { kpApi, masteryApi, planApi, questionApi } from '../api'
import { useAuthStore } from '../stores/auth'
import { renderLatex } from '../utils/latex'
import { toast, wip } from '../utils/toast'

const router = useRouter()
const auth = useAuthStore()

const EXAM_LABEL: Record<string, string> = { NUM1: '数学一', NUM2: '数学二', NUM3: '数学三' }
const TYPE_LABEL: Record<number, string> = { 1: '选择题', 2: '填空题', 3: '解答题' }
const TASK_CHIP: Record<string, string> = {
  KP_STUDY: 'bg-accent/10 text-accent-ink',
  VARIANT_DRILL: 'bg-[#fdf3e1] text-[#7a5010]',
  REVIEW: 'bg-[#e7f1ee] text-teal',
  DAILY: 'bg-[#f1eee6] text-ink-soft'
}
const TASK_DESC: Record<string, string> = {
  KP_STUDY: '按考点完成学习：先看母题模板与公式卡，再做配套真题；做完排入第 1 / 3 / 7 天复习。',
  VARIANT_DRILL: '针对昨日卡点做同模板变式，只练一个动作。',
  REVIEW: '艾宾浩斯复习点。只做错过的题，答对即进入下一阶段。',
  DAILY: '每日一题保持手感。'
}
const TASK_TYPE_LABEL: Record<string, string> = {
  KP_STUDY: '考点学习',
  VARIANT_DRILL: '变式训练',
  REVIEW: '复习巩固',
  DAILY: '每日一题',
  MOCK: '整卷模考'
}

const loading = ref(true)
const tasks = ref<any[]>([])
const weekly = ref<any>(null)
const masteryList = ref<any[]>([])
const totalKp = ref(0)
const paper = ref<any>(null)
const grid = ref<any>(null)
const hideDone = ref(false)
const togglingId = ref<number | null>(null)

const examLabel = computed(() => EXAM_LABEL[auth.examType] || '数学一')
const todayText = computed(() => {
  const d = new Date()
  const week = ['日', '一', '二', '三', '四', '五', '六'][d.getDay()]
  const mm = String(d.getMonth() + 1).padStart(2, '0')
  const dd = String(d.getDate()).padStart(2, '0')
  return `${d.getFullYear()}-${mm}-${dd} 周${week}`
})
const dayIndex = computed<number | null>(() => {
  const created = auth.profile?.createdAt
  if (!created) return null
  const start = new Date(created)
  if (Number.isNaN(start.getTime())) return null
  return Math.max(1, Math.floor((Date.now() - start.getTime()) / 86400000) + 1)
})
const greeting = computed(() => {
  const h = new Date().getHours()
  if (h < 6) return '夜深了'
  if (h < 12) return '早上好'
  if (h < 18) return '下午好'
  return '晚上好'
})

const doneTasks = computed(() => tasks.value.filter((task) => task.status === 'DONE'))
const pendingTasks = computed(() => tasks.value.filter((task) => task.status !== 'DONE'))
const visibleTasks = computed(() => (hideDone.value ? pendingTasks.value : tasks.value))
const doneCount = computed(() => doneTasks.value.length)
const heroPercent = computed(() => (tasks.value.length ? Math.round((doneCount.value / tasks.value.length) * 100) : 0))
const doneMinutes = computed(() => doneTasks.value.reduce((sum, task) => sum + Number(task.estMinutes || 0), 0))
const remainMinutes = computed(() => pendingTasks.value.reduce((sum, task) => sum + Number(task.estMinutes || 0), 0))
const streakText = computed(() => {
  const v = weekly.value?.streakDays
  return v == null ? '—' : `${v} 天`
})

const headline = computed(() => {
  if (loading.value) return `${greeting.value}，${auth.nickname}。`
  if (!tasks.value.length) return `${greeting.value}，${auth.nickname}。今天还没有排任务。`
  if (!pendingTasks.value.length) return `${greeting.value}，${auth.nickname}。今天的任务已全部完成。`
  return `${greeting.value}，${auth.nickname}。今天只差 ${pendingTasks.value.length} 个任务。`
})
const heroSub = computed(() => {
  const first = pendingTasks.value[0]
  if (first) {
    const minutes = first.estMinutes ? `（约 ${first.estMinutes} 分钟）` : ''
    return `先做「${first.kpName || '今日任务'}」${minutes}，完成后自动写回计划。计划由掌握度与考频排序，逐条附推荐理由。`
  }
  if (tasks.value.length) {
    return '今日任务已全部完成：去错题本按「今天到期」复习，或到学情报告看提分 ROI 排序。'
  }
  return '今日暂无计划任务：完成新手诊断后，系统会按考纲生成学习计划。'
})

const paperCells = computed<any[]>(() => grid.value?.cells || [])
const paperDone = computed(() => paperCells.value.filter((cell) => cell.attempted).length)
const paperTotal = computed(() => paperCells.value.length)
const nextCell = computed<any | null>(() => {
  const list = paperCells.value
  return list.find((cell) => cell.attempted && cell.correct == null) || list.find((cell) => !cell.attempted) || null
})

const continueTarget = computed(() => {
  const task = pendingTasks.value.find((item) => Array.isArray(item.questionIds) && item.questionIds.length)
  if (task) {
    return { label: `继续刷题：${task.kpName || '今日任务'}`, to: `/question/${task.questionIds[0]}?entry=PLAN&taskId=${task.taskId}` }
  }
  if (nextCell.value && paper.value) {
    return { label: `继续刷题：${paper.value.year}·${examLabel.value} Q${nextCell.value.qNo}`, to: `/question/${nextCell.value.questionId}` }
  }
  return { label: '去题号墙选题', to: '/practice' }
})
const continueBtnText = computed(() => {
  if (!paperCells.value.length) return '题号墙暂无题目'
  if (!nextCell.value) return '本卷已全部作答 · 查看题号墙'
  const type = TYPE_LABEL[Number(nextCell.value.qType)] || '题目'
  return `继续第 ${nextCell.value.qNo} 题（${type}）`
})

const avgPText = computed(() => {
  const v = weekly.value?.masteryAvg
  return v == null ? '—' : Number(v).toFixed(2)
})
const weekAttempts = computed(() => weekly.value?.attemptCount ?? 0)
const correctRateText = computed(() => {
  const v = weekly.value?.correctRate
  return v == null ? '—' : `${Math.round(Number(v) * 100)}%`
})
const weakTop3 = computed<any[]>(() => (weekly.value?.weakTop5 || []).slice(0, 3))

const formulaHtml = renderLatex('\\[ e^{x}=1+x+\\frac{x^{2}}{2!}+\\frac{x^{3}}{3!}+o(x^{3}) \\]')
const formulaNote = renderLatex('适用范围：\\(x\\to 0\\)，用于 \\(\\frac{0}{0}\\) 型与等价无穷小的替换依据。')

function isDone(task: any) {
  return task.status === 'DONE'
}
function taskChip(task: any) {
  return TASK_CHIP[task.taskType] || 'bg-[#f1eee6] text-ink-soft'
}
function taskTypeLabel(task: any) {
  return TASK_TYPE_LABEL[task.taskType] || '学习任务'
}
function taskTitle(task: any) {
  const name = task.kpName || '考点任务'
  switch (task.taskType) {
    case 'VARIANT_DRILL':
      return `${name} · 变式训练`
    case 'REVIEW':
      return `抗遗忘复习：${name}`
    case 'DAILY':
      return `每日一题：${name}`
    default:
      return `${name} · 考点学习`
  }
}
function taskDesc(task: any) {
  return TASK_DESC[task.taskType] || TASK_DESC.KP_STUDY
}
function taskStart(task: any) {
  const ids = task.questionIds
  return Array.isArray(ids) && ids.length ? `/question/${ids[0]}?entry=PLAN&taskId=${task.taskId}` : '/kp'
}
function timeText(value: any) {
  return String(value || '').slice(11, 16)
}
function pText(kpId: any) {
  const row = masteryList.value.find((item) => Number(item.kpId) === Number(kpId))
  return row && row.p != null ? `掌握度 ${Math.round(Number(row.p) * 100)}%` : '暂无记录'
}
function barBg(p: number) {
  if (p < 0.3) return 'linear-gradient(90deg,#c2402a,#d9563d)'
  if (p < 0.5) return 'linear-gradient(90deg,#c2402a,#d98a3d)'
  return 'linear-gradient(90deg,#b4791a,#d9a53d)'
}
function cellState(cell: any) {
  if (!cell.attempted) return 'none'
  if (cell.correct === true) return 'right'
  if (cell.correct === false) return 'wrong'
  return 'doing'
}

async function toggleTask(task: any) {
  if (togglingId.value) return
  togglingId.value = task.taskId
  const next = isDone(task) ? 'PENDING' : 'DONE'
  try {
    const data = await planApi.updateToday([{ taskId: task.taskId, status: next }])
    tasks.value = data?.tasks || []
    toast(next === 'DONE' ? '任务已完成，已写回计划' : '已恢复为待完成')
  } catch (error: any) {
    toast(error?.message || '更新计划失败')
  } finally {
    togglingId.value = null
  }
}

function goContinue() {
  if (!paperCells.value.length || !nextCell.value) {
    router.push('/practice')
    return
  }
  router.push(`/question/${nextCell.value.questionId}`)
}

function countLeaves(tree: any[]): number {
  let count = 0
  for (const node of tree || []) {
    if (Number(node.level) === 3) count += 1
    if (node.children?.length) count += countLeaves(node.children)
  }
  return count
}

async function load() {
  loading.value = true
  const [planRes, weeklyRes, masteryRes, papersRes, treeRes] = await Promise.allSettled([
    planApi.today(),
    masteryApi.weekly(),
    masteryApi.kps(),
    questionApi.papers(auth.examType),
    kpApi.tree(auth.examType)
  ])
  tasks.value = planRes.status === 'fulfilled' ? planRes.value?.tasks || [] : []
  weekly.value = weeklyRes.status === 'fulfilled' ? weeklyRes.value : null
  masteryList.value = masteryRes.status === 'fulfilled' ? masteryRes.value || [] : []
  totalKp.value = treeRes.status === 'fulfilled' ? countLeaves(treeRes.value || []) : 0

  const papers = papersRes.status === 'fulfilled' ? papersRes.value || [] : []
  if (papers.length) {
    paper.value = papers[0]
    try {
      grid.value = await questionApi.grid(paper.value.id)
    } catch {
      grid.value = null
    }
  } else {
    paper.value = null
    grid.value = null
  }
  loading.value = false
}

onMounted(load)
</script>

<template>
  <div class="mx-auto max-w-[1240px] px-7 py-6">
    <!-- 问候 + 今日进度 -->
    <section class="ink-panel relative overflow-hidden rounded-2xl px-7 py-6 text-white">
      <div class="flex flex-wrap items-end justify-between gap-6">
        <div class="min-w-0">
          <p class="text-[11.5px] tracking-[0.2em] text-white/50">
            {{ dayIndex ? `备考第 ${dayIndex} 天` : '备考中' }} · {{ todayText }}
          </p>
          <h2 class="mt-2 font-serif text-[27px] font-semibold leading-tight">{{ headline }}</h2>
          <p class="mt-2 max-w-[560px] text-[13.5px] leading-relaxed text-white/65">{{ heroSub }}</p>
          <div class="mt-5 flex flex-wrap gap-3">
            <router-link :to="continueTarget.to" class="btn btn-primary h-10 px-5">{{ continueTarget.label }}</router-link>
            <router-link to="/plan" class="btn h-10 border-white/20 bg-white/10 px-5 text-white hover:bg-white/15">查看今日计划</router-link>
          </div>
        </div>
        <div class="w-full max-w-[300px] rounded-xl border border-white/12 bg-white/[0.06] p-4">
          <div class="flex items-baseline justify-between text-[12px] text-white/60">
            <span>今日任务完成</span>
            <span><b class="tabular text-[22px] font-semibold text-white">{{ doneCount }}</b> / {{ tasks.length }}</span>
          </div>
          <div class="mt-3 h-1.5 overflow-hidden rounded-full bg-white/15">
            <span class="block h-full rounded-full bg-[#ef876f] transition-all duration-300" :style="{ width: heroPercent + '%' }"></span>
          </div>
          <dl class="mt-4 grid grid-cols-3 gap-2 text-[11.5px] text-white/55">
            <div><dt>已完成时长</dt><dd class="tabular mt-1 text-[15px] font-semibold text-white">{{ doneMinutes }} 分</dd></div>
            <div><dt>剩余预估</dt><dd class="tabular mt-1 text-[15px] font-semibold text-white">{{ remainMinutes }} 分</dd></div>
            <div><dt>连续打卡</dt><dd class="tabular mt-1 text-[15px] font-semibold text-white">{{ streakText }}</dd></div>
          </dl>
        </div>
      </div>
    </section>

    <div class="mt-6 grid gap-5 xl:grid-cols-[minmax(0,1.62fr)_minmax(0,1fr)]">
      <!-- 今日任务 -->
      <section class="min-w-0" aria-labelledby="tasks-title">
        <div class="flex items-end justify-between">
          <div>
            <h3 id="tasks-title" class="font-serif text-[19px] font-semibold">今日任务</h3>
            <p class="mt-1 text-[12.5px] text-muted">按「考频 × (1 − p) × 提分边际」排序，完成任务即写回计划。</p>
          </div>
          <label class="inline-flex cursor-pointer items-center gap-2 text-[12.5px] text-ink-soft">
            <input v-model="hideDone" type="checkbox" class="size-4 accent-[#c2402a]">隐藏已完成
          </label>
        </div>

        <p v-if="loading" class="mt-3 rounded-2xl border border-line bg-white p-5 text-[13px] text-muted">正在加载今日任务…</p>

        <ul v-else-if="visibleTasks.length" class="mt-3 space-y-3">
          <li
            v-for="task in visibleTasks"
            :key="task.taskId"
            class="task rounded-2xl border border-line p-4"
            :class="isDone(task) ? 'bg-[#fbfaf6]' : 'bg-white'"
            :data-done="isDone(task) ? 'true' : 'false'"
          >
            <div class="flex items-start gap-3">
              <button
                type="button"
                class="task-check mt-0.5 grid size-5 flex-none place-items-center rounded-md"
                :class="isDone(task) ? 'border border-teal bg-teal text-white' : 'border border-[#cfc8b9] bg-white text-transparent hover:border-teal'"
                :aria-label="isDone(task) ? `取消完成：${taskTitle(task)}` : `完成任务：${taskTitle(task)}`"
                :aria-pressed="String(isDone(task))"
                :disabled="togglingId === task.taskId"
                @click="toggleTask(task)"
              >
                <Icon icon="lucide:check" class="text-[13px]" aria-hidden="true" />
              </button>
              <div class="min-w-0 flex-1">
                <div class="flex flex-wrap items-center gap-2">
                  <span class="chip" :class="isDone(task) ? 'bg-[#f1eee6] text-muted' : taskChip(task)">{{ taskTypeLabel(task) }}</span>
                  <span class="chip" :class="isDone(task) ? 'bg-[#f1eee6] text-muted' : 'bg-[#f1eee6] text-ink-soft'">{{ task.estMinutes || 25 }} 分钟</span>
                  <span v-if="!isDone(task)" class="chip bg-[#eef2f8] text-sky">待完成</span>
                  <router-link v-if="!isDone(task)" to="/kp" class="ml-auto text-[12.5px] text-sky hover:underline">
                    考点：{{ task.kpName || '查看图谱' }}
                  </router-link>
                  <span v-else class="ml-auto text-[12px] text-teal">
                    已完成{{ task.finishAt ? ` · ${timeText(task.finishAt)}` : '' }}
                  </span>
                </div>
                <p class="mt-2 text-[14.5px] font-medium" :class="isDone(task) ? 'text-muted line-through' : ''">{{ taskTitle(task) }}</p>
                <p class="mt-1 text-[12.5px] leading-relaxed text-ink-soft">{{ taskDesc(task) }}</p>
                <p v-if="task.why" class="mt-1 text-[12px] leading-relaxed text-sky">安排依据：{{ task.why }}</p>
                <details class="group mt-2 rounded-lg bg-[#faf8f2] px-3 py-2 text-[12px] text-ink-soft">
                  <summary class="cursor-pointer select-none font-medium text-ink-soft">为什么推这个任务？</summary>
                  <ul class="mt-2 grid gap-1.5 sm:grid-cols-2">
                    <li>掌握度 <b class="tabular text-ink">{{ pText(task.kpId) }}</b></li>
                    <li>预计时长 <b class="tabular text-ink">{{ task.estMinutes || '—' }} 分钟</b></li>
                    <li>任务类型 <b class="text-ink">{{ taskTypeLabel(task) }}</b></li>
                    <li>配套真题 <b class="tabular text-ink">{{ (task.questionIds || []).length }} 道</b></li>
                  </ul>
                  <p class="mt-2">计划日期：{{ task.taskDate }}</p>
                </details>
                <div v-if="!isDone(task)" class="mt-3 flex flex-wrap gap-2">
                  <router-link :to="taskStart(task)" class="btn btn-primary h-8 px-3 text-[12.5px]">开始任务</router-link>
                  <button type="button" class="btn btn-ghost h-8 px-3 text-[12.5px]" @click="router.push({ path: '/tutor', query: { kpId: task.kpId } })">问智能体</button>
                  <button v-if="task.taskType === 'KP_STUDY'" type="button" class="btn btn-quiet h-8 px-3 text-[12.5px]" @click="wip('推到明天')">推到明天</button>
                </div>
              </div>
            </div>
          </li>
        </ul>

        <div v-else class="mt-3 rounded-2xl border border-dashed border-[#d6cfbf] bg-white/60 px-4 py-4 text-[12.5px] leading-relaxed text-muted">
          今日暂无计划任务：完成新手诊断后，系统会按考纲生成 7 天计划。
          <router-link to="/diagnostic" class="text-sky hover:underline">去完成新手诊断</router-link>
        </div>

        <div class="mt-3 rounded-2xl border border-dashed border-[#d6cfbf] bg-white/60 px-4 py-3 text-[12.5px] leading-relaxed text-muted">
          近 3 日完成率偏低时，智能体会给出<b class="font-medium text-ink-soft">重排草案</b>（不自动改计划）：
          <router-link to="/plan#adjust" class="text-sky hover:underline">查看草案并确认</router-link>。
        </div>
      </section>

      <!-- 右栏 -->
      <aside class="min-w-0 space-y-5" aria-label="学情与快捷入口">
        <!-- 继续刷题 -->
        <section class="rounded-2xl border border-line bg-white p-5">
          <div class="flex items-center justify-between">
            <h3 class="text-[14px] font-semibold">继续刷题</h3>
            <router-link to="/practice" class="text-[12.5px] text-sky hover:underline">全部试卷</router-link>
          </div>
          <p class="mt-1 text-[12.5px] text-muted">
            {{ paper ? `${paper.year} · ${examLabel} · 已做 ${paperDone} / ${paperTotal} 题` : '试卷正在整理中，敬请期待' }}
          </p>
          <div v-if="paperCells.length" class="mt-3 grid grid-cols-11 gap-1.5" aria-label="题号墙缩略">
            <span v-for="cell in paperCells" :key="cell.questionId" class="qcell qwall-compact" :data-state="cellState(cell)">
              <span class="qno">{{ cell.qNo }}</span>
            </span>
          </div>
          <div class="mt-3 flex flex-wrap gap-x-4 gap-y-1 text-[11.5px] text-muted">
            <span class="inline-flex items-center gap-1.5"><i class="size-2.5 rounded-sm bg-[#e7f1ee] ring-1 ring-[#bcd9d2]"></i>做对</span>
            <span class="inline-flex items-center gap-1.5"><i class="size-2.5 rounded-sm bg-[#fbe9e4] ring-1 ring-[#eec4b8]"></i>做错</span>
            <span class="inline-flex items-center gap-1.5"><i class="size-2.5 rounded-sm bg-white ring-1 ring-line"></i>未做</span>
            <span class="inline-flex items-center gap-1.5"><i class="size-2.5 rounded-sm bg-white ring-1 ring-sky"></i>进行中</span>
          </div>
          <button type="button" class="btn btn-primary mt-4 h-9 w-full" @click="goContinue">{{ continueBtnText }}</button>
        </section>

        <!-- 学情快照 -->
        <section class="rounded-2xl border border-line bg-white p-5">
          <div class="flex items-center justify-between">
            <h3 class="text-[14px] font-semibold">学情快照</h3>
            <router-link to="/report" class="text-[12.5px] text-sky hover:underline">完整报告</router-link>
          </div>
          <div class="mt-4 grid grid-cols-2 gap-3">
            <div class="rounded-xl bg-[#f7f4ec] p-3">
              <p class="text-[11.5px] text-muted">平均掌握度</p>
              <p class="tabular mt-1 text-[22px] font-semibold leading-none">{{ avgPText }}</p>
              <p class="mt-1.5 text-[11.5px] text-teal">按当前科类大纲</p>
            </div>
            <div class="rounded-xl bg-[#f7f4ec] p-3">
              <p class="text-[11.5px] text-muted">本周有效刷题</p>
              <p class="tabular mt-1 text-[22px] font-semibold leading-none">{{ weekAttempts }}</p>
              <p class="mt-1.5 text-[11.5px] text-teal">二刷不计入</p>
            </div>
            <div class="rounded-xl bg-[#f7f4ec] p-3">
              <p class="text-[11.5px] text-muted">近 7 天正确率</p>
              <p class="tabular mt-1 text-[22px] font-semibold leading-none">{{ correctRateText }}</p>
              <p class="mt-1.5 text-[11.5px] text-teal">本周区间统计</p>
            </div>
            <div class="rounded-xl bg-[#f7f4ec] p-3">
              <p class="text-[11.5px] text-muted">已练习考点</p>
              <p class="tabular mt-1 text-[22px] font-semibold leading-none">
                {{ masteryList.length }}<span class="text-[13px] font-normal text-muted"> / {{ totalKp || '—' }}</span>
              </p>
              <p class="mt-1.5 text-[11.5px] text-muted">按{{ examLabel }}大纲过滤</p>
            </div>
          </div>
          <div class="hairline mt-4 pt-4">
            <p class="text-[12.5px] font-medium">薄弱考点 Top 3</p>
            <ul v-if="weakTop3.length" class="mt-3 space-y-3">
              <li v-for="kp in weakTop3" :key="kp.kpId">
                <div class="flex items-baseline justify-between text-[12.5px]">
                  <span>{{ kp.kpName }}</span>
                  <span class="tabular text-muted">{{ Math.round(Number(kp.p) * 100) }}%</span>
                </div>
                <div class="mbar mt-1.5">
                  <span :style="{ width: `${Math.round(Number(kp.p) * 100)}%`, background: barBg(Number(kp.p)) }"></span>
                </div>
              </li>
            </ul>
            <p v-else class="mt-2 text-[12.5px] text-muted">暂无薄弱考点记录：做几道题后这里会出现需要优先补弱的考点。</p>
            <router-link to="/report" class="btn btn-ghost mt-4 h-8 w-full text-[12.5px]">看提分 ROI 排序</router-link>
          </div>
        </section>

        <!-- 公式速查 -->
        <section class="rounded-2xl border border-line bg-white p-5">
          <div class="flex items-center justify-between">
            <h3 class="text-[14px] font-semibold">公式速查 · 今日卡片</h3>
            <router-link to="/formulas" class="text-[12.5px] text-sky hover:underline">全部公式卡</router-link>
          </div>
          <p class="mt-3 text-[13px] font-medium">带佩亚诺余项的泰勒展开</p>
          <div class="math-block mt-2 rounded-xl bg-[#faf8f2] px-4 py-3 text-[14px] leading-8" v-html="formulaHtml"></div>
          <p class="mt-2 text-[12px] leading-relaxed text-ink-soft" v-html="formulaNote"></p>
          <router-link to="/formulas" class="btn btn-ghost mt-3 h-8 w-full text-[12.5px]">查看卡片的关联真题</router-link>
        </section>
      </aside>
    </div>
  </div>
</template>
