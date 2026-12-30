<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Icon } from '@iconify/vue'
import { kpApi, masteryApi } from '../api'
import { useAuthStore } from '../stores/auth'
import { renderLatex } from '../utils/latex'
import { toast, wip } from '../utils/toast'

const auth = useAuthStore()
const router = useRouter()

interface KpNode {
  id: number
  name: string
  level: number
  path: string
  examFrequency: number | null
  difficultyAvg: number | null
  summary?: string | null
  children?: KpNode[]
}

const EXAM_LABEL: Record<string, string> = { NUM1: '数学一', NUM2: '数学二', NUM3: '数学三' }
const EXAM_NOTE: Record<string, string> = {
  NUM1: '数一：高数 56% · 线代 22% · 概率 22%',
  NUM2: '数二：高数 78% · 线代 22% · 不考概率统计与无穷级数',
  NUM3: '数三：微积分 56% · 线代 22% · 概率 22%（无曲线曲面积分）'
}
const BAR: Record<string, string> = { teal: '#1e6b62', sky: '#2e5a8f', amber: '#b4791a', accent: '#c2402a' }

const tree = ref<KpNode[]>([])
const masteryMap = ref<Map<number, any>>(new Map())
const loading = ref(true)
const errorMsg = ref('')
const weakOnly = ref(false)
const openGroups = ref<Set<number>>(new Set())
const openRows = reactive<Set<number>>(new Set())
const ancestors = reactive<Record<number, any[]>>({})

const exam = computed(() => auth.examType)

function levelOf(p: number) {
  if (p >= 0.8) return { n: 5, tone: 'teal', text: '已掌握' }
  if (p >= 0.65) return { n: 4, tone: 'teal', text: '较稳' }
  if (p >= 0.5) return { n: 3, tone: 'sky', text: '会做但不稳' }
  if (p >= 0.35) return { n: 2, tone: 'amber', text: '易错' }
  return { n: 1, tone: 'accent', text: '未掌握' }
}

function pOf(id: number) {
  const row = masteryMap.value.get(id)
  return row && row.p != null ? Number(row.p) : 0.2
}

const groups = computed(() => {
  const out: {
    id: number
    name: string
    module: string
    kps: { id: number; name: string; p: number; freq: number | null; diff: number; summary: string | null }[]
  }[] = []
  for (const root of tree.value) {
    for (const module of root.children || []) {
      for (const chapter of module.children || []) {
        const leaves = chapter.children && chapter.children.length ? chapter.children : [chapter]
        const kps = leaves.map((kp) => ({
          id: kp.id,
          name: kp.name,
          p: pOf(kp.id),
          freq: kp.examFrequency,
          diff: kp.difficultyAvg == null ? 2 : Math.min(3, Math.max(1, Math.round(kp.difficultyAvg * 3))),
          summary: kp.summary ?? null
        }))
        out.push({ id: chapter.id, name: chapter.name, module: module.name, kps })
      }
    }
  }
  return out
})

const visibleGroups = computed(() =>
  groups.value
    .map((group) => ({ ...group, kps: weakOnly.value ? group.kps.filter((kp) => kp.p < 0.5) : group.kps }))
    .filter((group) => group.kps.length > 0)
)

function groupOpen(id: number) {
  return weakOnly.value || openGroups.value.has(id)
}

function avgP(kps: { p: number }[]) {
  return kps.length ? (kps.reduce((sum, kp) => sum + kp.p, 0) / kps.length).toFixed(2) : '—'
}

function freqSum(kps: { freq: number | null }[]) {
  return kps.reduce((sum, kp) => sum + (kp.freq || 0), 0)
}

function toggleGroup(id: number) {
  const next = new Set(openGroups.value)
  if (next.has(id)) {
    next.delete(id)
  } else {
    next.add(id)
  }
  openGroups.value = next
}

async function toggleRow(id: number) {
  if (openRows.has(id)) {
    openRows.delete(id)
    return
  }
  openRows.add(id)
  if (!ancestors[id]) {
    try {
      ancestors[id] = await kpApi.ancestors(id)
    } catch {
      ancestors[id] = []
    }
  }
}

