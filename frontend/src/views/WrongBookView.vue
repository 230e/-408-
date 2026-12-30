<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Icon } from '@iconify/vue'
import { exportApi, kpApi, masteryApi, reviewApi, wrongBookApi } from '../api'
import { useAuthStore } from '../stores/auth'
import { renderLatex } from '../utils/latex'
import { toast, wip } from '../utils/toast'

const router = useRouter()
const auth = useAuthStore()

const TYPE_LABEL: Record<number, string> = { 1: '选择', 2: '填空', 3: '解答' }
const SHORT_EXAM: Record<string, string> = { NUM1: '数一', NUM2: '数二', NUM3: '数三' }
const CAUSE: Record<string, { label: string; cls: string; color: string }> = {
  CONCEPT: { label: 'CONCEPT 概念没懂', cls: 'bg-accent/10 text-accent-ink', color: '#c2402a' },
  COMPUTE: { label: 'COMPUTE 计算失误', cls: 'bg-[#fdf3e1] text-[#7a5010]', color: '#b4791a' },
  CARELESS: { label: 'CARELESS 粗心', cls: 'bg-[#eef2f8] text-sky', color: '#2e5a8f' },
  DECAYED: { label: 'DECAYED 遗忘', cls: 'bg-[#f1eee6] text-ink-soft', color: '#8b93a1' }
}

const pending = ref<any[]>([])
const cleared = ref<any[]>([])
const pendingTotal = ref(0)
const clearedTotal = ref(0)
const reviews = ref<any[]>([])
const schedule = ref<any[]>([])
const weekly = ref<any>(null)
const kpNames = ref<Map<number, string>>(new Map())
const loading = ref(true)
const tab = ref<'all' | 'review' | 'cleared'>('all')
const cause = ref('')
const exportBusy = ref(false)

async function exportWrongBookPdf() {
  if (exportBusy.value) return
  exportBusy.value = true
  try {
    const task = await exportApi.create('WRONG_BOOK_PDF')
    if (task.status === 'DONE' && task.downloadToken) {
      const filename = await exportApi.download(task)
      toast(`开始下载：${filename}（一次性令牌已消费）`)
    } else {
      toast('已创建导出任务：WRONG_BOOK_PDF · 完成后在「学情报告 · 我的导出任务」下载')
    }
  } catch (error: any) {
    toast(error?.message || '导出错题 PDF 失败')
  } finally {
    exportBusy.value = false
  }
}

const dueQuestionIds = computed(() => new Set(reviews.value.map((row) => Number(row.questionId)).filter(Boolean)))

const causeDist = computed(() => {
  const list = (weekly.value?.wrongTypeDist || []) as any[]
  const total = list.reduce((sum, row) => sum + Number(row.cnt || 0), 0)
  return list
    .map((row) => ({
      key: String(row.wrongType || 'UNKNOWN'),
      cnt: Number(row.cnt || 0),
      pct: total ? Math.round((Number(row.cnt || 0) / total) * 100) : 0,
      color: CAUSE[String(row.wrongType)]?.color || '#8b93a1',
      label: CAUSE[String(row.wrongType)]?.label || String(row.wrongType || '未归因')
    }))
    .sort((a, b) => b.cnt - a.cnt)
})

const newThisWeek = computed(() => {
  const threshold = Date.now() - 7 * 86400000
  return pending.value.filter((item) => {
    const time = new Date(String(item.lastWrongAt || '').replace(' ', 'T')).getTime()
    return time >= threshold
  }).length
})

const rows = computed(() => {
  const base = tab.value === 'cleared' ? cleared.value : pending.value
  return base.filter((item) => {
    if (tab.value === 'review' && !dueQuestionIds.value.has(Number(item.questionId))) return false
    if (cause.value && item.wrongType !== cause.value) return false
    return true
  })
})

const todayReviews = computed(() => reviews.value)
const upcoming = computed(() =>
  schedule.value
    .filter((row) => row.status === 'PENDING' && !todayReviews.value.some((item) => item.id === row.id))
    .slice(0, 3)
)

function kpName(id: number | null) {
  return (id && kpNames.value.get(Number(id))) || '未挂载考点'
}

