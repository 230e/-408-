<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Icon } from '@iconify/vue'
import { kpApi, questionApi, wrongBookApi } from '../api'
import { useAuthStore } from '../stores/auth'
import { renderLatex } from '../utils/latex'
import { toast, wip } from '../utils/toast'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const EXAM_LABEL: Record<string, string> = { NUM1: '数学一', NUM2: '数学二', NUM3: '数学三' }
const SECTION_TYPE: Record<number, string> = { 1: '选择', 2: '填空', 3: '解答' }
const SECTION_NAME: Record<number, string> = { 1: '选择题', 2: '填空题', 3: '解答题' }
const SECTION_CN = ['一', '二', '三']
// 2007 年（含）起卷面顺序为 选择题 → 填空题 → 解答题；2007 年之前为 填空题 → 选择题 → 解答题
const SECTION_ORDER_DEFAULT = [1, 2, 3]
const SECTION_ORDER_BEFORE_2007 = [2, 1, 3]
const WRONG_LABEL: Record<string, string> = {
  CONCEPT: '概念没懂',
  COMPUTE: '计算失误',
  CARELESS: '粗心',
  DECAYED: '遗忘'
}

const papers = ref<any[]>([])
const grid = ref<any | null>(null)
const wrongItems = ref<any[]>([])
const loading = ref(true)
const errorMsg = ref('')
const showNo = ref(true)
const showDiff = ref(true)
const mineOnly = ref(false)

/* 练习方式：按年份刷卷 / 章节·知识点专项练习 */
const practiceMode = ref<'paper' | 'chapter'>('paper')
const kpTree = ref<any[]>([])
const kpTreeLoading = ref(false)
const chapterId = ref<number | null>(null)
const pointId = ref<number | null>(null)
const chapterYear = ref<number | null>(null)
const chapterGrid = ref<any | null>(null)
const chapterLoading = ref(false)
const chapterTried = ref(false)
const chapterError = ref('')

const exam = computed(() => auth.examType)
const cells = computed<any[]>(() => grid.value?.cells || [])

const chapters = computed(() => {
  const root = kpTree.value?.[0] || kpTree.value || null
  const modules = Array.isArray(root?.children) ? root.children : []
  const rows: { moduleName: string; items: { id: number; name: string; points: { id: number; name: string }[] }[] }[] = []
  for (const mod of modules) {
    const items = (mod.children || []).map((c: any) => ({
      id: Number(c.id),
      name: String(c.name),
      points: (c.children || []).map((p: any) => ({ id: Number(p.id), name: String(p.name) }))
    }))
    if (items.length) rows.push({ moduleName: String(mod.name), items })
  }
  return rows
})
const chapterOptions = computed(() => chapters.value.flatMap((row) => row.items.map((item) => ({ ...item, moduleName: row.moduleName }))))
const currentChapter = computed(() => chapterOptions.value.find((item) => item.id === chapterId.value) || null)
const pointOptions = computed(() => currentChapter.value?.points || [])
const paperYears = computed(() => Array.from(new Set(papers.value.map((item) => Number(item.year)))).sort((a, b) => b - a))
const chapterCells = computed<any[]>(() => chapterGrid.value?.cells || [])
const chapterDoneCount = computed(() => chapterCells.value.filter((cell) => cell.attempted).length)
const chapterRightCount = computed(() => chapterCells.value.filter((cell) => cell.correct === true).length)
const chapterWrongCount = computed(() => chapterCells.value.filter((cell) => cell.correct === false).length)
const chapterInWrongBookCount = computed(() => chapterCells.value.filter((cell) => cell.inWrongBook).length)
const chapterRateText = computed(() =>
  chapterDoneCount.value ? `${Math.round((chapterRightCount.value / chapterDoneCount.value) * 100)}%` : '—'
)
const chapterNextStep = computed(() => {
  if (!chapterTried.value) return '选好章节与知识点后点击「开始专项练习」，这里会按你选的范围列出历年真题。'
  if (!chapterCells.value.length) return '当前筛选暂无题目，换一个知识点或年份试试。'
  const rest = chapterCells.value.length - chapterDoneCount.value
  if (rest > 0) return `本范围还有 ${rest} 题没做，建议按年份从新到旧继续刷；做错的题会自动进错题本。`
  return '本范围已全部作答：去错题本复盘错的题，或到学情报告查看该考点的掌握度变化。'
})

