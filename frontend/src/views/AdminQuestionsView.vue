<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { Icon } from '@iconify/vue'
import { adminApi, kpApi, questionApi } from '../api'
import { renderLatex } from '../utils/latex'
import { toast, wip } from '../utils/toast'

const route = useRoute()

const TYPE_LABEL: Record<number, string> = { 1: '选择', 2: '填空', 3: '解答' }
const EXAM_LABEL: Record<string, string> = { NUM1: '数学一', NUM2: '数学二', NUM3: '数学三' }
const STATUS_META: Record<string, { label: string; cls: string }> = {
  SUCCESS: { label: 'SUCCESS', cls: 'bg-[#e7f1ee] text-teal' },
  REJECTED: { label: 'REJECTED', cls: 'bg-accent/10 text-accent-ink' },
  PARTIAL: { label: 'PARTIAL', cls: 'bg-[#fdf3e1] text-[#7a5010]' },
  RUNNING: { label: 'RUNNING', cls: 'bg-[#eef2f8] text-sky' }
}

const filters = reactive({
  keyword: '',
  examType: '',
  year: '',
  qType: '',
  state: ''
})

const page = ref(1)
const pageSize = 20
const list = ref<any[]>([])
const total = ref(0)
const pages = ref(0)
const loading = ref(false)
const errorMsg = ref('')
const selected = ref<Set<number>>(new Set())
const openId = ref<number | null>(null)
const details = reactive<Record<number, any>>({})
const detailLoading = ref<number | null>(null)
const years = ref<number[]>([])
const kpMap = ref<Map<number, string>>(new Map())

let keywordTimer: number | undefined

const ticketNotice = computed(() => filters.state === 'ticket')

function statusMeta(status?: string) {
  return STATUS_META[String(status || '')] || { label: String(status || '—'), cls: 'bg-[#f1eee6] text-ink-soft' }
}

function formatTime(value: any) {
  const text = String(value || '')
  return text ? text.slice(0, 16).replace('T', ' ') : '—'
}

function kpNames(kpIds?: number[]) {
  if (!kpIds || !kpIds.length) {
    return '—'
  }
  const names = kpIds.map((id) => kpMap.value.get(Number(id))).filter(Boolean)
  return names.length ? names.slice(0, 2).join(' · ') : '—'
}

function rowChips(q: any) {
  const chips: { text: string; cls: string }[] = []
  if (Number(q.answerVersion || 1) >= 2) {
    chips.push({ text: `v${q.answerVersion} 已更正`, cls: 'bg-[#eef2f8] text-sky' })
  }
  if (q.score === null || q.score === undefined) {
    chips.push({ text: '估算', cls: 'bg-[#fdf3e1] text-[#7a5010]' })
  }
  return chips
}

async function loadList() {
  loading.value = true
  errorMsg.value = ''
  try {
    if (filters.state === 'ticket') {
      list.value = []
      total.value = 0
      pages.value = 0
      selected.value = new Set()
      return
    }
    const params: Record<string, any> = {
      page: page.value,
      size: pageSize,
      keyword: filters.keyword.trim(),
      examType: filters.examType,
      year: filters.year,
      qType: filters.qType
    }
    if (filters.state === 'est') params.scoreMissing = true
    if (filters.state === 'corrected') params.corrected = true
    const data = await questionApi.list(params)
    list.value = data?.list || []
    total.value = Number(data?.total || 0)
    pages.value = Number(data?.pages || 0)
    selected.value = new Set()
    openId.value = null
  } catch (error: any) {
    errorMsg.value = error?.message || '题库加载失败'
    list.value = []
    total.value = 0
    pages.value = 0
  } finally {
    loading.value = false
  }
}

function applyFilter() {
  page.value = 1
  loadList()
}

function onKeywordInput() {
  window.clearTimeout(keywordTimer)
  keywordTimer = window.setTimeout(applyFilter, 400)
}

function resetFilter() {
  filters.keyword = ''
  filters.examType = ''
  filters.year = ''
  filters.qType = ''
  filters.state = ''
  applyFilter()
}

function changePage(delta: number) {
  const next = page.value + delta
  if (next < 1 || (pages.value > 0 && next > pages.value)) return
  page.value = next
  loadList()
}