const allExpanded = computed(() =>
  visibleGroups.value.length > 0 && visibleGroups.value.every((group) => groupOpen(group.id))
)

function toggleExpandAll() {
  if (allExpanded.value) {
    openGroups.value = new Set()
    return
  }
  openGroups.value = new Set(visibleGroups.value.map((group) => group.id))
}

async function switchExam(type: 'NUM1' | 'NUM2' | 'NUM3') {
  if (type === exam.value) {
    return
  }
  auth.setExamType(type)
  await load()
  toast(type === 'NUM2' ? '已按数二大纲过滤：概率统计与无穷级数不再显示' : '已按大纲过滤考点')
}

async function load() {
  loading.value = true
  errorMsg.value = ''
  try {
    tree.value = (await kpApi.tree(exam.value)) || []
    openGroups.value = new Set(groups.value.slice(0, 2).map((group) => group.id))
  } catch (error: any) {
    tree.value = []
    errorMsg.value = error?.message || '考点图谱加载失败'
  } finally {
    loading.value = false
  }
  try {
    const rows = await masteryApi.kps()
    masteryMap.value = new Map((rows || []).map((row) => [Number(row.kpId), row]))
  } catch {
    masteryMap.value = new Map()
  }
}

onMounted(load)
</script>

<template>
  <div class="mx-auto max-w-[1240px] px-7 py-6">
    <div class="flex flex-wrap items-end justify-between gap-4">
      <div>
        <h2 class="font-serif text-[22px] font-semibold">考点图谱 · {{ EXAM_LABEL[exam] }}</h2>
        <p class="mt-1 text-[13px] text-muted">
          按专题展开，逐考点给出 <b class="font-medium text-ink-soft">历年平均分值（考频）</b>、你的掌握度
          <span v-html="renderLatex('$p$')"></span>、前置依赖链与关联真题。
        </p>
      </div>
      <div class="flex flex-wrap items-center gap-2">
        <label class="inline-flex cursor-pointer items-center gap-2 rounded-lg border border-line bg-white px-3 py-2 text-[12.5px] text-ink-soft">
          <input v-model="weakOnly" type="checkbox" class="size-4 accent-[#c2402a]" />只看薄弱（p &lt; 0.5）
        </label>
        <button type="button" class="btn btn-ghost h-9" @click="toggleExpandAll">
          {{ allExpanded ? '收起全部专题' : '展开全部专题' }}
        </button>
      </div>
    </div>

    <div class="mt-5 grid gap-5 xl:grid-cols-[minmax(0,1fr)_306px]">
      <div class="min-w-0 space-y-4">
        <p v-if="loading" class="rounded-2xl border border-dashed border-line bg-white p-10 text-center text-[13px] text-muted">
          正在加载考点图谱…
        </p>
        <p
          v-else-if="errorMsg"
          class="rounded-2xl border border-dashed border-line bg-white p-10 text-center text-[13px] text-muted"
        >
          考点图谱暂不可用：{{ errorMsg }}
        </p>
        <p
          v-else-if="!visibleGroups.length"
          class="rounded-2xl border border-dashed border-line bg-white p-10 text-center text-[13px] text-muted"
        >
          当前筛选下没有考点：试试关掉「只看薄弱」。
        </p>

        <template v-else>
        <section v-for="group in visibleGroups" :key="group.id" class="rounded-2xl border border-line bg-white">
          <button type="button" class="acc-head flex w-full items-center gap-3 px-5 py-3.5 text-left" :aria-expanded="String(groupOpen(group.id))" @click="toggleGroup(group.id)">
            <span
              class="acc-arrow grid size-6 flex-none place-items-center rounded-md bg-[#f1eee6] text-[12px] text-ink-soft transition-transform"
              :style="{ transform: groupOpen(group.id) ? 'rotate(90deg)' : 'none' }"
              >▸</span
            >
            <span class="min-w-0 flex-1">
              <span class="flex flex-wrap items-center gap-2">
                <span class="font-serif text-[16.5px] font-semibold">{{ group.name }}</span>
                <span class="chip bg-[#f1eee6] text-muted">{{ group.module }}</span>
              </span>
              <span class="mt-0.5 block text-[12px] text-muted">
                {{ group.kps.length }} 个考点 · 平均掌握度 {{ avgP(group.kps) }} · 年考频合计 {{ freqSum(group.kps) }} 分
              </span>
            </span>
          </button>
          <ul v-show="groupOpen(group.id)" class="acc-panel border-t border-line-2">
            <li v-for="kp in group.kps" :key="kp.id" class="kp-row border-t border-line-2 px-5 py-4 first:border-t-0">
              <div class="flex flex-wrap items-start gap-x-4 gap-y-2">
                <div class="min-w-0 flex-1">
                  <div class="flex flex-wrap items-center gap-2">
                    <p class="text-[14.5px] font-medium">{{ kp.name }}</p>
                    <span class="chip bg-[#f1eee6] text-ink-soft">考频 {{ kp.freq ?? '—' }} 分 / 年（历年平均）</span>
                    <span class="chip bg-[#f1eee6] text-ink-soft">难度 {{ '●'.repeat(kp.diff) }}{{ '○'.repeat(3 - kp.diff) }}</span>
                  </div>
                  <div class="mt-2 flex items-center gap-3">
                    <div class="mbar w-[132px]">
                      <span :style="{ width: `${Math.round(kp.p * 100)}%`, background: BAR[levelOf(kp.p).tone] }"></span>
                    </div>
                    <span class="tabular text-[12.5px] text-ink-soft">p {{ kp.p.toFixed(2) }}</span>
                    <span class="text-[12px]" :style="{ color: BAR[levelOf(kp.p).tone] }">Lv.{{ levelOf(kp.p).n }} {{ levelOf(kp.p).text }}</span>
                  </div>
                </div>
                <div class="flex flex-none flex-wrap items-center gap-2">
                  <button type="button" class="btn btn-ghost h-8 px-3 text-[12.5px]" @click="router.push({ path: '/tutor', query: { kpId: kp.id } })">
                    <Icon icon="lucide:sparkles" class="text-[14px] text-sky" aria-hidden="true" />问这个考点
                  </button>
                  <router-link to="/practice" class="btn btn-ghost h-8 px-3 text-[12.5px]">做关联真题</router-link>
                  <button type="button" class="btn btn-quiet h-8 px-2.5 text-[12.5px]" :aria-expanded="String(openRows.has(kp.id))" @click="toggleRow(kp.id)">
                    {{ openRows.has(kp.id) ? '收起 ▴' : '详情 ▾' }}
                  </button>
                </div>
              </div>
              <div v-show="openRows.has(kp.id)" class="kp-detail mt-3 rounded-xl bg-[#faf8f2] p-4">
                <div class="grid gap-4 md:grid-cols-2">
                  <div>
                    <p class="text-[12px] font-medium text-ink-soft">前置依赖（kp_closure 祖先链）</p>
                    <div class="mt-2 flex flex-wrap items-center gap-1.5 text-[12px]">
                      <template v-if="ancestors[kp.id] && ancestors[kp.id].length">
                        <template v-for="(node, index) in ancestors[kp.id]" :key="node.kpId">
                          <span v-if="index" class="text-line">←</span>
                          <span class="chip bg-white text-ink-soft ring-1 ring-line">{{ node.name }}（p {{ Number(node.p ?? 0.2).toFixed(2) }}）</span>
                        </template>
                      </template>
                      <span v-else class="text-[11.5px] text-muted">没有更上层的前置依赖（或仍在加载）。</span>
                    </div>
                    <p class="mt-2 text-[11.5px] leading-relaxed text-muted">连续答错时按此链上溯补漏（最多 3 层），检索过滤同时带 kp_id 与 exam_type。</p>
                  </div>
                  <div>
                    <p class="text-[12px] font-medium text-ink-soft">关联真题</p>
                    <p class="mt-2 text-[11.5px] leading-relaxed text-muted">
                      题目与考点的关联在题源导入时写入 question_kp；到题号墙按年份逐套刷，即可覆盖这个考点的真题。
                    </p>
                    <router-link to="/practice" class="btn btn-ghost mt-2 h-7 px-2.5 text-[12px]">去题号墙</router-link>
                  </div>
                </div>
              </div>
            </li>
          </ul>
        </section>
        </template>
      </div>

      <aside class="min-w-0 space-y-5">
        <section class="rounded-2xl border border-line bg-white p-5">
          <h3 class="text-[14px] font-semibold">大纲隔离</h3>
          <p class="mt-1.5 text-[12.5px] leading-relaxed text-ink-soft">
            当前科类：<b class="font-medium text-ink">{{ EXAM_LABEL[exam] }}</b>。数二不考概率统计与无穷级数（部分），切换科类后考点、考频、热力图与前置链都会按大纲重新过滤。
          </p>
          <div class="mt-3 grid grid-cols-3 gap-1 rounded-xl bg-[#f4f1ea] p-1" role="group" aria-label="科类">
            <button
              v-for="item in (['NUM1', 'NUM2', 'NUM3'] as const)"
              :key="item"
              type="button"
              class="h-8 rounded-lg text-[12.5px] font-medium text-ink-soft aria-pressed:bg-white aria-pressed:text-ink aria-pressed:shadow-sm"
              :aria-pressed="String(exam === item)"
              :class="exam === item ? 'bg-white text-ink shadow-sm' : ''"
              @click="switchExam(item)"
            >
              {{ EXAM_LABEL[item] }}
            </button>
          </div>
          <p class="mt-2 text-[11.5px] text-muted">{{ EXAM_NOTE[exam] }}</p>
        </section>

        <section class="rounded-2xl border border-line bg-white p-5">
          <h3 class="text-[14px] font-semibold">掌握度等级（BKT 概率）</h3>
          <ul class="mt-3 space-y-2.5 text-[12.5px]">
            <li class="flex items-center justify-between"><span><b class="mr-1.5 font-semibold text-teal">Lv.5</b>已掌握</span><span class="tabular text-muted">p ≥ 0.80</span></li>
            <li class="flex items-center justify-between"><span><b class="mr-1.5 font-semibold text-teal">Lv.4</b>较稳</span><span class="tabular text-muted">0.65 – 0.80</span></li>
            <li class="flex items-center justify-between"><span><b class="mr-1.5 font-semibold text-sky">Lv.3</b>会做但不稳</span><span class="tabular text-muted">0.50 – 0.65</span></li>
            <li class="flex items-center justify-between"><span><b class="mr-1.5 font-semibold text-amber">Lv.2</b>易错</span><span class="tabular text-muted">0.35 – 0.50</span></li>
            <li class="flex items-center justify-between"><span><b class="mr-1.5 font-semibold text-accent">Lv.1</b>未掌握</span><span class="tabular text-muted">p &lt; 0.35</span></li>
          </ul>
          <p class="mt-3 text-[11.5px] leading-relaxed text-muted">
            等级只做展示，推荐与排序用的是原始 <span v-html="renderLatex('$p$')"></span> 值；考频是统计量「历年平均」，与卷面分值口径分开。
          </p>
        </section>

        <section class="rounded-2xl bg-ink p-5 text-white">
          <p class="text-[11.5px] tracking-[0.16em] text-white/45">前置依赖补漏 · kp_closure</p>
          <p class="mt-2 text-[13.5px] leading-relaxed">
            考点反复错时，沿祖先链上溯 3 层：<br /><span class="text-white/70">当前考点 → 父专题 → 所属模块 → 更上层的原子考点</span>
          </p>
          <p class="mt-2 text-[12px] leading-relaxed text-white/55">
            对 <span v-html="renderLatex('$p<0.5$')"></span> 的前置考点，由 Java 在计划里插入 KP_STUDY 补漏任务；同一前置 7 天内只补一次。
          </p>
          <button type="button" class="btn btn-primary mt-4 h-9 w-full" @click="wip('学习计划')">查看补漏任务</button>
        </section>
      </aside>
    </div>
  </div>
</template>
