<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { Icon } from '@iconify/vue'
import { kpApi, type ExamType } from '../api'
import { useAuthStore } from '../stores/auth'
import { wip } from '../utils/toast'

const auth = useAuthStore()

const examTypes: { key: ExamType; label: string }[] = [
  { key: 'NUM1', label: '数学一' },
  { key: 'NUM2', label: '数学二' },
  { key: 'NUM3', label: '数学三' }
]
const examType = ref<ExamType>(auth.examType || 'NUM1')
const examLabel = computed(() => examTypes.find((e) => e.key === examType.value)?.label || '数学一')

const rows = ref<any[]>([])
const loading = ref(true)
const errorMsg = ref('')
const summaries = ref<Record<number, string>>({})

const activeId = ref<number | null>(null)
const active = computed(() => rows.value.find((row) => row.kpId === activeId.value) || null)

const ancestors = ref<any[]>([])

const form = ref({
  name: '',
  path: '',
  exams: 0,
  freq: '',
  diff: '',
  summary: ''
})
const original = ref({ ...form.value })

const dirty = computed(() => JSON.stringify(form.value) !== JSON.stringify(original.value))

/* 年考频按科目汇总（path 前缀），只展示真实合计，不与 150 分强行对齐 */
const subjectSums = computed(() => {
  const buckets = { calculus: 0, linear: 0, probability: 0 }
  for (const row of rows.value) {
    const freq = Number(row.examFrequency || 0)
    const path = String(row.path || '')
    if (path.startsWith('math/calculus')) buckets.calculus += freq
    else if (path.startsWith('math/linear_algebra')) buckets.linear += freq
    else if (path.startsWith('math/probability')) buckets.probability += freq
  }
  return { ...buckets, total: buckets.calculus + buckets.linear + buckets.probability }
})

function fmtNum(value: any) {
  const n = Number(value || 0)
  return Number.isInteger(n) ? String(n) : n.toFixed(1)
}

function examsLabel(mask: number) {
  const arr: string[] = []
  if (mask & 1) arr.push('数一')
  if (mask & 2) arr.push('数二')
  if (mask & 4) arr.push('数三')
  return arr.length === 3 ? '数一 / 二 / 三' : arr.join(' / ')
}

function maskOfChecks(checks: { n1: boolean; n2: boolean; n3: boolean }) {
  return Number(checks.n1) + 2 * Number(checks.n2) + 4 * Number(checks.n3)
}

const checks = computed({
  get: () => ({ n1: Boolean(form.value.exams & 1), n2: Boolean(form.value.exams & 2), n3: Boolean(form.value.exams & 4) }),
  set: (val: { n1: boolean; n2: boolean; n3: boolean }) => {
    form.value.exams = maskOfChecks(val)
  }
})

const maskText = computed(() => `当前位掩码：${form.value.exams}`)

function flattenTree(nodes: any[], out: Record<number, string> = {}) {
  for (const node of nodes || []) {
    out[Number(node.id)] = String(node.summary || '')
    if (node.children?.length) flattenTree(node.children, out)
  }
  return out
}

async function loadAncestors(kpId: number) {
  try {
    ancestors.value = (await kpApi.ancestors(kpId)) || []
  } catch {
    ancestors.value = []
  }
}

function applyActive(row: any) {
  if (!row) return
  form.value = {
    name: String(row.name || ''),
    path: String(row.path || ''),
    exams: Number(row.applicableExams || 0),
    freq: fmtNum(row.examFrequency),
    diff: row.difficultyAvg == null ? '' : Number(row.difficultyAvg).toFixed(2),
    summary: summaries.value[Number(row.kpId)] || ''
  }
  original.value = { ...form.value }
}

function selectRow(row: any) {
  activeId.value = row.kpId
  applyActive(row)
  loadAncestors(row.kpId)
}

async function load() {
  loading.value = true
  errorMsg.value = ''
  try {
    const [list, tree] = await Promise.all([kpApi.frequency(examType.value), kpApi.tree(examType.value).catch(() => [])])
    rows.value = list || []
    summaries.value = flattenTree(tree || [])
    const first = rows.value.find((row) => row.kpId === activeId.value) || rows.value[0] || null
    if (first) {
      activeId.value = first.kpId
      applyActive(first)
      await loadAncestors(first.kpId)
    } else {
      activeId.value = null
      ancestors.value = []
    }
  } catch (error: any) {
    errorMsg.value = error?.message || '考点数据加载失败'
    rows.value = []
  } finally {
    loading.value = false
  }
}

function switchExam(type: ExamType) {
  if (examType.value === type) return
  examType.value = type
}

function resetForm() {
  applyActive(active.value)
}

watch(examType, load)

onMounted(async () => {
  if (!auth.isLoggedIn) return
  try {
    await auth.fetchMe()
  } catch {
    // 401 由 http 层统一处理
  }
  await load()
})
</script>