function toggleSelect(id: number) {
  const next = new Set(selected.value)
  if (next.has(id)) next.delete(id)
  else next.add(id)
  selected.value = next
}

function toggleAll(event: Event) {
  const checked = (event.target as HTMLInputElement).checked
  selected.value = checked ? new Set(list.value.map((q) => q.id)) : new Set()
}

async function toggleRow(id: number) {
  if (openId.value === id) {
    openId.value = null
    return
  }
  openId.value = id
  if (!details[id]) {
    detailLoading.value = id
    try {
      details[id] = await questionApi.detail(id, false)
    } catch {
      details[id] = null
    } finally {
      detailLoading.value = null
    }
  }
}

function bulk(action: string) {
  if (!selected.value.size) {
    toast('请先勾选题目')
    return
  }
  wip(action)
}

function scrollToImport() {
  document.getElementById('import')?.scrollIntoView({ block: 'start' })
}

/* ---------- 导入 ---------- */

type ImportItem = {
  name: string
  raw: any | null
  summary: { paper: string; year: string; count: string; questionCount: number } | null
  error: string
}
type ImportOutcome = {
  name: string
  ok: boolean
  accepted?: number
  rejected?: number
  batchId?: number
  paperId?: number
  softWarnings?: string[]
  eraWarning?: string
  code?: number
  message?: string
  pending?: any
}
const importItems = ref<ImportItem[]>([])
const importOutcomes = ref<ImportOutcome[]>([])
const importing = ref(false)
const validItems = computed(() => importItems.value.filter((item) => !item.error && item.raw))

const latestBatch = ref<any>(null)
const latestLog = computed(() => {
  const raw = latestBatch.value?.errorLog
  if (!raw) return null
  try {
    return typeof raw === 'string' ? JSON.parse(raw) : raw
  } catch {
    return null
  }
})

const failedRows = computed(() => {
  const log = latestLog.value
  if (!log) return [] as { row: string; code: string; error: string; action: string }[]
  const rows: { row: string; code: string; error: string; action: string }[] = []
  for (const hard of log.hard || []) {
    rows.push({ row: '—', code: '—', error: String(hard), action: '补齐后重新提交' })
  }
  let index = 0
  for (const item of log.byQuestion || []) {
    index += 1
    const missing = Array.isArray(item.missing) ? item.missing.join('、') : String(item.missing || '')
    rows.push({ row: String(index), code: String(item.sourceCode || '—'), error: `缺少必补项：${missing}`, action: '补齐后重新提交' })
  }
  return rows
})

async function onFileChange(event: Event) {
  const input = event.target as HTMLInputElement
  const files = Array.from(input.files || [])
  importItems.value = []
  importOutcomes.value = []
  if (!files.length) return
  const parsed: ImportItem[] = []
  for (const file of files) {
    const item: ImportItem = { name: file.name, raw: null, summary: null, error: '' }
    try {
      const text = await file.text()
      let data: any
      try {
        data = JSON.parse(text)
      } catch (error: any) {
        item.error = `文件不是合法 JSON：${error?.message || '解析失败'}`
        parsed.push(item)
        continue
      }
      if (!data || typeof data !== 'object' || Array.isArray(data)) {
        item.error = '题源源格式应为 JSON 对象（包含 paper / year / count / questions）'
        parsed.push(item)
        continue
      }
      item.raw = data
      const questions = Array.isArray(data.questions) ? data.questions : []
      item.summary = {
        paper: String(data.paper ?? '—'),
        year: String(data.year ?? '—'),
        count: String(data.count ?? '—'),
        questionCount: questions.length
      }
    } catch (error: any) {
      item.error = `读取文件失败：${error?.message || '未知错误'}`
    }
    parsed.push(item)
  }
  importItems.value = parsed
}