function chapterCellClass(cell: any) {
  if (!cell.attempted) return 'border-line bg-white text-ink hover:border-[#c9c2b3]'
  if (cell.correct === true) return 'border-[#bcd9d2] bg-[#e7f1ee] text-teal'
  if (cell.correct === false) return 'border-[#eec4b8] bg-[#fbe9e4] text-accent-ink'
  return 'border-sky bg-white text-sky'
}

const sections = computed(() => {
  const buckets = new Map<number, any[]>()
  for (const cell of cells.value) {
    const key = Number(cell.qType ?? 3)
    if (!buckets.has(key)) {
      buckets.set(key, [])
    }
    buckets.get(key)!.push(cell)
  }
  const year = Number(grid.value?.year ?? 0)
  const order = year > 0 && year < 2007 ? SECTION_ORDER_BEFORE_2007 : SECTION_ORDER_DEFAULT
  return order
    .filter((qType) => buckets.has(qType))
    .map((qType, idx) => {
      const list = buckets.get(qType)!
      const qNos = list.map((cell) => Number(cell.qNo))
      return {
        qType,
        name: `${SECTION_CN[idx] || ''}、${SECTION_NAME[qType] || '题目'}`,
        type: SECTION_TYPE[qType] || '题目',
        cells: list,
        from: Math.min(...qNos),
        to: Math.max(...qNos)
      }
    })
})

function stateOf(cell: any) {
  if (!cell.attempted) return 'none'
  if (cell.correct === true) return 'right'
  if (cell.correct === false) return 'wrong'
  return 'doing'
}

const doneCount = computed(() => cells.value.filter((cell) => cell.attempted).length)
const rightCount = computed(() => cells.value.filter((cell) => cell.correct === true).length)
const wrongCount = computed(() => cells.value.filter((cell) => cell.correct === false).length)
const rateText = computed(() => (doneCount.value ? `${Math.round((rightCount.value / doneCount.value) * 100)}%` : '—'))
const inWrongBookCount = computed(() => cells.value.filter((cell) => cell.inWrongBook).length)

const paperWrong = computed(() => {
  const ids = new Set(cells.value.map((cell) => Number(cell.questionId)))
  return wrongItems.value.filter((item) => ids.has(Number(item.questionId))).slice(0, 3)
})

const nextStep = computed(() => {
  const rest = cells.value.length - doneCount.value
  if (!cells.value.length) {
    return '题库正在整理中，暂时还没有可练习的真题。'
  }
  if (rest > 0) {
    return '本卷还有 ' + rest + ' 题没做，建议按题号顺序继续；做错的题会自动进入错题本并排入抗遗忘复习。'
  }
  return '本卷已全部作答：去错题本按「今天到期」复习，或到学情报告看提分 ROI 排序。'
})

async function loadGrid(paperId: number) {
  grid.value = await questionApi.grid(paperId)
}

async function pickYear(year: number) {
  const paper = papers.value.find((item) => item.year === year)
  if (!paper) return
  try {
    await loadGrid(paper.id)
    toast(`已切换到 ${year} 年 ${EXAM_LABEL[exam.value]} 真题`)
  } catch (error: any) {
    toast(error?.message || '题号墙加载失败')
  }
}

function resetChapterState() {
  kpTree.value = []
  chapterId.value = null
  pointId.value = null
  chapterYear.value = null
  chapterGrid.value = null
  chapterTried.value = false
  chapterError.value = ''
}