function due(item: any) {
  return dueQuestionIds.value.has(Number(item.questionId))
}

async function markCleared(item: any) {
  try {
    await wrongBookApi.clear(item.id)
    pending.value = pending.value.filter((row) => row.id !== item.id)
    pendingTotal.value = Math.max(0, pendingTotal.value - 1)
    clearedTotal.value += 1
  } catch {
    // 失败保持原状，避免前端与后端状态不一致
  }
}

async function load() {
  loading.value = true
  try {
    const [openPage, closedPage, dueRows, allRows, report] = await Promise.all([
      wrongBookApi.list({ cleared: 0, page: 1, size: 100 }),
      wrongBookApi.list({ cleared: 1, page: 1, size: 100 }),
      reviewApi.today(),
      reviewApi.schedule(),
      masteryApi.weekly()
    ])
    pending.value = openPage?.list || []
    pendingTotal.value = Number(openPage?.total || 0)
    cleared.value = closedPage?.list || []
    clearedTotal.value = Number(closedPage?.total || 0)
    reviews.value = dueRows || []
    schedule.value = allRows || []
    weekly.value = report
  } catch {
    pending.value = []
    cleared.value = []
    reviews.value = []
    schedule.value = []
  } finally {
    loading.value = false
  }
  try {
    const tree = (await kpApi.tree(auth.examType)) || []
    const map = new Map<number, string>()
    const walk = (nodes: any[]) => {
      for (const node of nodes) {
        map.set(Number(node.id), node.name)
        if (node.children?.length) walk(node.children)
      }
    }
    walk(tree)
    kpNames.value = map
  } catch {
    kpNames.value = new Map()
  }
}

function scrollToReview() {
  document.getElementById('review')?.scrollIntoView({ block: 'center' })
}

onMounted(async () => {
  await load()
  if (location.hash === '#review') {
    scrollToReview()
  }
})
</script>

