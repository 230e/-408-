<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { Icon } from '@iconify/vue'
import { aiApi } from '../api'
import { toast } from '../utils/toast'

const discipline = [
  '小样本容易过拟合：不拿 20 条测试集的提升当结论',
  'LLM-as-judge 自身有偏差：叠 100 题人工抽检校准',
  '不为刷 Faithfulness 让回答只复述检索内容（会牺牲 Answer Relevancy）',
  '每条对外数字必须附「测试集 N 条 / 内测 M 人 / K 周」'
]

const METRIC_META: Record<string, { label: string; threshold?: number; percent?: boolean }> = {
  faithfulness: { label: 'Faithfulness', threshold: 0.85 },
  answerRelevancy: { label: 'Answer Relevancy', threshold: 0.80 },
  contextPrecision: { label: 'Context Precision', threshold: 0.75 },
  retrievalHitRate: { label: '检索命中率' },
  avgLatencyMs: { label: '平均耗时（ms）' },
  costTotal: { label: '估算成本（¥）' }
}

const runs = ref<any[]>([])
const loading = ref(true)
const error = ref('')
const running = ref(false)
const selectedId = ref<number | null>(null)
const detail = ref<any>(null)
const samples = ref<any[]>([])
const failedOnly = ref(false)
const sampleLoading = ref(false)

const latest = computed<any | null>(() => runs.value[0] || null)
const metrics = computed<Record<string, any>>(() => latest.value?.metricsJson || {})
const metricCards = computed(() =>
  Object.entries(METRIC_META)
    .filter(([key]) => metrics.value[key] !== undefined)
    .map(([key, meta]) => {
      const value = Number(metrics.value[key])
      const passed = meta.threshold === undefined ? null : value >= meta.threshold
      return {
        key,
        label: meta.label,
        value: meta.threshold === undefined ? (key === 'avgLatencyMs' ? `${value}` : `${value}`) : value.toFixed(2),
        threshold: meta.threshold,
        passed
      }
    })
)

function fmtTime(value: any) {
  const s = String(value || '').replace('T', ' ')
  return s ? s.slice(0, 16) : '—'
}

async function selectRun(id: number) {
  selectedId.value = id
  detail.value = null
  samples.value = []
  try {
    detail.value = await aiApi.evalRunDetail(id)
    sampleLoading.value = true
    samples.value = (await aiApi.evalSamples(id, failedOnly.value)) || []
  } catch (e: any) {
    toast(e?.message || '评估详情加载失败')
  } finally {
    sampleLoading.value = false
  }
}

async function toggleFailed() {
  if (!selectedId.value) return
  sampleLoading.value = true
  try {
    samples.value = (await aiApi.evalSamples(selectedId.value, failedOnly.value)) || []
  } catch (e: any) {
    toast(e?.message || '样例加载失败')
  } finally {
    sampleLoading.value = false
  }
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const data = await aiApi.evalRuns(1, 20)
    runs.value = data?.list || []
    if (runs.value.length) {
      await selectRun(Number(runs.value[0].id))
    }
  } catch (e: any) {
    error.value = e?.message || '评估数据加载失败'
    runs.value = []
  } finally {
    loading.value = false
  }
}

