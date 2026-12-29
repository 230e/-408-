<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { adminApi, aiApi } from '../api'
import { useAuthStore } from '../stores/auth'
import { toast, wip } from '../utils/toast'

const auth = useAuthStore()
const rebuilding = ref(false)
const latestRun = ref<any>(null)
const aiInfo = computed<any>(() => health.value?.aiService || {})

async function rebuildIndex() {
  if (rebuilding.value) return
  rebuilding.value = true
  try {
    const res = await adminApi.rebuildIndex()
    toast(`向量索引重建完成：${res?.docs ?? 0} 篇文档，耗时 ${res?.durationMs ?? 0} ms`)
    await loadHealth()
  } catch (error: any) {
    toast(error?.message || '索引重建失败')
  } finally {
    rebuilding.value = false
  }
}

const tau = ref(0.45)
const quota = ref(30)
const pushMax = ref(3)
const pushOn = ref(true)

const exports = ref<any[]>([])
const exportsLoading = ref(true)
const exportsError = ref('')

const health = ref<any>(null)
const healthError = ref('')

const auditType = ref('')

function fmtDateTime(value: any) {
  const s = String(value || '').replace('T', ' ')
  return s ? s.slice(0, 16) : '—'
}

const KIND_LABEL: Record<string, string> = {
  MASTERY_CSV: '学情 CSV',
  REPORT_PDF: '报告 PDF',
  WRONG_BOOK_PDF: '错题 PDF'
}
const EXPORT_STATUS: Record<string, { label: string; cls: string }> = {
  PENDING: { label: '排队中', cls: 'bg-[#f1eee6] text-ink-soft' },
  RUNNING: { label: '生成中', cls: 'bg-[#eef2f8] text-sky' },
  DONE: { label: '有效期内', cls: 'bg-[#e7f1ee] text-teal' },
  FAILED: { label: '生成失败', cls: 'bg-accent/10 text-accent-ink' },
  EXPIRED: { label: '已过期', cls: 'bg-[#fdf3e1] text-[#7a5010]' }
}

function exportStatus(status: string) {
  return EXPORT_STATUS[status] || { label: status || '—', cls: 'bg-[#f1eee6] text-ink-soft' }
}

function fmtSize(bytes: any) {
  if (bytes == null) return '—'
  const n = Number(bytes)
  return n < 1024 ? `${n} B` : `${Math.max(1, Math.round(n / 1024))} KB`
}

function statusOf(part: any) {
  const status = String(part?.status || '').toUpperCase()
  if (status === 'UP') return { label: '正常', cls: 'bg-[#e7f1ee] text-teal' }
  if (status === 'NOT_CONFIGURED') return { label: '未接入', cls: 'bg-[#fdf3e1] text-[#7a5010]' }
  if (!status) return { label: '未知', cls: 'bg-[#f1eee6] text-ink-soft' }
  return { label: '异常', cls: 'bg-accent/10 text-accent-ink' }
}

const readiness = computed(() => {
  if (healthError.value) {
    return [{ name: '后端 SpringBoot 8081', ...statusOf(null), unknown: true }]
  }
  const h = health.value || {}
  return [
    { name: '数据库 MySQL', ...statusOf(h.db) },
    { name: 'Redis', ...statusOf(h.redis) },
    { name: 'AI 服务 FastAPI 8000', ...statusOf(h.aiService) }
  ]
})

async function loadExports() {
  exportsLoading.value = true
  exportsError.value = ''
  try {
    const data = await adminApi.exports()
    exports.value = data?.list || []
  } catch (error: any) {
    exportsError.value = error?.message || '导出队列加载失败'
    exports.value = []
  } finally {
    exportsLoading.value = false
  }
}

async function loadHealth() {
  healthError.value = ''
  try {
    health.value = await adminApi.health()
  } catch (error: any) {
    healthError.value = error?.message || '健康检查失败'
    health.value = null
  }
  try {
    const runs = await aiApi.evalRuns(1, 1)
    latestRun.value = runs?.list?.[0] || null
  } catch {
    latestRun.value = null
  }
}