<template>
  <div class="mx-auto max-w-[1240px] px-7 py-6">
    <!-- 概览 -->
    <section class="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
      <div class="rounded-2xl border border-line bg-white p-5">
        <p class="text-[12px] text-muted">待攻克</p>
        <p class="tabular mt-1.5 font-serif text-[30px] font-semibold leading-none">{{ pendingTotal }}<span class="text-[14px] font-normal text-muted"> 题</span></p>
        <p class="mt-2 text-[12px] text-ink-soft">连续答错会累计，攻克后 14 天内不再重错</p>
      </div>
      <div class="rounded-2xl border border-line bg-white p-5">
        <p class="text-[12px] text-muted">已攻克</p>
        <p class="tabular mt-1.5 font-serif text-[30px] font-semibold leading-none text-teal">{{ clearedTotal }}<span class="text-[14px] font-normal text-muted"> 题</span></p>
        <p class="mt-2 text-[12px] text-ink-soft">软删除保留审计，重错会自动回到待攻克</p>
      </div>
      <div class="rounded-2xl border border-line bg-white p-5">
        <p class="text-[12px] text-muted">今日到期复习</p>
        <p class="tabular mt-1.5 font-serif text-[30px] font-semibold leading-none text-accent">{{ todayReviews.length }}<span class="text-[14px] font-normal text-muted"> 个考点</span></p>
        <p class="mt-2 text-[12px] text-ink-soft">第 1 / 3 / 7 / 15 天排期</p>
      </div>
      <div class="rounded-2xl border border-line bg-white p-5">
        <p class="text-[12px] text-muted">近 7 天新增错题</p>
        <p class="tabular mt-1.5 font-serif text-[30px] font-semibold leading-none">{{ newThisWeek }}<span class="text-[14px] font-normal text-muted"> 题</span></p>
        <p class="mt-2 text-[12px] text-muted">按最近 100 条错题统计</p>
      </div>
    </section>

    <div class="mt-5 grid gap-5 xl:grid-cols-[minmax(0,1fr)_306px]">
      <!-- 错题列表 -->
      <section class="min-w-0 rounded-2xl border border-line bg-white">
        <div class="flex flex-wrap items-center gap-x-4 gap-y-3 border-b border-line px-5 py-4">
          <div class="flex items-center gap-1 rounded-xl bg-[#f4f1ea] p-1" role="tablist" aria-label="错题分组">
            <button type="button" role="tab" class="h-8 rounded-lg px-3.5 text-[13px] font-medium text-ink-soft" :class="tab === 'all' ? 'bg-white text-ink shadow-sm' : ''" :aria-selected="String(tab === 'all')" @click="tab = 'all'">全部 {{ pendingTotal }}</button>
            <button type="button" role="tab" class="h-8 rounded-lg px-3.5 text-[13px] font-medium text-ink-soft" :class="tab === 'review' ? 'bg-white text-ink shadow-sm' : ''" :aria-selected="String(tab === 'review')" @click="tab = 'review'">到期复习 {{ todayReviews.length }}</button>
            <button type="button" role="tab" class="h-8 rounded-lg px-3.5 text-[13px] font-medium text-ink-soft" :class="tab === 'cleared' ? 'bg-white text-ink shadow-sm' : ''" :aria-selected="String(tab === 'cleared')" @click="tab = 'cleared'">已攻克 {{ clearedTotal }}</button>
          </div>
          <div class="ml-auto flex flex-wrap items-center gap-2">
            <label class="sr-only" for="flt-cause">按错因筛选</label>
            <select id="flt-cause" v-model="cause" class="field h-8 w-[132px] text-[12.5px]">
              <option value="">全部错因</option>
              <option value="CONCEPT">CONCEPT 概念没懂</option>
              <option value="COMPUTE">COMPUTE 计算失误</option>
              <option value="CARELESS">CARELESS 粗心</option>
              <option value="DECAYED">DECAYED 遗忘</option>
            </select>
            <button type="button" class="btn btn-ghost h-8 px-3 text-[12.5px]" :disabled="exportBusy" @click="exportWrongBookPdf">
              <Icon icon="lucide:download" class="text-[14px]" aria-hidden="true" />导出错题 PDF
            </button>
          </div>
        </div>

        <p v-if="loading" class="px-5 py-14 text-center text-[13px] text-muted">正在加载错题本…</p>
        <ul v-else class="divide-y divide-[#efebe3]">
          <li v-if="!rows.length" class="px-5 py-14 text-center text-[13px] text-muted">没有符合条件的错题，切换分组或错因试试。</li>
          <li v-for="item in rows" :key="item.id" class="px-5 py-4">
            <div class="flex flex-wrap items-center gap-2 text-[12px]">
              <span class="tabular font-medium text-ink-soft">{{ item.year }} · {{ SHORT_EXAM[auth.examType] }} · {{ item.qNo }}</span>
              <span class="chip bg-[#f1eee6] text-muted">{{ TYPE_LABEL[Number(item.qType)] || '题目' }}</span>
              <span class="chip" :class="CAUSE[item.wrongType]?.cls || 'bg-[#f1eee6] text-ink-soft'">{{ CAUSE[item.wrongType]?.label || '未归因' }}</span>
              <router-link to="/kp" class="chip bg-[#eef2f8] text-sky">{{ kpName(item.kpId) }}</router-link>
              <span v-if="due(item) && !item.cleared" class="chip bg-accent text-white">今天到期</span>
              <span v-if="item.cleared" class="chip bg-[#e7f1ee] text-teal">已攻克</span>
              <span v-else class="ml-auto text-muted">已重做 {{ item.reviewCount ?? 0 }} 次 · 最近错误 {{ String(item.lastWrongAt || '').slice(5, 10) }}</span>
            </div>
            <p class="mt-2.5 text-[14px] leading-8" v-html="renderLatex(item.stem)"></p>
            <div class="mt-2 flex flex-wrap gap-x-6 gap-y-1 text-[12.5px] text-muted">
              <span>题目来源：{{ item.sourceCode || '—' }}</span>
              <span>考点：{{ kpName(item.kpId) }}</span>
            </div>
            <div class="mt-3 flex flex-wrap gap-2">
              <button type="button" class="btn btn-primary h-8 px-3 text-[12.5px]" @click="router.push(`/question/${item.questionId}`)">
                {{ item.cleared ? '再看一遍' : '遮住答案重做' }}
              </button>
              <button type="button" class="btn btn-ghost h-8 px-3 text-[12.5px]" @click="router.push({ path: '/tutor', query: { kpId: item.kpId } })">
                <Icon icon="lucide:sparkles" class="text-[14px] text-sky" aria-hidden="true" />为什么错
              </button>
              <button type="button" class="btn btn-quiet h-8 px-2.5 text-[12.5px]" @click="wip('改归因')">改归因</button>
              <button v-if="!item.cleared" type="button" class="btn btn-quiet h-8 px-2.5 text-[12.5px]" @click="markCleared(item)">标记已攻克</button>
            </div>
          </li>
        </ul>
      </section>

      <!-- 侧栏 -->
      <aside class="min-w-0 space-y-5">
        <section class="rounded-2xl border border-line bg-white p-5">
          <h3 class="text-[14px] font-semibold">错因分布（近 7 天）</h3>
          <template v-if="causeDist.length">
            <div class="mt-3 flex h-3 overflow-hidden rounded-full">
              <span v-for="row in causeDist" :key="row.key" :style="{ width: `${row.pct}%`, background: row.color }" :title="`${row.label} ${row.pct}%`"></span>
            </div>
            <ul class="mt-3 space-y-2 text-[12.5px]">
              <li v-for="row in causeDist" :key="row.key" class="flex items-center justify-between">
                <span class="inline-flex items-center gap-2"><i class="size-2.5 rounded-full" :style="{ background: row.color }"></i>{{ row.label }}</span>
                <span class="tabular text-muted">{{ row.pct }}%</span>
              </li>
            </ul>
          </template>
          <p v-else class="mt-3 text-[12.5px] text-muted">近 7 天还没有错因记录：先刷几道题。</p>
          <p class="mt-3 text-[11.5px] leading-relaxed text-muted">错因由规则与自评产出，智能体只在此基础上提出可证伪的归因假设。</p>
        </section>

        <section id="review" class="rounded-2xl border border-line bg-white p-5">
          <h3 class="text-[14px] font-semibold">复习排期（艾宾浩斯）</h3>
          <ul class="mt-3 space-y-2.5 text-[12.5px]">
            <li class="rounded-xl bg-[#fdf5f2] p-3">
              <div class="flex items-center justify-between">
                <span class="font-medium text-accent-ink">今天到期</span>
                <span class="text-muted">{{ todayReviews.length }} 个考点</span>
              </div>
              <p v-if="!todayReviews.length" class="mt-1.5 leading-relaxed text-ink-soft">今天没有到期复习，继续刷新题即可。</p>
              <p v-else class="mt-1.5 leading-relaxed text-ink-soft">
                <template v-for="(row, index) in todayReviews" :key="row.id">
                  <span v-if="index" class="block"></span>{{ kpName(row.kpId) }}（第 {{ (row.stage ?? 0) + 1 }} 档{{ row.overdue ? ' · 已逾期' : '' }}）
                </template>
              </p>
              <button type="button" class="btn btn-primary mt-2.5 h-8 w-full text-[12.5px]" @click="wip('复习刷题')">开始复习</button>
            </li>
            <li v-for="row in upcoming" :key="row.id" class="flex items-center justify-between rounded-xl border border-line-2 px-3 py-2.5">
              <span>{{ String(row.dueAt || '').slice(5, 10) }} · {{ kpName(row.kpId) }}</span>
              <span class="text-muted">第 {{ (row.stage ?? 0) + 1 }} 档</span>
            </li>
            <li v-if="!upcoming.length && todayReviews.length" class="text-[12px] text-muted">暂无后续排期。</li>
          </ul>
        </section>

        <section class="rounded-2xl bg-ink p-5 text-white">
          <p class="text-[11.5px] tracking-[0.16em] text-white/45">导出任务 · 异步</p>
          <p class="mt-2 text-[13.5px] leading-relaxed">错题 PDF 由后台任务生成，一次性下载令牌，默认 24 小时过期。</p>
          <ul class="mt-3 space-y-1.5 text-[12px] text-white/60">
            <li>· 只导出本人数据（强制 user_id 过滤）</li>
            <li>· 日志脱敏，账号注销时一并清理</li>
          </ul>
        </section>
      </aside>
    </div>
  </div>
</template>
