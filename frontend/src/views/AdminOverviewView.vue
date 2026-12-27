<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { adminApi, questionApi } from '../api'
import { useAuthStore } from '../stores/auth'

const auth = useAuthStore()

const loading = ref(true)
const questionTotal = ref<number | null>(null)
const scoreMissingCount = ref<number | null>(null)
const correctedCount = ref<number | null>(null)
const health = ref<any>(null)
const batches = ref<any[]>([])
const batchTotal = ref(0)

const dbStatus = computed(() => health.value?.db?.status || '—')
const redisStatus = computed(() => health.value?.redis?.status || '—')
const userCount = computed(() => (health.value?.db?.userCount == null ? '—' : String(health.value.db.userCount)))
const latestBatch = computed(() => batches.value[0] || null)

const STATUS_META: Record<string, { label: string; cls: string; index: string }> = {
  SUCCESS: { label: 'SUCCESS', cls: 'bg-[#e7f1ee] text-teal', index: '已入库' },
  REJECTED: { label: 'REJECTED', cls: 'bg-accent/10 text-accent-ink', index: '未落库' },
  PARTIAL: { label: 'PARTIAL', cls: 'bg-[#fdf3e1] text-[#7a5010]', index: '部分入库' },
  RUNNING: { label: 'RUNNING', cls: 'bg-[#eef2f8] text-sky', index: '处理中' }
}

function statusMeta(status?: string) {
  return STATUS_META[String(status || '')] || { label: String(status || '—'), cls: 'bg-[#f1eee6] text-ink-soft', index: '—' }
}

function formatTime(value: any) {
  const text = String(value || '')
  return text ? text.slice(0, 16).replace('T', ' ') : '—'
}

async function load() {
  loading.value = true
  const results = await Promise.allSettled([
    questionApi.list({ page: 1, size: 1 }),
    questionApi.list({ page: 1, size: 1, scoreMissing: true }),
    questionApi.list({ page: 1, size: 1, corrected: true }),
    adminApi.health(),
    adminApi.batches(1, 8)
  ])
  questionTotal.value = results[0].status === 'fulfilled' ? Number((results[0].value as any)?.total ?? 0) : null
  scoreMissingCount.value = results[1].status === 'fulfilled' ? Number((results[1].value as any)?.total ?? 0) : null
  correctedCount.value = results[2].status === 'fulfilled' ? Number((results[2].value as any)?.total ?? 0) : null
  health.value = results[3].status === 'fulfilled' ? results[3].value : null
  if (results[4].status === 'fulfilled') {
    batches.value = (results[4].value as any)?.list || []
    batchTotal.value = Number((results[4].value as any)?.total || 0)
  } else {
    batches.value = []
    batchTotal.value = 0
  }
  loading.value = false
}

onMounted(load)
</script>