onMounted(async () => {
  if (!auth.isLoggedIn) return
  try {
    await auth.fetchMe()
  } catch {
    // 401 由 http 层统一处理
  }
  await Promise.all([loadExports(), loadHealth()])
})
</script>

<template>
  <div class="mx-auto max-w-[1240px] px-7 py-6">
    <!-- AI 运营 -->
    <section class="rounded-2xl border border-line bg-white p-5">
      <div class="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h2 class="font-serif text-[19px] font-semibold">AI 运营</h2>
          <p class="mt-0.5 text-[12.5px] text-muted">全部为动态配置，改完立即生效并记审计；评估门控未通过时禁止发布 prompt。</p>
        </div>
        <router-link to="/admin/eval" class="btn btn-ghost h-9">查看评估仪表盘</router-link>
      </div>

      <div class="mt-4 grid gap-4 lg:grid-cols-2 xl:grid-cols-3">
        <div class="rounded-xl border border-line-2 p-4">
          <p class="text-[12px] font-medium text-ink-soft">LLM 供应商（双供应商可切换）</p>
          <div class="mt-3 flex items-center gap-2">
            <div class="flex flex-1 items-center gap-2 rounded-lg border border-ink bg-[#faf8f2] px-3 py-2 text-[13px]">
              <span class="size-2 rounded-full bg-teal"></span>主：DeepSeek（OpenAI 兼容端点）
            </div>
          </div>
          <p class="mt-2 text-[12px] text-muted">
            当前模型 <code class="rounded bg-[#f1eee6] px-1.5 py-0.5">{{ aiInfo.model || '—' }}</code> · 密钥{{ aiInfo.keyConfigured ? '已配置' : '未配置' }} · 备选通义千问（熔断切换建设中）
          </p>
          <button type="button" class="btn btn-ghost mt-3 h-8 px-3 text-[12.5px]" @click="wip('切换主备供应商')">切换主备供应商</button>
        </div>

        <div class="rounded-xl border border-line-2 p-4">
          <div class="flex items-center justify-between">
            <label for="tau" class="text-[12px] font-medium text-ink-soft">拒答阈值 τ（最大相似度低于此值不生成）</label>
            <span class="tabular text-[13px] font-semibold">{{ tau.toFixed(2) }}</span>
          </div>
          <input id="tau" v-model.number="tau" type="range" min="0.35" max="0.55" step="0.01" class="mt-4 w-full accent-[#c2402a]" />
          <div class="mt-1 flex justify-between text-[11px] text-muted"><span>0.35 更宽松</span><span>0.55 更保守</span></div>
          <p class="mt-2 text-[12px] text-muted">改动后需在 golden set 上重跑「拒答准确率」再发布。</p>
        </div>

        <div class="rounded-xl border border-line-2 p-4">
          <p class="text-[12px] font-medium text-ink-soft">配额与限流</p>
          <div class="mt-3 grid grid-cols-2 gap-3">
            <div>
              <label for="quota" class="mb-1.5 block text-[11.5px] text-muted">每用户 AI 日配额</label>
              <input id="quota" v-model.number="quota" type="number" min="5" max="100" class="field h-9" />
            </div>
            <div>
              <label for="pushmax" class="mb-1.5 block text-[11.5px] text-muted">每日主动推送上限</label>
              <input id="pushmax" v-model.number="pushMax" type="number" min="0" max="5" class="field h-9" />
            </div>
          </div>
          <label class="mt-3 inline-flex cursor-pointer items-center gap-2 text-[12.5px] text-ink-soft">
            <input v-model="pushOn" type="checkbox" class="size-4 accent-[#c2402a]" @change="wip('事件驱动主动推送')" />开启事件驱动主动推送
          </label>
          <p class="mt-2 text-[11.5px] text-muted">同一事件当天幂等去重（SETNX TTL 24h）；关闭后仅保留站内规则模板提醒。</p>
        </div>
      </div>

      <div class="mt-4 flex flex-wrap items-center gap-3 border-t border-line-2 pt-4">
        <button type="button" class="btn btn-primary h-9" @click="wip('保存运营配置')">保存运营配置</button>
        <button type="button" class="btn btn-ghost h-9" :disabled="rebuilding" @click="rebuildIndex">
          {{ rebuilding ? '索引重建中…' : '重建向量索引' }}
        </button>
        <span class="text-[12px] text-muted">
          当前 prompt_version <code class="rounded bg-[#f1eee6] px-1.5 py-0.5">{{ aiInfo.promptVersion || '—' }}</code> ·
          最新 eval_run <b class="font-medium">{{ latestRun ? `#${latestRun.id}（${latestRun.passed ? '通过' : '未通过'}）` : '—' }}</b> ·
          语料 <code class="rounded bg-[#f1eee6] px-1.5 py-0.5">{{ aiInfo.corpus?.docs ?? 0 }}</code> 篇 · 单次对话成本上限 ¥0.05
        </span>
      </div>
    </section>

    <!-- 导出队列 -->
    <section id="exports" class="mt-5 rounded-2xl border border-line bg-white">
      <div class="flex flex-wrap items-end justify-between gap-3 px-5 py-4">
        <div>
          <h3 class="text-[14.5px] font-semibold">导出任务队列（export_task）</h3>
          <p class="mt-0.5 text-[12px] text-muted">数据来源 GET /api/admin/exports；文件走一次性下载令牌、默认 24h 过期，只导出本人数据。</p>
        </div>
        <button type="button" class="btn btn-ghost h-8 px-3 text-[12.5px]" @click="wip('清理过期导出任务')">立即清理过期任务</button>
      </div>
      <div class="overflow-x-auto">
        <table class="tbl">
          <thead>
            <tr><th>任务号</th><th>类型</th><th>用户</th><th>状态</th><th>文件</th><th>过期时间</th><th></th></tr>
          </thead>
          <tbody>
            <tr v-if="exportsLoading">
              <td colspan="7" class="py-8 text-center text-[12.5px] text-muted">加载中…</td>
            </tr>
            <tr v-else-if="exportsError">
              <td colspan="7" class="py-8 text-center text-[12.5px] text-accent-ink">{{ exportsError }}</td>
            </tr>
            <tr v-else-if="!exports.length">
              <td colspan="7" class="py-8 text-center text-[12.5px] text-muted">暂无导出任务。</td>
            </tr>
            <tr v-for="row in exports" v-else :key="row.id">
              <td class="tabular font-medium">#E-{{ row.id }}</td>
              <td>{{ KIND_LABEL[row.kind] || row.kind }}</td>
              <td class="text-ink-soft">{{ row.userLabel }}</td>
              <td><span class="chip" :class="exportStatus(row.status).cls">{{ exportStatus(row.status).label }}</span></td>
              <td class="tabular text-muted">{{ fmtSize(row.fileSize) }}</td>
              <td class="tabular text-muted">{{ fmtDateTime(row.expireAt) }}</td>
              <td class="whitespace-nowrap text-right text-[12.5px]"><span class="text-muted">只读</span></td>
            </tr>
          </tbody>
        </table>
      </div>
      <p class="border-t border-line-2 px-5 py-3 text-[11.5px] leading-relaxed text-muted">状态由服务端维护（PENDING / RUNNING / DONE / FAILED / EXPIRED）；到期任务由定时任务标记 EXPIRED 并删除文件。</p>
    </section>

    <div class="mt-5 grid gap-5 xl:grid-cols-[minmax(0,1.4fr)_minmax(0,0.6fr)]">
      <!-- 审计日志 -->
      <section id="audit" class="min-w-0 rounded-2xl border border-line bg-white">
        <div class="flex flex-wrap items-end justify-between gap-3 px-5 py-4">
          <div>
            <h3 class="text-[14.5px] font-semibold">审计日志</h3>
            <p class="mt-0.5 text-[12px] text-muted">登录成功 / 失败、验证码异常、题库导入、配额超限、AI 拒答、后台写操作、计划重排异常</p>
          </div>
          <div class="flex items-center gap-2">
            <label class="sr-only" for="audit-type">按事件类型筛选</label>
            <select id="audit-type" v-model="auditType" class="field h-9 w-[168px] text-[12.5px]">
              <option value="">全部事件</option>
              <option value="AUTH">登录 / 验证码</option>
              <option value="IMPORT">题库导入</option>
              <option value="QUOTA">配额超限</option>
              <option value="AI">AI 拒答</option>
              <option value="ADMIN">后台写操作</option>
              <option value="SYSTEM">定时任务 / 清理</option>
            </select>
          </div>
        </div>
        <div class="overflow-x-auto">
          <table class="tbl">
            <thead><tr><th>时间</th><th>主体</th><th>类型</th><th>事件</th><th>对象</th><th>结果</th></tr></thead>
            <tbody>
              <tr>
                <td colspan="6" class="py-10 text-center text-[13px] text-muted">
                  暂无审计数据：审计表本期未接入，后台写操作日志待补。
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <p class="border-t border-line-2 px-5 py-3 text-[11.5px] leading-relaxed text-muted">日志脱敏：邮箱与手机号掩码，可用 user_id 反查；留存周期与合规要求一致。</p>
      </section>

      <!-- 依赖就绪度 -->
      <aside class="min-w-0 space-y-5">
        <section class="rounded-2xl border border-line bg-white p-5">
          <h3 class="text-[14px] font-semibold">容器与依赖就绪度</h3>
          <ul class="mt-3 space-y-2.5 text-[12.5px]">
            <li v-for="item in readiness" :key="item.name" class="flex items-center justify-between">
              <span>{{ item.name }}</span>
              <span class="chip" :class="item.cls">{{ item.label }}</span>
            </li>
          </ul>
          <p v-if="healthError" class="mt-2 text-[11.5px] text-accent-ink">健康检查失败：{{ healthError }}</p>
          <p class="mt-3 text-[11.5px] leading-relaxed text-muted">
            数据来源 GET /api/admin/health；AI 服务状态 {{ aiInfo.status || '—' }}（Qdrant {{ aiInfo.qdrant || '—' }}）；AI 服务不可用时降级：不影响刷题、错题与计划主链路。
          </p>
          <div class="mt-3 rounded-xl bg-[#faf8f2] px-3 py-2.5 text-[12px] leading-relaxed text-ink-soft">
            <p><b class="font-medium">SSE 代理约束</b>：<code class="rounded bg-white px-1 py-0.5">/api/ai/</code> 必须 <code class="rounded bg-white px-1 py-0.5">proxy_buffering off</code> + <code class="rounded bg-white px-1 py-0.5">proxy_read_timeout 300s</code></p>
            <p class="mt-1.5"><b class="font-medium">内部接口</b>：<code class="rounded bg-white px-1 py-0.5">/api/internal/**</code> 对外 deny all</p>
          </div>
        </section>

        <section class="rounded-2xl bg-ink p-5 text-white">
          <p class="text-[11.5px] tracking-[0.16em] text-white/45">发布前 BLOCKER 检查</p>
          <ul class="mt-2.5 space-y-2 text-[12.5px] leading-relaxed text-white/75">
            <li>· ICP 备案与公安备案号已配置</li>
            <li>· LLM 账号与密钥就绪（双供应商）</li>
            <li>· eval_run 门控通过率 100%</li>
            <li>· 备份与恢复演练完成（mysqldump + 卷快照）</li>
          </ul>
        </section>
      </aside>
    </div>
  </div>
</template>