async function submitImport() {
  if (importing.value) return
  importOutcomes.value = []
  if (!importItems.value.length) {
    importOutcomes.value = [{ name: '—', ok: false, message: '请先选择题源源格式 JSON 文件（如 数学一_2024.json）；未选文件时不会创建批次。' }]
    return
  }
  const targets = validItems.value
  if (!targets.length) {
    importOutcomes.value = [{ name: '—', ok: false, message: '所选文件均解析失败，请修复后重新选择。' }]
    return
  }
  importing.value = true
  try {
    const outcomes: ImportOutcome[] = []
    for (const item of targets) {
      try {
        const data = await adminApi.importQuestions(item.name, item.raw)
        outcomes.push({
          name: item.name,
          ok: true,
          accepted: data?.accepted,
          rejected: data?.rejected,
          batchId: data?.batchId,
          paperId: data?.paperId,
          softWarnings: data?.softWarnings || [],
          eraWarning: data?.eraWarning
        })
      } catch (error: any) {
        outcomes.push({
          name: item.name,
          ok: false,
          code: error?.code,
          message: error?.message || '导入失败',
          pending: error?.data?.pending || null
        })
      }
      importOutcomes.value = [...outcomes]
    }
    const okCount = outcomes.filter((item) => item.ok).length
    const acceptedTotal = outcomes.reduce((sum, item) => sum + Number(item.accepted || 0), 0)
    const failCount = outcomes.length - okCount
    toast(`导入完成：成功 ${okCount} 个文件（共 ${acceptedTotal} 题）${failCount ? `，失败 ${failCount} 个` : ''}`)
    await refreshAfterImport()
  } finally {
    importing.value = false
  }
}

async function loadLatestBatch() {
  try {
    const data = await adminApi.batches(1, 1)
    latestBatch.value = data?.list?.[0] || null
  } catch {
    latestBatch.value = null
  }
}

async function refreshAfterImport() {
  await loadLatestBatch()
  page.value = 1
  await loadList()
}

/* ---------- 初始化 ---------- */

async function loadMeta() {
  const [paperResult, ...kpResults] = await Promise.allSettled([
    questionApi.papers(),
    kpApi.tree('NUM1'),
    kpApi.tree('NUM2'),
    kpApi.tree('NUM3')
  ])
  if (paperResult.status === 'fulfilled') {
    const yearsSet = new Set<number>()
    for (const paper of (paperResult.value as any[]) || []) {
      if (paper.year != null) yearsSet.add(Number(paper.year))
    }
    years.value = [...yearsSet].sort((a, b) => b - a)
  }
  const map = new Map<number, string>()
  const walk = (nodes: any[]) => {
    for (const node of nodes) {
      map.set(Number(node.id), node.name)
      if (node.children?.length) walk(node.children)
    }
  }
  for (const result of kpResults) {
    if (result.status === 'fulfilled' && Array.isArray(result.value)) {
      walk(result.value as any[])
    }
  }
  kpMap.value = map
}

watch(
  () => route.query.kw,
  (kw) => {
    if (typeof kw === 'string' && kw !== filters.keyword) {
      filters.keyword = kw
      applyFilter()
    }
  }
)

onMounted(async () => {
  if (typeof route.query.kw === 'string') {
    filters.keyword = route.query.kw
  }
  await Promise.all([loadMeta(), loadLatestBatch(), loadList()])
  if (route.hash === '#import') {
    window.setTimeout(scrollToImport, 80)
  }
})
</script>