<template>
  <div class="mx-auto max-w-[1240px] px-7 py-6">
    <!-- 口径 -->
    <section class="rounded-2xl border border-line bg-white p-5">
      <div class="flex flex-wrap items-start justify-between gap-4">
        <div class="min-w-0 max-w-[720px]">
          <h2 class="font-serif text-[20px] font-semibold">考点图谱与考频口径</h2>
          <p class="mt-1 text-[13px] leading-relaxed text-ink-soft">
            <b class="font-medium text-ink">knowledge_point.exam_frequency</b> 是历年平均分值（统计量），只用于考点标注与 ROI 公式；<b class="font-medium text-ink">question.score</b> 是卷面真值，用于模考与热力图。两者不能互相冒充。
          </p>
        </div>
        <div class="rounded-xl bg-[#faf8f2] px-4 py-3 text-[12.5px]">
          <div class="flex items-center justify-between gap-3">
            <p class="font-medium text-ink-soft">{{ examLabel }} · 年考频合计校验</p>
            <div class="flex gap-1" role="group" aria-label="切换科类">
              <button
                v-for="item in examTypes"
                :key="item.key"
                type="button"
                class="rounded-md px-2 py-1 text-[11.5px] font-medium"
                :class="examType === item.key ? 'bg-white text-ink shadow-sm' : 'text-muted hover:text-ink'"
                :aria-pressed="examType === item.key"
                @click="switchExam(item.key)"
              >{{ item.label }}</button>
            </div>
          </div>
          <p class="mt-1.5 tabular">
            高等数学 <b class="font-semibold">{{ fmtNum(subjectSums.calculus) }}</b>
            + 线性代数 <b class="font-semibold">{{ fmtNum(subjectSums.linear) }}</b>
            + 概率统计 <b class="font-semibold">{{ fmtNum(subjectSums.probability) }}</b>
            = <b class="font-semibold text-teal">{{ fmtNum(subjectSums.total) }}</b>
          </p>
          <p class="mt-1 text-[11.5px] text-muted">数据来源 GET /api/kp/frequency · level 3 考点历年平均分值合计</p>
        </div>
      </div>
    </section>

    <div class="mt-5 grid gap-5 xl:grid-cols-[minmax(0,1.25fr)_minmax(0,0.75fr)]">
      <!-- 考点表 -->
      <section class="min-w-0 rounded-2xl border border-line bg-white">
        <div class="flex flex-wrap items-center justify-between gap-3 border-b border-line px-5 py-4">
          <div>
            <h3 class="text-[14.5px] font-semibold">考点表（knowledge_point）</h3>
            <p class="mt-0.5 text-[12px] text-muted">level：1 科目 / 2 章 / 3 考点 / 4 原子知识点；applicable_exams 为位掩码 1=NUM1 2=NUM2 4=NUM3</p>
          </div>
          <div class="flex gap-2">
            <button type="button" class="btn btn-ghost h-8 px-3 text-[12.5px]" @click="wip('新增考点')">
              <Icon icon="lucide:plus" class="text-[14px]" aria-hidden="true" />新增考点
            </button>
            <button type="button" class="btn btn-ghost h-8 px-3 text-[12.5px]" @click="wip('重建语料索引')">重建语料索引</button>
          </div>
        </div>
        <div class="overflow-x-auto">
          <table class="tbl">
            <thead>
              <tr><th>考点</th><th>path</th><th>适用科类</th><th>年考频</th><th>平均难度</th><th>题量</th></tr>
            </thead>
            <tbody>
              <tr v-if="loading">
                <td colspan="6" class="py-8 text-center text-[12.5px] text-muted">加载中…</td>
              </tr>
              <tr v-else-if="errorMsg">
                <td colspan="6" class="py-8 text-center text-[12.5px] text-accent-ink">{{ errorMsg }}</td>
              </tr>
              <tr v-else-if="!rows.length">
                <td colspan="6" class="py-8 text-center text-[12.5px] text-muted">该科类暂无考点数据。</td>
              </tr>
              <tr
                v-for="row in rows"
                v-else
                :key="row.kpId"
                class="cursor-pointer"
                :class="activeId === row.kpId ? 'bg-[#faf8f2]' : ''"
                @click="selectRow(row)"
              >
                <td>
                  <span class="font-medium" :class="activeId === row.kpId ? 'text-ink' : ''">{{ row.name }}</span>
                  <span class="chip ml-1.5 bg-[#f1eee6] text-muted">lv3</span>
                </td>
                <td><code class="text-[11.5px] text-muted">{{ row.path }}</code></td>
                <td class="whitespace-nowrap">{{ examsLabel(Number(row.applicableExams || 0)) }}</td>
                <td class="tabular font-semibold">{{ fmtNum(row.examFrequency) }} 分</td>
                <td class="tabular">{{ row.difficultyAvg == null ? '—' : Number(row.difficultyAvg).toFixed(2) }}</td>
                <td class="tabular text-muted">—</td>
              </tr>
            </tbody>
          </table>
        </div>
        <p class="border-t border-line-2 px-5 py-3 text-[11.5px] leading-relaxed text-muted">修改 exam_frequency 会影响考频标注、ROI 排序与热力图说明文案；不会改动任何 question.score。</p>
      </section>

      <!-- 编辑面板 -->
      <aside class="min-w-0 space-y-5">
        <section class="rounded-2xl border border-line bg-white p-5">
          <div class="flex items-center justify-between">
            <h3 class="text-[14.5px] font-semibold">编辑考点</h3>
            <span class="chip bg-[#f1eee6] text-ink-soft">level 3</span>
          </div>
          <form class="mt-3 space-y-3.5" @submit.prevent="wip('保存考点')">
            <div>
              <label for="kp-name" class="mb-1.5 block text-[12px] font-medium text-ink-soft">名称</label>
              <input id="kp-name" v-model="form.name" class="field" type="text" :disabled="!active" />
            </div>
            <div>
              <label for="kp-path" class="mb-1.5 block text-[12px] font-medium text-ink-soft">path（只读，改名不动 path 以免断引用）</label>
              <input id="kp-path" :value="form.path" class="field bg-[#faf8f2] text-[12.5px]" type="text" readonly />
            </div>
            <div>
              <p class="mb-1.5 text-[12px] font-medium text-ink-soft">适用科类（位掩码）</p>
              <div class="flex flex-wrap gap-4 text-[13px]">
                <label class="inline-flex cursor-pointer items-center gap-2"><input v-model="checks.n1" type="checkbox" class="size-4 accent-[#c2402a]" />数学一（1）</label>
                <label class="inline-flex cursor-pointer items-center gap-2"><input v-model="checks.n2" type="checkbox" class="size-4 accent-[#c2402a]" />数学二（2）</label>
                <label class="inline-flex cursor-pointer items-center gap-2"><input v-model="checks.n3" type="checkbox" class="size-4 accent-[#c2402a]" />数学三（4）</label>
              </div>
              <p class="mt-2 text-[11.5px] text-muted">{{ maskText }}</p>
            </div>
            <div class="grid grid-cols-2 gap-3">
              <div>
                <label for="kp-freq" class="mb-1.5 block text-[12px] font-medium text-ink-soft">年考频（历年平均，分）</label>
                <input id="kp-freq" v-model="form.freq" class="field" type="text" inputmode="decimal" />
              </div>
              <div>
                <label for="kp-diff" class="mb-1.5 block text-[12px] font-medium text-ink-soft">平均难度（0—1）</label>
                <input id="kp-diff" v-model="form.diff" class="field" type="text" inputmode="decimal" />
              </div>
            </div>
            <div>
              <label for="kp-summary" class="mb-1.5 block text-[12px] font-medium text-ink-soft">考点说明（知能行式「内容包括…」）</label>
              <textarea id="kp-summary" v-model="form.summary" rows="3" class="field h-auto py-2.5 text-[12.5px] leading-6"></textarea>
            </div>
            <div>
              <p class="mb-1.5 text-[12px] font-medium text-ink-soft">前置依赖（kp_closure 祖先链，最多 3 层）</p>
              <ul class="flex flex-wrap gap-1.5">
                <li v-if="!ancestors.length" class="text-[12px] text-muted">暂无前置依赖（GET /api/kp/{id}/ancestors）</li>
                <li v-for="anc in ancestors" :key="anc.kpId" class="chip bg-[#eef2f8] text-sky">
                  {{ anc.name }}
                  <button type="button" class="ml-1 text-[11px] text-sky/70 hover:text-accent" :aria-label="`移除 ${anc.name}`" @click="wip('移除前置依赖')">×</button>
                </li>
              </ul>
              <div class="mt-2 flex gap-2">
                <select class="field h-9 flex-1 text-[12.5px]" aria-label="添加上级考点">
                  <option value="">选择上级考点…</option>
                  <option v-for="row in rows.filter((r) => r.kpId !== activeId)" :key="row.kpId" :value="row.kpId">{{ row.name }}</option>
                </select>
                <button type="button" class="btn btn-ghost h-9" @click="wip('添加前置依赖')">添加</button>
              </div>
            </div>
            <div class="flex flex-wrap items-center gap-2 border-t border-line-2 pt-4">
              <button type="submit" class="btn btn-primary h-9" :disabled="!active">保存考点</button>
              <button type="button" class="btn btn-ghost h-9" :disabled="!active" @click="resetForm">还原</button>
              <span class="text-[11.5px] text-muted">{{ dirty ? '有未保存修改' : '未修改' }}</span>
            </div>
          </form>
        </section>

        <section class="rounded-2xl border border-line bg-white p-5">
          <h3 class="text-[14.5px] font-semibold">保存后的连带影响</h3>
          <ul class="mt-2.5 space-y-2 text-[12.5px] leading-relaxed text-ink-soft">
            <li>· 刷新 <code class="rounded bg-[#f1eee6] px-1 py-0.5">cache:heatmap:{examType}</code>，避免前台读到旧考频</li>
            <li>· 下次离线跑批按新 summary 切片重建 Qdrant 语料</li>
            <li>· 缩小 applicable_exams 时，被移除科类的用户计划与复习排期由 Java 重新评估</li>
            <li>· 写操作记审计：actor / kp_id / 变更前后快照</li>
          </ul>
        </section>
      </aside>
    </div>
  </div>
</template>