async function ensureChapters() {
  if (kpTreeLoading.value) return
  if (kpTree.value.length) {
    if (!chapterId.value && chapterOptions.value.length) chapterId.value = chapterOptions.value[0].id
    return
  }
  kpTreeLoading.value = true
  try {
    kpTree.value = (await kpApi.tree(exam.value)) || []
    if (!chapterId.value && chapterOptions.value.length) chapterId.value = chapterOptions.value[0].id
  } catch {
    kpTree.value = []
  } finally {
    kpTreeLoading.value = false
  }
}

async function switchMode(mode: 'paper' | 'chapter') {
  practiceMode.value = mode
  if (mode === 'chapter') {
    await ensureChapters()
  }
}

async function startChapterPractice() {
  if (chapterLoading.value) return
  if (!chapterId.value) {
    toast('请先选择章节')
    return
  }
  chapterLoading.value = true
  chapterError.value = ''
  try {
    chapterGrid.value = await questionApi.chapterGrid({
      examType: exam.value,
      chapterId: chapterId.value,
      pointId: pointId.value ?? undefined,
      year: chapterYear.value ?? undefined
    })
    chapterTried.value = true
  } catch (error: any) {
    chapterGrid.value = null
    chapterTried.value = true
    chapterError.value = error?.message || '章节练习加载失败'
    toast(chapterError.value)
  } finally {
    chapterLoading.value = false
  }
}

async function switchExam(type: 'NUM1' | 'NUM2' | 'NUM3') {
  if (type === exam.value) return
  auth.setExamType(type)
  resetChapterState()
  await loadPapers()
  if (practiceMode.value === 'chapter') await ensureChapters()
}

async function loadPapers(preferYear?: number) {
  loading.value = true
  errorMsg.value = ''
  grid.value = null
  try {
    papers.value = (await questionApi.papers(exam.value)) || []
    if (papers.value.length) {
      const picked = preferYear ? papers.value.find((item) => Number(item.year) === preferYear) : null
      await loadGrid((picked || papers.value[0]).id)
    }
  } catch (error: any) {
    papers.value = []
    errorMsg.value = error?.message || '题号墙加载失败'
  } finally {
    loading.value = false
  }
  try {
    const page = await wrongBookApi.list({ page: 1, size: 100 })
    wrongItems.value = page?.list || []
  } catch {
    wrongItems.value = []
  }
}

function resetView() {
  showNo.value = true
  showDiff.value = true
  mineOnly.value = false
}

function sectionBar(section: { cells: any[] }) {
  const done = section.cells.filter((cell) => cell.attempted).length
  return Math.round((done / section.cells.length) * 100)
}

function sectionDone(section: { cells: any[] }) {
  return section.cells.filter((cell) => cell.attempted).length
}

function openQuestion(cell?: any) {
  if (cell?.questionId) {
    router.push(`/question/${cell.questionId}`)
    return
  }
  const next = cells.value.find((item) => !item.attempted) || cells.value[0]
  if (!next) {
    toast('当前试卷暂无题目，请稍后再试')
    return
  }
  router.push(`/question/${next.questionId}`)
}

onMounted(() => {
  // 支持外部带入科类/年份：?examType=NUM2&year=2000
  const qExam = String(route.query.examType || '')
  if (qExam && qExam !== exam.value && ['NUM1', 'NUM2', 'NUM3'].includes(qExam)) {
    auth.setExamType(qExam as 'NUM1' | 'NUM2' | 'NUM3')
  }
  const qYear = Number(route.query.year)
  loadPapers(Number.isFinite(qYear) && qYear > 0 ? qYear : undefined)
})
</script>