<template>
  <div class="mx-auto max-w-[1240px] px-7 py-6">
    <!-- 身份与范围提示 -->
    <section class="flex flex-wrap items-center gap-x-4 gap-y-2 rounded-2xl border border-line bg-white px-5 py-3.5">
      <span class="chip bg-ink text-white">ADMIN</span>
      <p class="min-w-0 flex-1 text-[12.5px] leading-relaxed text-ink-soft">
        后台只做三件事：<b class="font-medium text-ink">题库与内容纠错</b>、<b class="font-medium text-ink">考点与考频口径</b>、<b class="font-medium text-ink">运营与审计</b>。所有写操作记审计日志；/api/internal/** 仅容器网络可达。
      </p>
      <router-link to="/home" class="btn btn-ghost h-8 px-3 text-[12.5px]">返回前台</router-link>
    </section>

    <!-- KPI -->
    <section class="mt-5 grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
      <div class="rounded-2xl border border-line bg-white p-5">
        <div class="flex items-center justify-between"><p class="text-[12px] text-muted">题库总量</p><span class="chip bg-[#f1eee6] text-ink-soft">2009—2026</span></div>
        <p class="tabular mt-2 font-serif text-[32px] font-semibold leading-none">
          {{ questionTotal == null ? '—' : questionTotal.toLocaleString() }}<span class="text-[14px] font-normal text-muted"> 题</span>
        </p>
        <p class="mt-3 text-[12px] text-ink-soft">解析均为本站原创 · 数一 / 二 / 三已按大纲隔离</p>
      </div>
      <div class="rounded-2xl border border-line bg-white p-5">
        <div class="flex items-center justify-between">
          <p class="text-[12px] text-muted">注册用户</p>
          <span class="chip" :class="dbStatus === 'UP' ? 'bg-[#e7f1ee] text-teal' : 'bg-accent/10 text-accent-ink'">DB {{ dbStatus }}</span>
        </div>
        <p class="tabular mt-2 font-serif text-[32px] font-semibold leading-none">{{ userCount }}</p>
        <p class="mt-3 text-[12px] text-ink-soft">Redis {{ redisStatus }} · 公益站，无付费</p>
      </div>
      <div class="rounded-2xl border border-line bg-white p-5">
        <div class="flex items-center justify-between"><p class="text-[12px] text-muted">待处理纠错工单</p><span class="chip bg-[#f1eee6] text-ink-soft">未接入</span></div>
        <p class="tabular mt-2 font-serif text-[32px] font-semibold leading-none text-muted">—</p>
        <p class="mt-3 text-[12px] text-ink-soft">答案 / 解析录错会污染一批用户的 correct 与 mastery</p>
      </div>
      <div class="rounded-2xl border border-line bg-white p-5">
        <div class="flex items-center justify-between"><p class="text-[12px] text-muted">今日 AI 调用</p><span class="chip bg-[#f1eee6] text-ink-soft">未接入</span></div>
        <p class="tabular mt-2 font-serif text-[32px] font-semibold leading-none text-muted">—</p>
        <p class="mt-3 text-[12px] text-ink-soft">AI 服务本期未接入，前台智能体入口建设中</p>
      </div>
    </section>

    <!-- 待办队列 -->
    <section class="mt-5" aria-labelledby="todo-title">
      <div class="flex items-end justify-between">
        <div>
          <h2 id="todo-title" class="font-serif text-[19px] font-semibold">待办队列</h2>
          <p class="mt-1 text-[12.5px] text-muted">按影响面排序：先处理会写错学情的，再处理内容补录与队列积压。</p>
        </div>
      </div>
      <div class="mt-3 grid gap-4 lg:grid-cols-3">
        <article class="flex flex-col rounded-2xl border border-line bg-white p-5">
          <div class="flex items-center gap-2">
            <span class="chip bg-accent/10 text-accent-ink">CORRECTION_TICKET</span>
            <span class="ml-auto text-[11.5px] text-muted">未接入</span>
          </div>
          <h3 class="mt-3 text-[15px] font-semibold">内容纠错工单 0 条待核实</h3>
          <p class="mt-2 text-[12.5px] leading-relaxed text-ink-soft">纠错闭环模块尚未接入；后台接口与页面待建设。题库题目仍可在题库管理中查看版本与答案。</p>
          <div class="mt-4 flex items-center gap-2">
            <router-link to="/admin/questions" class="btn btn-primary h-9">进入题库管理</router-link>
            <span class="text-[11.5px] text-muted">更正后回放重算 mastery</span>
          </div>
        </article>

        <article class="flex flex-col rounded-2xl border border-line bg-white p-5">
          <div class="flex items-center gap-2">
            <span class="chip bg-[#fdf3e1] text-[#7a5010]">IMPORT_BATCH</span>
            <span class="ml-auto text-[11.5px] text-muted">{{ latestBatch ? formatTime(latestBatch.createdAt) : '暂无批次' }}</span>
          </div>
          <h3 class="mt-3 text-[15px] font-semibold">
            {{ latestBatch ? `导入批次 #B-${latestBatch.id} ${statusMeta(latestBatch.status).label}` : '还没有导入批次' }}
          </h3>
          <p class="mt-2 text-[12.5px] leading-relaxed text-ink-soft">
            <template v-if="latestBatch">
              {{ latestBatch.fileName }}：{{ latestBatch.total ?? 0 }} 行中成功 {{ latestBatch.success ?? 0 }}、失败 {{ latestBatch.failed ?? 0 }}。
            </template>
            <template v-else>到题库管理导入题源源格式 JSON，批次会在这里留痕。</template>
          </p>
          <div class="mt-4 flex items-center gap-2">
            <router-link to="/admin/questions#import" class="btn btn-ghost h-9">查看失败行</router-link>
            <span class="text-[11.5px] text-muted">修复后重新选择文件导入</span>
          </div>
        </article>

        <article class="flex flex-col rounded-2xl border border-line bg-white p-5">
          <div class="flex items-center gap-2">
            <span class="chip bg-[#eef2f8] text-sky">EXPORT_BACKLOG</span>
            <span class="ml-auto text-[11.5px] text-muted">未接入</span>
          </div>
          <h3 class="mt-3 text-[15px] font-semibold">导出任务队列 0 个待执行</h3>
          <p class="mt-2 text-[12.5px] leading-relaxed text-ink-soft">导出模块尚未接入；过期文件默认 24h 由定时任务清理。</p>
          <div class="mt-4 flex items-center gap-2">
            <button type="button" class="btn btn-ghost h-9" disabled>查看队列</button>
            <span class="text-[11.5px] text-muted">一次性下载令牌</span>
          </div>
        </article>
      </div>
    </section>

    <div class="mt-5 grid gap-5 xl:grid-cols-[minmax(0,1.35fr)_minmax(0,0.65fr)]">
      <div class="min-w-0 space-y-5">
        <!-- 活跃趋势 -->
        <section class="rounded-2xl border border-line bg-white p-5">
          <div class="flex flex-wrap items-end justify-between gap-3">
            <div>
              <h3 class="text-[14.5px] font-semibold">近 7 日新增用户与日活</h3>
              <p class="mt-0.5 text-[12px] text-muted">口径：注册即计入新增；日活 = 当日有 attempt / chat 任一行为</p>
            </div>
            <span class="chip bg-[#f1eee6] text-ink-soft">统计接口未接入</span>
          </div>
          <div class="mt-2 flex h-[210px] items-center justify-center rounded-xl border border-dashed border-line text-[12.5px] text-muted" role="img" aria-label="活跃趋势暂无数据">
            暂无活跃趋势数据（后台统计接口未接入）
          </div>
        </section>

        <!-- 导入批次 -->
        <section class="rounded-2xl border border-line bg-white">
          <div class="flex flex-wrap items-end justify-between gap-3 px-5 py-4">
            <div>
              <h3 class="text-[14.5px] font-semibold">最近导入批次（import_batch）</h3>
              <p class="mt-0.5 text-[12px] text-muted">批次同时用于增量索引标记；只有 ADMIN 能写题库</p>
            </div>
            <router-link to="/admin/questions" class="btn btn-ghost h-8 px-3 text-[12.5px]">进入题库管理</router-link>
          </div>
          <div class="overflow-x-auto">
            <table class="tbl">
              <thead><tr><th>批次</th><th>文件</th><th>操作者</th><th>总数 / 成功 / 失败</th><th>状态</th><th>索引</th></tr></thead>
              <tbody>
                <tr v-for="batch in batches" :key="batch.id">
                  <td class="tabular font-medium">#B-{{ batch.id }}</td>
                  <td>{{ batch.fileName }}</td>
                  <td>用户 #{{ batch.operatorId }}</td>
                  <td class="tabular">{{ batch.total ?? 0 }} / {{ batch.success ?? 0 }} / <b :class="(batch.failed ?? 0) > 0 ? 'text-accent' : ''">{{ batch.failed ?? 0 }}</b></td>
                  <td><span class="chip" :class="statusMeta(batch.status).cls">{{ statusMeta(batch.status).label }}</span></td>
                  <td class="text-ink-soft">{{ statusMeta(batch.status).index }}</td>
                </tr>
                <tr v-if="!batches.length">
                  <td colspan="6" class="py-10 text-center text-[12.5px] text-muted">
                    {{ loading ? '正在加载导入批次…' : '还没有导入批次：到题库管理导入题源 JSON。' }}
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>
      </div>

      <aside class="min-w-0 space-y-5">
        <!-- 内容健康度 -->
        <section class="rounded-2xl border border-line bg-white p-5">
          <div class="flex items-center justify-between">
            <h3 class="text-[14px] font-semibold">内容健康度</h3>
            <router-link to="/admin/questions" class="text-[12px] text-sky hover:underline">去处理</router-link>
          </div>
          <ul class="mt-3 space-y-3 text-[12.5px]">
            <li class="flex items-center justify-between gap-2">
              <span><b class="tabular font-semibold">{{ scoreMissingCount == null ? '—' : scoreMissingCount }}</b> 题 score 为空，热力图 / 模考按题型估算</span>
              <span class="chip bg-[#fdf3e1] text-[#7a5010]">补录</span>
            </li>
            <li class="flex items-center justify-between gap-2">
              <span><b class="tabular font-semibold">{{ correctedCount == null ? '—' : correctedCount }}</b> 题 answer_version ≥ 2（已更正）</span>
              <span class="chip bg-[#eef2f8] text-sky">查记录</span>
            </li>
            <li class="flex items-center justify-between gap-2">
              <span>缺分步解析的解答题 <b class="tabular font-semibold text-muted">—</b></span>
              <span class="chip bg-[#f1eee6] text-ink-soft">未统计</span>
            </li>
            <li class="flex items-center justify-between gap-2">
              <span>缺考点关联的题目 <b class="tabular font-semibold text-muted">—</b></span>
              <span class="chip bg-[#f1eee6] text-ink-soft">未统计</span>
            </li>
          </ul>
          <p class="mt-3 rounded-lg bg-[#faf8f2] px-3 py-2 text-[11.5px] leading-relaxed text-muted">
            估算分值在接口响应里带 <code class="rounded bg-white px-1 py-0.5">scoreEstimated=true</code>，前台页面必须标「估算」角标。
          </p>
        </section>

        <!-- 最近审计 -->
        <section class="rounded-2xl border border-line bg-white p-5">
          <div class="flex items-center justify-between">
            <h3 class="text-[14px] font-semibold">最近审计事件</h3>
            <span class="text-[12px] text-muted">未接入</span>
          </div>
          <p class="mt-3 text-[12.5px] text-muted">审计日志模块尚未接入；导入批次本身已记录操作者与时间。</p>
        </section>

        <!-- 口径提醒 -->
        <section class="rounded-2xl bg-ink p-5 text-white">
          <p class="text-[11.5px] tracking-[0.16em] text-white/45">口径提醒</p>
          <ul class="mt-2.5 space-y-2 text-[12.5px] leading-relaxed text-white/75">
            <li>· <b class="font-medium text-white">question.score</b> 是卷面分值真值</li>
            <li>· <b class="font-medium text-white">knowledge_point.exam_frequency</b> 是历年平均（统计量）</li>
            <li>· 两者不可混用；ROI 公式用 exam_frequency</li>
          </ul>
          <router-link to="/kp" class="btn btn-primary mt-4 h-9 w-full">去考点与考频</router-link>
        </section>
      </aside>
    </div>
  </div>
</template>