async function runEval() {
  if (running.value) return
  running.value = true
  try {
    const res = await aiApi.evalRun()
    toast(`评估跑批完成：run #${res?.runId ?? '—'}，门控${res?.passed ? '通过' : '未通过'}`)
    await load()
  } catch (e: any) {
    toast(e?.message || '评估跑批失败')
  } finally {
    running.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="mx-auto max-w-[1240px] px-7 py-6">
    <section class="rounded-2xl border border-line bg-white p-5">
      <div class="flex flex-wrap items-end justify-between gap-4">
        <div>
          <p class="text-[11.5px] tracking-[0.2em] text-muted">EVAL DASHBOARD · 仅 ADMIN 可见</p>
          <h2 class="mt-1.5 font-serif text-[22px] font-semibold">智能体评估与门控</h2>
          <p class="mt-1 text-[13px] text-muted">
            数据来源 <code class="rounded bg-[#f1eee6] px-1.5 py-0.5 text-[12px]">GET /api/ai/eval/runs</code>；改 prompt / 更新语料 / 调检索参数后由 CI 自动跑固定集并与上一版对比。
          </p>
        </div>
        <div class="rounded-xl bg-[#fdf5f2] px-4 py-3 text-[12px] leading-relaxed text-accent-ink">
          <b class="font-medium">读数说明</b>：本页数值由 <code class="rounded bg-white/70 px-1 py-0.5">eval_run</code> 实测填充，并附「golden set N 条 / 内测 M 人 / K 周」口径；未跑出来的指标只写目标值。
        </div>
      </div>

      <div class="mt-4 flex flex-wrap gap-x-6 gap-y-2 border-t border-line-2 pt-3.5 text-[12.5px] text-ink-soft">
        <span>golden set <b class="tabular font-medium text-ink">{{ latest?.sampleCount ?? '—' }}</b> 条</span>
        <span>覆盖数一 / 二 / 三 · 选择 / 填空 / 解答 · LaTeX 与口语问法 · 应拒答越界问法</span>
        <span>最近运行 <b class="tabular font-medium text-ink">{{ fmtTime(latest?.createdAt) }}</b></span>
        <span>git_sha <code class="rounded bg-[#f1eee6] px-1 py-0.5">{{ latest?.gitSha || '—' }}</code></span>
        <span>prompt <code class="rounded bg-[#f1eee6] px-1 py-0.5">{{ latest?.promptVersion || '—' }}</code> · 语料 <code class="rounded bg-[#f1eee6] px-1 py-0.5">{{ latest?.corpusVersion || '—' }}</code></span>
      </div>
    </section>

    <section class="mt-5 grid gap-5 xl:grid-cols-[minmax(0,1.35fr)_minmax(0,0.65fr)]">
      <div class="rounded-2xl border border-line bg-white p-5">
        <div class="flex flex-wrap items-end justify-between gap-3">
          <div>
            <h3 class="text-[14.5px] font-semibold">门控指标与版本对比</h3>
            <p class="mt-0.5 text-[12px] text-muted">门控阈值：Faithfulness ≥ 0.85 · Answer Relevancy ≥ 0.80 · Context Precision ≥ 0.75；任一未达标则本次运行 passed=false。</p>
          </div>
          <button type="button" class="btn btn-ghost h-8 px-3 text-[12.5px]" :disabled="running" @click="runEval">
            <Icon icon="lucide:play" class="text-[14px]" aria-hidden="true" />{{ running ? '评估运行中…' : '重新运行评估' }}
          </button>
        </div>

        <div v-if="loading" class="mt-6 rounded-2xl border border-dashed border-line bg-[#faf8f2] px-6 py-12 text-center text-[12.5px] text-muted">加载中…</div>

        <div v-else-if="error" class="mt-6 rounded-2xl border border-dashed border-line bg-[#faf8f2] px-6 py-12 text-center text-[12.5px] text-accent-ink">{{ error }}</div>

        <div v-else-if="!runs.length" class="mt-6 flex flex-col items-center justify-center rounded-2xl border border-dashed border-line bg-[#faf8f2] px-6 py-12 text-center">
          <span class="grid size-12 place-items-center rounded-2xl bg-white text-muted shadow-sm"><Icon icon="lucide:chart-column" class="text-[22px]" aria-hidden="true" /></span>
          <h4 class="mt-4 font-serif text-[17px] font-semibold">评估数据尚未生成</h4>
          <p class="mt-2 max-w-[460px] text-[12.5px] leading-relaxed text-ink-soft">
            点击右上角「重新运行评估」调用 <code class="rounded bg-[#f1eee6] px-1.5 py-0.5 text-[12px]">POST /api/ai/eval/run</code>，在题库 golden set 上实测 Faithfulness、Answer Relevancy、Context Precision 与检索命中率，结果落 eval_run / eval_sample。
          </p>
          <div class="mt-5 flex flex-wrap justify-center gap-2">
            <button type="button" class="btn btn-primary h-9" :disabled="running" @click="runEval">{{ running ? '评估运行中…' : '运行评估' }}</button>
            <router-link to="/tutor" class="btn btn-ghost h-9">查看 AI 专属解答</router-link>
          </div>
        </div>

        <template v-else>
          <!-- 指标卡 -->
          <div class="mt-4 grid gap-3 sm:grid-cols-3">
            <div v-for="card in metricCards" :key="card.key" class="rounded-xl border border-line-2 px-3.5 py-3">
              <p class="text-[11.5px] text-muted">{{ card.label }}</p>
              <p class="mt-1 flex items-baseline gap-2">
                <span class="tabular text-[20px] font-semibold text-ink">{{ card.value }}</span>
                <span v-if="card.passed !== null" class="chip" :class="card.passed ? 'bg-[#e7f1ee] text-teal' : 'bg-accent/10 text-accent-ink'">
                  {{ card.passed ? '达标' : '未达标' }} · 阈值 {{ card.threshold }}
                </span>
              </p>
            </div>
          </div>
          <p v-if="latest" class="mt-3 text-[12px] text-muted">
            最近一次运行 #{{ latest.id }}：样本 {{ latest.metricsJson?.passedSamples ?? 0 }} / {{ latest.sampleCount }} 通过，门控
            <b :class="latest.passed ? 'text-teal' : 'text-accent-ink'">{{ latest.passed ? '通过' : '未通过' }}</b>。
          </p>

          <!-- 运行历史 -->
          <div class="mt-4 overflow-x-auto rounded-xl border border-line-2">
            <table class="tbl">
              <thead>
                <tr><th>运行</th><th>时间</th><th>模型 / prompt</th><th>Faithfulness</th><th>Relevancy</th><th>Context P.</th><th>门控</th></tr>
              </thead>
              <tbody>
                <tr v-for="run in runs" :key="run.id" class="cursor-pointer" :class="Number(run.id) === selectedId ? 'bg-[#fbfaf6]' : ''" @click="selectRun(Number(run.id))">
                  <td class="tabular font-medium">#{{ run.id }}</td>
                  <td class="tabular text-muted">{{ fmtTime(run.createdAt) }}</td>
                  <td class="text-[12px] text-ink-soft">{{ run.model }} · {{ run.promptVersion }}</td>
                  <td class="tabular">{{ Number(run.metricsJson?.faithfulness ?? 0).toFixed(2) }}</td>
                  <td class="tabular">{{ Number(run.metricsJson?.answerRelevancy ?? 0).toFixed(2) }}</td>
                  <td class="tabular">{{ Number(run.metricsJson?.contextPrecision ?? 0).toFixed(2) }}</td>
                  <td><span class="chip" :class="run.passed ? 'bg-[#e7f1ee] text-teal' : 'bg-accent/10 text-accent-ink'">{{ run.passed ? '通过' : '未通过' }}</span></td>
                </tr>
              </tbody>
            </table>
          </div>

          <!-- 选中运行的门控对比与样本 -->
          <div v-if="detail" class="mt-4">
            <div class="flex flex-wrap items-center justify-between gap-2">
              <h4 class="text-[13.5px] font-semibold">运行 #{{ detail.id }} 门控对比与样本抽检</h4>
              <label class="inline-flex cursor-pointer items-center gap-2 text-[12px] text-ink-soft">
                <input v-model="failedOnly" type="checkbox" class="size-4 accent-[#c2402a]" @change="toggleFailed" />只看失败样例
              </label>
            </div>
            <div class="mt-2 flex flex-wrap gap-2">
              <span v-for="gate in detail.gates" :key="gate.metric" class="chip" :class="gate.passed ? 'bg-[#e7f1ee] text-teal' : 'bg-accent/10 text-accent-ink'">
                {{ METRIC_META[gate.metric]?.label || gate.metric }} {{ Number(gate.value ?? 0).toFixed(2) }} / {{ gate.threshold }}
              </span>
            </div>
            <div class="mt-2.5 max-h-[300px] space-y-2 overflow-y-auto">
              <p v-if="sampleLoading" class="py-4 text-center text-[12px] text-muted">加载中…</p>
              <p v-else-if="!samples.length" class="py-4 text-center text-[12px] text-muted">{{ failedOnly ? '没有失败样例。' : '暂无样本。' }}</p>
              <div v-for="sample in samples" v-else :key="sample.id" class="rounded-xl border border-line-2 px-3.5 py-3">
                <div class="flex flex-wrap items-center gap-2">
                  <b class="text-[12.5px]">{{ sample.goldenId }}</b>
                  <span class="chip" :class="sample.failed ? 'bg-accent/10 text-accent-ink' : 'bg-[#e7f1ee] text-teal'">{{ sample.failed ? '未通过' : '通过' }}</span>
                  <span class="text-[11.5px] text-muted">耗时 {{ sample.latencyMs }} ms · 引用 {{ (() => { try { return JSON.parse(sample.citations || '[]').join(', ') || '无' } catch { return sample.citations || '无' } })() }}</span>
                </div>
                <p class="mt-1.5 text-[12px] text-ink-soft">{{ sample.query }}</p>
                <p class="mt-1 line-clamp-3 text-[12px] leading-relaxed text-muted">{{ sample.answer }}</p>
              </div>
            </div>
          </div>
        </template>
      </div>

      <div class="rounded-2xl bg-ink p-5 text-white">
        <p class="text-[11.5px] tracking-[0.16em] text-white/45">评测纪律</p>
        <ul class="mt-2.5 space-y-2 text-[12.5px] leading-relaxed text-white/75">
          <li v-for="item in discipline" :key="item">· {{ item }}</li>
        </ul>
      </div>
    </section>
  </div>
</template>