<template>
  <div class="mx-auto max-w-[1240px] px-7 py-6">
    <!-- 筛选与工具栏 -->
    <section class="rounded-2xl border border-line bg-white p-5">
      <div class="flex flex-wrap items-end gap-3">
        <div class="min-w-[220px] flex-1">
          <label for="q-kw" class="mb-1.5 block text-[12px] font-medium text-ink-soft">搜索 source_code 或题干</label>
          <input id="q-kw" v-model="filters.keyword" type="search" class="field" placeholder="如 2024-num1-Q17 或 格林" @input="onKeywordInput" />
        </div>
        <div>
          <label for="q-exam" class="mb-1.5 block text-[12px] font-medium text-ink-soft">科类</label>
          <select id="q-exam" v-model="filters.examType" class="field w-[120px]" @change="applyFilter">
            <option value="">全部</option>
            <option value="NUM1">数学一</option>
            <option value="NUM2">数学二</option>
            <option value="NUM3">数学三</option>
          </select>
        </div>
        <div>
          <label for="q-year" class="mb-1.5 block text-[12px] font-medium text-ink-soft">年份</label>
          <select id="q-year" v-model="filters.year" class="field w-[110px]" @change="applyFilter">
            <option value="">全部</option>
            <option v-for="year in years" :key="year" :value="String(year)">{{ year }}</option>
          </select>
        </div>
        <div>
          <label for="q-type" class="mb-1.5 block text-[12px] font-medium text-ink-soft">题型</label>
          <select id="q-type" v-model="filters.qType" class="field w-[110px]" @change="applyFilter">
            <option value="">全部</option>
            <option value="1">选择</option>
            <option value="2">填空</option>
            <option value="3">解答 / 证明</option>
          </select>
        </div>
        <div>
          <label for="q-state" class="mb-1.5 block text-[12px] font-medium text-ink-soft">数据状态</label>
          <select id="q-state" v-model="filters.state" class="field w-[168px]" @change="applyFilter">
            <option value="">全部</option>
            <option value="est">score 为空（估算）</option>
            <option value="corrected">已更正（version ≥ 2）</option>
            <option value="ticket">有纠错工单</option>
          </select>
        </div>
        <button type="button" class="btn btn-ghost h-10" @click="resetFilter">重置</button>
      </div>

      <div class="mt-4 flex flex-wrap items-center gap-2 border-t border-line-2 pt-4">
        <span class="text-[12.5px] text-muted">已选 {{ selected.size }} 项</span>
        <button type="button" class="btn btn-ghost h-8 px-3 text-[12.5px]" @click="bulk('批量挂考点')">批量挂考点</button>
        <button type="button" class="btn btn-ghost h-8 px-3 text-[12.5px]" @click="bulk('批量下线')">批量下线</button>
        <button type="button" class="btn btn-ghost h-8 px-3 text-[12.5px]" @click="bulk('导出选中')">导出选中</button>
        <div class="ml-auto flex flex-wrap gap-2">
          <button type="button" class="btn btn-ghost h-9" @click="wip('新建题目')">
            <Icon icon="lucide:plus" class="text-[14px]" aria-hidden="true" />新建题目
          </button>
          <a href="#import" class="btn btn-primary h-9" @click.prevent="scrollToImport">
            <Icon icon="lucide:upload" class="text-[14px]" aria-hidden="true" />导入题库
          </a>
        </div>
      </div>
    </section>

    <!-- 题目表 -->
    <section class="mt-5 rounded-2xl border border-line bg-white">
      <div class="flex flex-wrap items-center justify-between gap-3 border-b border-line px-5 py-3.5">
        <p class="text-[12.5px] text-muted">
          共 {{ total.toLocaleString() }} 题 · 本页显示 {{ list.length }} 条{{ ticketNotice ? ' · 纠错工单模块未接入' : '' }}
        </p>
        <p class="text-[12px] text-muted">点击行展开题干 / 答案 / 分步解析 / 审计信息</p>
      </div>
      <div class="overflow-x-auto">
        <table class="tbl">
          <thead>
            <tr>
              <th class="w-8"><input type="checkbox" class="size-4 accent-[#c2402a]" aria-label="全选本页" @change="toggleAll" /></th>
              <th>source_code</th>
              <th>题干（摘要）</th>
              <th>题型 / 分值</th>
              <th>主考点</th>
              <th>版本</th>
              <th>状态</th>
              <th></th>
            </tr>
          </thead>
          <tbody>
            <template v-for="q in list" :key="q.id">
              <tr :data-code="q.sourceCode">
                <td><input type="checkbox" class="size-4 accent-[#c2402a]" :aria-label="`选择 ${q.sourceCode}`" :checked="selected.has(q.id)" @change="toggleSelect(q.id)" /></td>
                <td class="tabular whitespace-nowrap font-medium">
                  <button type="button" class="hover:text-sky" :aria-expanded="String(openId === q.id)" @click="toggleRow(q.id)">{{ q.sourceCode }}</button>
                </td>
                <td class="min-w-[260px] max-w-[360px]"><div class="max-w-[340px] truncate" v-html="renderLatex(q.stem)"></div></td>
                <td class="whitespace-nowrap">
                  {{ TYPE_LABEL[Number(q.qType)] || '题目' }} · {{ q.score == null ? '—' : `${q.score} 分` }}
                </td>
                <td class="whitespace-nowrap text-ink-soft">{{ kpNames(q.kpIds) }}</td>
                <td class="tabular">v{{ q.answerVersion ?? 1 }}</td>
                <td class="whitespace-nowrap">
                  <template v-if="rowChips(q).length">
                    <span v-for="chip in rowChips(q)" :key="chip.text" class="chip mr-1" :class="chip.cls">{{ chip.text }}</span>
                  </template>
                  <span v-else class="text-muted">正常</span>
                </td>
                <td class="whitespace-nowrap text-right">
                  <button type="button" class="text-[12.5px] text-sky hover:underline" :aria-expanded="String(openId === q.id)" @click="toggleRow(q.id)">
                    {{ openId === q.id ? '收起' : '展开' }}
                  </button>
                </td>
              </tr>
              <tr v-if="openId === q.id" class="bg-[#fbfaf6]">
                <td></td>
                <td colspan="7" style="padding-top: 16px; padding-bottom: 16px">
                  <p v-if="detailLoading === q.id" class="text-[12.5px] text-muted">正在加载题目详情…</p>
                  <p v-else-if="!details[q.id]" class="text-[12.5px] text-muted">题目详情加载失败。</p>
                  <div v-else class="grid gap-4 lg:grid-cols-2">
                    <div>
                      <p class="text-[12px] font-medium text-ink-soft">完整题干（LaTeX）</p>
                      <div class="math-block mt-1.5 rounded-xl bg-white px-4 py-3 text-[14px] leading-8" v-html="renderLatex(details[q.id].stem)"></div>
                      <p class="mt-3 text-[12px] font-medium text-ink-soft">答案（判分唯一真源，LLM 不得改写）</p>
                      <div class="math-block mt-1.5 rounded-xl bg-white px-4 py-3 text-[14px] leading-8" v-html="renderLatex(details[q.id].answer)"></div>
                    </div>
                    <div>
                      <p class="text-[12px] font-medium text-ink-soft">分步解析</p>
                      <p class="mt-1.5 text-[12.5px] text-ink-soft">
                        {{ (details[q.id].steps || []).length ? `${details[q.id].steps.length} 步` : '—' }}
                      </p>
                      <ol v-if="(details[q.id].steps || []).length" class="mt-2 space-y-1.5 text-[12.5px]">
                        <li v-for="step in details[q.id].steps" :key="step.seq" class="rounded-lg bg-white px-3 py-2">
                          <span class="tabular mr-1.5 font-medium">第 {{ step.seq }} 步</span>
                          <span v-if="step.action" class="text-ink-soft">{{ step.action }}</span>
                          <span v-if="step.keyExpression" class="ml-2 text-muted">keyExpression：{{ step.keyExpression }}</span>
                        </li>
                      </ol>
                      <dl class="mt-3 grid grid-cols-[92px_minmax(0,1fr)] gap-y-1.5 text-[12.5px]">
                        <dt class="text-muted">导入批次</dt><dd class="tabular">#B-{{ details[q.id].batchId ?? '—' }}</dd>
                        <dt class="text-muted">answer_version</dt><dd class="tabular">v{{ details[q.id].answerVersion ?? 1 }}</dd>
                        <dt class="text-muted">最近更正</dt><dd class="tabular">{{ formatTime(details[q.id].correctedAt) }}</dd>
                        <dt class="text-muted">更正说明</dt><dd>{{ details[q.id].correctionNote || '—' }}</dd>
                      </dl>
                      <div class="mt-3 flex flex-wrap gap-2">
                        <router-link to="/admin/corrections" class="btn btn-ghost h-8 px-3 text-[12.5px]">去更正</router-link>
                        <router-link :to="`/question/${q.id}`" class="btn btn-ghost h-8 px-3 text-[12.5px]">前台看这道题</router-link>
                        <button type="button" class="btn btn-quiet h-8 px-2.5 text-[12.5px]" @click="wip('下线该题')">下线该题</button>
                      </div>
                    </div>
                  </div>
                </td>
              </tr>
            </template>
            <tr v-if="!list.length">
              <td colspan="8" class="py-12 text-center text-[13px] text-muted">
                {{ loading ? '正在加载题库…' : errorMsg ? `题库加载失败：${errorMsg}` : ticketNotice ? '纠错工单模块尚未接入：暂无工单题目。' : '没有符合条件的题目，调整筛选或重置条件。' }}
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <div class="flex flex-wrap items-center justify-between gap-3 border-t border-line px-5 py-3.5 text-[12.5px]">
        <span class="text-muted">第 {{ page }} / {{ Math.max(pages, 1) }} 页 · 每页 {{ pageSize }} 条</span>
        <div class="flex gap-2">
          <button type="button" class="btn btn-ghost h-8 px-3 text-[12.5px]" :disabled="page <= 1" @click="changePage(-1)">上一页</button>
          <button type="button" class="btn btn-ghost h-8 px-3 text-[12.5px]" :disabled="pages === 0 || page >= pages" @click="changePage(1)">下一页</button>
        </div>
      </div>
    </section>

    <!-- 导入 -->
    <section id="import" class="mt-5 grid gap-5 xl:grid-cols-[minmax(0,0.85fr)_minmax(0,1.15fr)]">
      <div class="rounded-2xl border border-line bg-white p-5">
        <h3 class="text-[15px] font-semibold">导入题库</h3>
        <p class="mt-1 text-[12.5px] leading-relaxed text-ink-soft">
          题源源格式 JSON（单年份 + 单科类，如 数学一_2024.json），支持一次选择多个文件依次导入；必填
          <code class="rounded bg-[#f1eee6] px-1.5 py-0.5">paper / year / count / questions[]</code>；每题必填
          <code class="rounded bg-[#f1eee6] px-1.5 py-0.5">index / type / stem / answer / analysis / analysisSource / kpPaths</code>，解答题还需
          <code class="rounded bg-[#f1eee6] px-1.5 py-0.5">analysisSteps[].keyExpression</code>。
        </p>
        <form class="mt-4 space-y-3" @submit.prevent="submitImport">
          <div>
            <label for="imp-file" class="mb-1.5 block text-[12px] font-medium text-ink-soft">选择文件（可多选，一次导入多套卷）</label>
            <input
              id="imp-file"
              type="file"
              accept=".json,application/json"
              multiple
              class="field h-auto py-2 text-[12.5px] file:mr-3 file:rounded-md file:border-0 file:bg-[#f1eee6] file:px-3 file:py-1.5 file:text-[12px] file:text-ink-soft"
              @change="onFileChange"
            />
          </div>
          <ul v-if="importItems.length" class="space-y-1.5">
            <li v-for="item in importItems" :key="item.name" class="flex flex-wrap items-center gap-2 text-[12px]">
              <span class="font-medium text-ink-soft">{{ item.name }}</span>
              <span v-if="item.summary" class="chip bg-[#eef2f8] text-sky">
                {{ item.summary.paper }} · {{ item.summary.year }} · {{ item.summary.questionCount }} 题（count={{ item.summary.count }}）
              </span>
              <span v-else-if="item.error" class="text-accent-ink">{{ item.error }}</span>
            </li>
          </ul>
          <div class="flex flex-wrap items-center gap-2">
            <span v-if="!importItems.length" class="text-[12px] text-muted">选择文件后自动解析 paper / year / count，可一次选择多个</span>
            <span v-else class="text-[12px] text-muted">
              已选 {{ importItems.length }} 个文件，可导入 {{ validItems.length }} 个
            </span>
            <button type="submit" class="btn btn-primary ml-auto h-10 px-4" :disabled="importing || !importItems.length">
              {{ importing ? '正在校验导入…' : validItems.length > 1 ? `校验并导入（${validItems.length} 个文件）` : '校验并导入' }}
            </button>
          </div>

          <div v-if="importOutcomes.length" class="space-y-2">
            <div
              v-for="out in importOutcomes"
              :key="out.name"
              class="rounded-lg px-3 py-2.5 text-[12.5px] leading-relaxed"
              :class="out.ok ? 'bg-[#e7f1ee] text-teal' : 'bg-accent/10 text-accent-ink'"
              :role="out.ok ? 'status' : 'alert'"
            >
              <template v-if="out.ok">
                <b class="font-medium">{{ out.name }}</b>：接收 {{ out.accepted ?? 0 }} 题，拒绝 {{ out.rejected ?? 0 }} 题，
                批次 <code class="rounded bg-white px-1 py-0.5">#B-{{ out.batchId }}</code>，试卷组 #{{ out.paperId }}。
                <span v-if="(out.softWarnings || []).length" class="mt-1 block text-ink-soft">软警告：{{ (out.softWarnings || []).join('；') }}</span>
                <span v-if="out.eraWarning" class="mt-1 block text-[#7a5010]">{{ out.eraWarning }}</span>
              </template>
              <template v-else>
                <p class="font-medium">{{ out.name }}：{{ out.message }}<span v-if="out.code" class="ml-1 text-[11.5px]">（code {{ out.code }}）</span></p>
                <template v-if="out.pending">
                  <p v-if="(out.pending.hard || []).length" class="mt-1.5">全局必补项：{{ out.pending.hard.join('；') }}</p>
                  <p v-if="(out.pending.soft || []).length" class="mt-1.5">软警告：{{ out.pending.soft.join('；') }}</p>
                  <ul v-if="(out.pending.byQuestion || []).length" class="mt-1.5 space-y-1">
                    <li v-for="item in out.pending.byQuestion" :key="item.sourceCode">
                      · {{ item.sourceCode }}：缺少 {{ (item.missing || []).join('、') }}
                    </li>
                  </ul>
                  <p v-if="out.pending.eraWarning" class="mt-1.5">{{ out.pending.eraWarning }}</p>
                </template>
              </template>
            </div>
          </div>
        </form>
        <p class="mt-3 text-[11.5px] leading-relaxed text-muted">
          每个文件单独新建 import_batch 并记录操作者（审计），逐个校验导入；某个文件硬阻塞项缺失只影响该文件，不阻塞其他文件。成功导入后题号墙、刷题判分与掌握度即可使用。
        </p>
      </div>

      <div class="rounded-2xl border border-line bg-white">
        <div class="flex flex-wrap items-center justify-between gap-3 px-5 py-4">
          <div>
            <h3 class="text-[15px] font-semibold">
              {{ latestBatch ? `批次 #B-${latestBatch.id} 失败行` : '最近导入批次失败行' }}
            </h3>
            <p class="mt-0.5 text-[12px] text-muted">
              <template v-if="latestBatch">
                {{ latestBatch.fileName }} · 操作者：用户 #{{ latestBatch.operatorId }} · {{ latestBatch.total ?? 0 }} 行 ·
                <span class="chip" :class="statusMeta(latestBatch.status).cls">{{ statusMeta(latestBatch.status).label }}</span>
              </template>
              <template v-else>暂无导入批次</template>
            </p>
          </div>
          <button type="button" class="btn btn-ghost h-8 px-3 text-[12.5px]" @click="wip('修复后重跑批次')">修复后重跑批次</button>
        </div>
        <div class="overflow-x-auto">
          <table class="tbl">
            <thead><tr><th>行号</th><th>source_code</th><th>错误</th><th>处理</th></tr></thead>
            <tbody>
              <tr v-for="(row, index) in failedRows" :key="index">
                <td class="tabular">{{ row.row }}</td>
                <td class="tabular">{{ row.code }}</td>
                <td class="text-accent-ink">{{ row.error }}</td>
                <td class="text-ink-soft">{{ row.action }}</td>
              </tr>
              <tr v-if="!failedRows.length">
                <td colspan="4" class="py-8 text-center text-[12.5px] text-muted">
                  {{ latestBatch ? '该批次没有失败行。' : '导入题源后，失败行与必补项会显示在这里。' }}
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-if="latestBatch && (latestLog?.soft || []).length" class="border-t border-line-2 px-5 py-3 text-[11.5px] leading-relaxed text-muted">
          软警告：{{ (latestLog?.soft || []).join('；') }}
        </p>
        <p v-if="latestBatch && latestLog?.eraWarning" class="border-t border-line-2 px-5 py-3 text-[11.5px] leading-relaxed text-[#7a5010]">
          {{ latestLog.eraWarning }}
        </p>
        <p class="border-t border-line-2 px-5 py-3 text-[11.5px] leading-relaxed text-muted">失败行不会入库；成功行已写入。修复后重新选择文件导入，已存在的 source_code 会被唯一键校验拦截。</p>
      </div>
    </section>
  </div>
</template>