<template>
  <div class="mx-auto max-w-[1240px] px-7 py-6">
    <!-- 试卷组选择 -->
    <section class="rounded-2xl border border-line bg-white p-5">
      <div class="flex flex-wrap items-center gap-x-4 gap-y-3">
        <div class="flex items-center gap-1 rounded-xl bg-[#f4f1ea] p-1" role="group" aria-label="报考科类">
          <button
            v-for="item in (['NUM1', 'NUM2', 'NUM3'] as const)"
            :key="item"
            type="button"
            class="h-8 rounded-lg px-3.5 text-[13px] font-medium text-ink-soft"
            :class="exam === item ? 'bg-white text-ink shadow-sm' : ''"
            :aria-pressed="String(exam === item)"
            @click="switchExam(item)"
          >
            {{ EXAM_LABEL[item] }}
          </button>
        </div>
        <p class="text-[12.5px] text-muted">{{ practiceMode === 'paper' ? '选择试卷组，一屏看完一套卷，可跳着刷。' : '按章节与知识点筛题，历年真题自由练。' }}</p>
        <button type="button" class="btn btn-ghost ml-auto h-9" @click="wip('整卷模考')">整卷限时模考（180 分钟）</button>
      </div>

      <div class="mt-4 flex flex-wrap items-center gap-2" role="group" aria-label="练习方式">
        <button
          type="button"
          class="h-8 rounded-lg border px-3.5 text-[12.5px] font-medium"
          :class="practiceMode === 'paper' ? 'border-ink bg-ink text-white' : 'border-line bg-white text-ink-soft hover:border-[#c9c2b3]'"
          :aria-pressed="String(practiceMode === 'paper')"
          @click="switchMode('paper')"
        >
          按年份刷卷
        </button>
        <button
          type="button"
          class="h-8 rounded-lg border px-3.5 text-[12.5px] font-medium"
          :class="practiceMode === 'chapter' ? 'border-ink bg-ink text-white' : 'border-line bg-white text-ink-soft hover:border-[#c9c2b3]'"
          :aria-pressed="String(practiceMode === 'chapter')"
          @click="switchMode('chapter')"
        >
          章节 · 知识点练习
        </button>
      </div>

      <div v-if="practiceMode === 'paper'" class="mt-4 flex flex-wrap gap-2" role="group" aria-label="年份">
        <button
          v-for="paper in papers"
          :key="paper.id"
          type="button"
          class="h-8 rounded-lg border px-3 text-[12.5px] tabular"
          :class="grid && paper.year === grid.year ? 'border-ink bg-ink text-white' : 'border-line bg-white text-ink-soft hover:border-[#c9c2b3]'"
          :aria-pressed="String(Boolean(grid && paper.year === grid.year))"
          @click="pickYear(paper.year)"
        >
          {{ paper.year }}
        </button>
        <span v-if="!papers.length && !loading" class="text-[12.5px] text-muted">暂无试卷组</span>
      </div>

      <!-- 工具栏：三个显示开关 -->
      <div v-if="practiceMode === 'paper'" class="mt-4 flex flex-wrap items-center gap-x-6 gap-y-3 border-t border-line-2 pt-4">
        <div class="flex flex-wrap items-center gap-5">
          <label class="inline-flex cursor-pointer items-center gap-2 text-[13px] text-ink-soft">
            <input v-model="showNo" type="checkbox" class="size-4 accent-[#c2402a]" />显示题号
          </label>
          <label class="inline-flex cursor-pointer items-center gap-2 text-[13px] text-ink-soft">
            <input v-model="showDiff" type="checkbox" class="size-4 accent-[#c2402a]" />显示难度
          </label>
          <label class="inline-flex cursor-pointer items-center gap-2 text-[13px] text-ink-soft">
            <input v-model="mineOnly" type="checkbox" class="size-4 accent-[#c2402a]" />我刷的题
          </label>
        </div>
        <p class="ml-auto text-[12.5px] text-muted">难度点来自题源标注；作答状态由唯一判分入口写回</p>
      </div>
    </section>

    <div v-if="practiceMode === 'paper'" class="mt-5 grid gap-5 xl:grid-cols-[minmax(0,1fr)_306px]">
      <!-- 题号墙 -->
      <section class="min-w-0 rounded-2xl border border-line bg-white p-6" aria-labelledby="wall-title">
        <div class="flex flex-wrap items-end justify-between gap-3">
          <div>
            <h2 id="wall-title" class="font-serif text-[21px] font-semibold">
              <span>{{ grid ? `${grid.year} 年 · ${EXAM_LABEL[grid.examType] || EXAM_LABEL[exam]}` : `${EXAM_LABEL[exam]} 真题` }}</span> 真题
            </h2>
            <p class="mt-1 text-[12.5px] text-muted">
              {{ grid ? `${grid.qCount} 题 · 满分 150 分 · 建议用时 180 分钟` : '等待题库导入' }}
            </p>
          </div>
          <div class="flex items-center gap-2">
            <button type="button" class="btn btn-ghost h-8 px-3 text-[12.5px]" @click="resetView">重置筛选</button>
          </div>
        </div>

        <p v-if="loading" class="mt-5 rounded-xl border border-dashed border-line p-8 text-center text-[13px] text-muted">正在加载题号墙…</p>
        <p v-else-if="errorMsg" class="mt-5 rounded-xl border border-dashed border-line p-8 text-center text-[13px] text-muted">
          题号墙暂不可用：{{ errorMsg }}
        </p>
        <p v-else-if="!cells.length" class="mt-5 rounded-xl border border-dashed border-line p-8 text-center text-[13px] text-muted">
          题库正在整理中，暂时还没有可练习的真题。
        </p>

        <div v-else class="mt-5 space-y-6" :class="[showNo ? '' : 'qwall-hide-no', showDiff ? '' : 'qwall-hide-diff']">
          <div v-for="section in sections" :key="section.qType">
            <div class="mb-2.5 flex items-baseline gap-3">
              <h3 class="text-[13px] font-semibold">{{ section.name }}</h3>
              <span class="text-[12px] text-muted">{{ section.type }}题 · 第 {{ section.from }}–{{ section.to }} 题 · {{ section.cells.length }} 题</span>
            </div>
            <div class="grid gap-2 grid-cols-10 qwall">
              <button
                v-for="cell in section.cells"
                :key="cell.questionId"
                type="button"
                class="qcell"
                :data-state="stateOf(cell)"
                :class="mineOnly && !cell.attempted && !cell.inWrongBook ? 'pointer-events-none opacity-25' : ''"
                :aria-label="`第 ${cell.qNo} 题，难度 ${cell.difficulty ?? 2} 星`"
                @click="openQuestion(cell)"
              >
                <span class="qno">{{ cell.qNo }}</span>
                <Icon v-if="cell.inWrongBook" icon="lucide:star" class="qflag" aria-hidden="true" />
                <span class="qdiff">
                  <i v-for="i in [1, 2, 3]" :key="i" :class="i <= (cell.difficulty ?? 0) ? 'on' : ''"></i>
                </span>
              </button>
            </div>
          </div>
        </div>

        <div class="mt-6 flex flex-wrap gap-x-5 gap-y-2 border-t border-line-2 pt-4 text-[12px] text-muted">
          <span class="inline-flex items-center gap-1.5"><i class="size-3 rounded-[4px] bg-white ring-1 ring-line"></i>未做</span>
          <span class="inline-flex items-center gap-1.5"><i class="size-3 rounded-[4px] bg-[#e7f1ee] ring-1 ring-[#bcd9d2]"></i>做对</span>
          <span class="inline-flex items-center gap-1.5"><i class="size-3 rounded-[4px] bg-[#fbe9e4] ring-1 ring-[#eec4b8]"></i>做错</span>
          <span class="inline-flex items-center gap-1.5"><i class="size-3 rounded-[4px] bg-white ring-1 ring-sky"></i>进行中</span>
          <span class="inline-flex items-center gap-1.5"><Icon icon="lucide:star" class="text-[12px] text-amber" aria-hidden="true" />在错题本</span>
        </div>
      </section>

      <!-- 本卷统计 -->
      <aside class="min-w-0 space-y-5">
        <section class="rounded-2xl border border-line bg-white p-5">
          <h3 class="text-[14px] font-semibold">本卷做题记录</h3>
          <div class="mt-4 grid grid-cols-2 gap-3">
            <div class="rounded-xl bg-[#f7f4ec] p-3">
              <p class="text-[11.5px] text-muted">已做</p>
              <p class="tabular mt-1 text-[22px] font-semibold leading-none">{{ doneCount }}<span class="text-[13px] font-normal text-muted"> / {{ cells.length }}</span></p>
            </div>
            <div class="rounded-xl bg-[#f7f4ec] p-3">
              <p class="text-[11.5px] text-muted">正确率</p>
              <p class="tabular mt-1 text-[22px] font-semibold leading-none">{{ rateText }}</p>
            </div>
            <div class="rounded-xl bg-[#f7f4ec] p-3">
              <p class="text-[11.5px] text-muted">错题待复盘</p>
              <p class="tabular mt-1 text-[22px] font-semibold leading-none text-accent">{{ wrongCount }}</p>
            </div>
            <div class="rounded-xl bg-[#f7f4ec] p-3">
              <p class="text-[11.5px] text-muted">在错题本</p>
              <p class="tabular mt-1 text-[22px] font-semibold leading-none">{{ inWrongBookCount }}</p>
            </div>
          </div>
          <div class="hairline mt-4 pt-4">
            <p class="text-[12.5px] font-medium">按题型</p>
            <ul class="mt-3 space-y-2.5 text-[12.5px]">
              <li v-for="section in sections" :key="section.qType">
                <div class="flex items-baseline justify-between">
                  <span>{{ section.type }}题</span>
                  <span class="tabular text-muted">{{ sectionDone(section) }}/{{ section.cells.length }}</span>
                </div>
                <div class="mbar mt-1.5">
                  <span
                    :style="{
                      width: `${sectionBar(section)}%`,
                      background: sectionDone(section) === section.cells.length && section.cells.length ? '#1e6b62' : '#2e5a8f'
                    }"
                  ></span>
                </div>
              </li>
              <li v-if="!sections.length" class="text-[12px] text-muted">暂无题型数据</li>
            </ul>
          </div>
        </section>

        <section class="rounded-2xl border border-line bg-white p-5">
          <h3 class="text-[14px] font-semibold">这张卷的错题</h3>
          <p v-if="!paperWrong.length" class="mt-3 text-[12.5px] text-muted">这张卷暂时没有错题记录。</p>
          <ul v-else class="mt-3 space-y-2.5">
            <li v-for="item in paperWrong" :key="item.id" class="rounded-xl border border-line-2 p-3">
              <div class="flex items-center gap-2 text-[12px] text-muted">
                <span class="tabular">第 {{ item.qNo }} 题 · {{ SECTION_NAME[Number(item.qType)] || '题目' }}</span>
                <span class="chip bg-accent/10 text-accent-ink">{{ WRONG_LABEL[item.wrongType] || '其他' }}</span>
              </div>
              <p class="mt-1.5 text-[13px] leading-6" v-html="renderLatex(item.stem)"></p>
              <div class="mt-2 flex gap-2">
                <button type="button" class="btn btn-ghost h-7 px-2.5 text-[12px]" @click="openQuestion({ questionId: item.questionId })">重做</button>
                <router-link to="/wrong" class="btn btn-quiet h-7 px-2.5 text-[12px]">归因</router-link>
              </div>
            </li>
          </ul>
        </section>

        <section class="rounded-2xl bg-ink p-5 text-white">
          <p class="text-[11.5px] tracking-[0.16em] text-white/45">下一步建议</p>
          <p class="mt-2 text-[14px] font-medium leading-relaxed">{{ nextStep }}</p>
          <p class="mt-2 text-[12px] leading-relaxed text-white/60">
            错题自动进错题本，并按第 1/3/7/15 天安排复习
          </p>
          <button type="button" class="btn btn-primary mt-4 h-9 w-full" @click="openQuestion">继续刷题</button>
        </section>
      </aside>
    </div>

    <!-- 章节 · 知识点专项练习 -->
    <div v-else class="mt-5 grid gap-5 xl:grid-cols-[minmax(0,1fr)_306px]">
      <section class="min-w-0 rounded-2xl border border-line bg-white p-6" aria-labelledby="chapter-title">
        <div>
          <h2 id="chapter-title" class="font-serif text-[21px] font-semibold">按章节 · 知识点练习</h2>
          <p class="mt-1 text-[12.5px] text-muted">先选章节，再选具体知识点（或本章所有知识点），可按年份筛选，点格子直接进题。</p>
        </div>

        <div class="mt-4 grid gap-3 sm:grid-cols-3">
          <label class="block text-[12px] font-medium text-ink-soft">
            章节
            <select v-model.number="chapterId" class="field mt-1.5 h-10 w-full text-[13px]" @change="pointId = null">
              <option v-if="!chapterOptions.length" :value="null">{{ kpTreeLoading ? '加载中…' : '暂无章节' }}</option>
              <optgroup v-for="row in chapters" :key="row.moduleName" :label="row.moduleName">
                <option v-for="item in row.items" :key="item.id" :value="item.id">{{ item.name }}</option>
              </optgroup>
            </select>
          </label>
          <label class="block text-[12px] font-medium text-ink-soft">
            知识点
            <select v-model="pointId" class="field mt-1.5 h-10 w-full text-[13px]">
              <option :value="null">本章所有知识点</option>
              <option v-for="point in pointOptions" :key="point.id" :value="point.id">{{ point.name }}</option>
            </select>
          </label>
          <label class="block text-[12px] font-medium text-ink-soft">
            年份
            <select v-model="chapterYear" class="field mt-1.5 h-10 w-full text-[13px]">
              <option :value="null">全部年份</option>
              <option v-for="y in paperYears" :key="y" :value="y">{{ y }} 年</option>
            </select>
          </label>
        </div>

        <div class="mt-4 flex flex-wrap items-center gap-3">
          <button type="button" class="btn btn-primary h-10 px-5" :disabled="chapterLoading || !chapterId" @click="startChapterPractice">
            {{ chapterLoading ? '正在组卷…' : '开始专项练习' }}
          </button>
          <span v-if="!chapterId" class="text-[12px] text-muted">{{ kpTreeLoading ? '正在加载章节…' : '暂无可选章节' }}</span>
          <span v-else class="text-[12px] text-muted">当前：{{ currentChapter?.moduleName }} · {{ currentChapter?.name }}</span>
        </div>

        <p v-if="chapterLoading" class="mt-5 rounded-xl border border-dashed border-line p-8 text-center text-[13px] text-muted">正在加载题目…</p>
        <p v-else-if="chapterError" class="mt-5 rounded-xl border border-dashed border-line p-8 text-center text-[13px] text-muted">{{ chapterError }}</p>
        <p v-else-if="chapterTried && !chapterCells.length" class="mt-5 rounded-xl border border-dashed border-line p-8 text-center text-[13px] text-muted">
          「{{ chapterGrid?.pointName || chapterGrid?.chapterName }}」{{ chapterGrid?.year ? ` ${chapterGrid.year} 年` : '' }}暂无可练习题目，试试切换年份或选「本章所有知识点」。
        </p>

        <template v-else-if="chapterTried">
          <div class="mt-5 flex flex-wrap items-baseline justify-between gap-2 border-t border-line-2 pt-4">
            <div>
              <h3 class="text-[14px] font-semibold">
                {{ chapterGrid?.chapterName }}<span v-if="chapterGrid?.pointName"> · {{ chapterGrid?.pointName }}</span>
                <span v-if="chapterGrid?.year" class="text-muted"> · {{ chapterGrid?.year }} 年</span>
              </h3>
              <p class="mt-1 text-[12px] text-muted">共 {{ chapterCells.length }} 题 · 已做 {{ chapterDoneCount }} 题</p>
            </div>
            <span class="chip bg-[#eef2f8] text-sky">{{ EXAM_LABEL[exam] }} · 专项练习</span>
          </div>
          <div class="mt-4 grid gap-2 grid-cols-[repeat(auto-fill,minmax(64px,1fr))]">
            <button
              v-for="cell in chapterCells"
              :key="cell.questionId"
              type="button"
              class="rounded-xl border px-1.5 py-2 text-center transition"
              :class="chapterCellClass(cell)"
              :aria-label="`${cell.year} 年 第 ${cell.qNo} 题`"
              :title="`${cell.year} 年 · 第 ${cell.qNo} 题 · ${SECTION_NAME[Number(cell.qType)] || '题目'} · ${cell.difficulty ?? 2} 星`"
              @click="openQuestion(cell)"
            >
              <span class="block text-[10.5px] leading-none opacity-60">{{ String(cell.year).slice(2) }}年</span>
              <span class="tabular mt-1 block text-[15px] font-semibold leading-none">{{ cell.qNo }}</span>
              <span v-if="cell.inWrongBook" class="mt-1 inline-flex text-amber"><Icon icon="lucide:star" class="text-[11px]" aria-hidden="true" /></span>
            </button>
          </div>
          <div class="mt-5 flex flex-wrap gap-x-5 gap-y-2 border-t border-line-2 pt-4 text-[12px] text-muted">
            <span class="inline-flex items-center gap-1.5"><i class="size-3 rounded-[4px] bg-white ring-1 ring-line"></i>未做</span>
            <span class="inline-flex items-center gap-1.5"><i class="size-3 rounded-[4px] bg-[#e7f1ee] ring-1 ring-[#bcd9d2]"></i>做对</span>
            <span class="inline-flex items-center gap-1.5"><i class="size-3 rounded-[4px] bg-[#fbe9e4] ring-1 ring-[#eec4b8]"></i>做错</span>
            <span class="inline-flex items-center gap-1.5"><Icon icon="lucide:star" class="text-[12px] text-amber" aria-hidden="true" />在错题本</span>
          </div>
        </template>
      </section>

      <aside class="min-w-0 space-y-5">
        <section class="rounded-2xl border border-line bg-white p-5">
          <h3 class="text-[14px] font-semibold">本章练习记录</h3>
          <div class="mt-4 grid grid-cols-2 gap-3">
            <div class="rounded-xl bg-[#f7f4ec] p-3">
              <p class="text-[11.5px] text-muted">已做</p>
              <p class="tabular mt-1 text-[22px] font-semibold leading-none">{{ chapterTried ? chapterDoneCount : '—' }}<span v-if="chapterTried" class="text-[13px] font-normal text-muted"> / {{ chapterCells.length }}</span></p>
            </div>
            <div class="rounded-xl bg-[#f7f4ec] p-3">
              <p class="text-[11.5px] text-muted">正确率</p>
              <p class="tabular mt-1 text-[22px] font-semibold leading-none">{{ chapterRateText }}</p>
            </div>
            <div class="rounded-xl bg-[#f7f4ec] p-3">
              <p class="text-[11.5px] text-muted">错题待复盘</p>
              <p class="tabular mt-1 text-[22px] font-semibold leading-none text-accent">{{ chapterTried ? chapterWrongCount : '—' }}</p>
            </div>
            <div class="rounded-xl bg-[#f7f4ec] p-3">
              <p class="text-[11.5px] text-muted">在错题本</p>
              <p class="tabular mt-1 text-[22px] font-semibold leading-none">{{ chapterTried ? chapterInWrongBookCount : '—' }}</p>
            </div>
          </div>
        </section>

        <section class="rounded-2xl bg-ink p-5 text-white">
          <p class="text-[11.5px] tracking-[0.16em] text-white/45">下一步建议</p>
          <p class="mt-2 text-[14px] font-medium leading-relaxed">{{ chapterNextStep }}</p>
          <p class="mt-2 text-[12px] leading-relaxed text-white/60">
            做错的题会自动进错题本，并按第 1/3/7/15 天安排复习
          </p>
          <button type="button" class="btn btn-primary mt-4 h-9 w-full" :disabled="!chapterId || chapterLoading" @click="startChapterPractice">刷新本范围题目</button>
        </section>
      </aside>
    </div>
  </div>
</template>
