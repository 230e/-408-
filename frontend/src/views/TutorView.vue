<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { Icon } from '@iconify/vue'
import { aiApi, masteryApi } from '../api'
import { useAuthStore } from '../stores/auth'
import { renderLatex } from '../utils/latex'
import { toast } from '../utils/toast'

const auth = useAuthStore()
const route = useRoute()

const EXAM_LABEL: Record<string, string> = { NUM1: '数学一', NUM2: '数学二', NUM3: '数学三' }
const examLabel = computed(() => EXAM_LABEL[auth.examType] || '数学一')
const targetScore = computed(() => auth.profile?.targetScore || 130)
const examDate = computed(() => auth.profile?.examDate || '2027-12-18T08:30:00+08:00')
const daysLeft = computed(() => {
  const diff = new Date(examDate.value).getTime() - Date.now()
  return Math.max(0, Math.ceil(diff / 86400000))
})

/* 会话线程：取真实薄弱考点（mastery），每个考点一条 thread_id = u:{uid}:k:{kpId} */
const masteryRows = ref<any[]>([])
const weakTop = ref<{ kpId: number; kpName: string; p: number }[]>([])
const activeKpId = ref<number | null>(null)
const currentKp = computed(() => weakTop.value.find((item) => item.kpId === activeKpId.value) || weakTop.value[0] || null)
const currentKpLevel = computed(() => {
  const kpId = currentKp.value?.kpId
  const hit = masteryRows.value.find((row) => Number(row.kpId) === kpId)
  return hit ? Math.max(1, Math.min(5, Math.round(Number(hit.p || 0) * 5) + 1)) : 2
})

type TutorMessage = {
  role: 'USER' | 'ASSISTANT'
  content: string
  guideRound?: number
  citations?: string[]
  refused?: boolean
  retrievalMode?: string
}
const messagesByKp = ref<Record<number, TutorMessage[]>>({})
const messages = computed<TutorMessage[]>(() => (currentKp.value ? messagesByKp.value[currentKp.value.kpId] || [] : []))
const lastReply = ref<any>(null)
const sending = ref(false)
const exporting = ref(false)

const guideLabel = (round: number) => {
  if (round <= 1) return { chip: '第 1 轮 · 思路提示', note: '只给方向，不给完整步骤', cls: 'bg-[#f1eee6] text-ink-soft' }
  if (round === 2) return { chip: '第 2 轮 · 分步框架', note: '不填数值', cls: 'bg-[#f1eee6] text-ink-soft' }
  if (round === 3) return { chip: '第 3 轮 · 完整解析', note: '附陷阱与模板', cls: 'bg-[#e7f1ee] text-teal' }
  return { chip: `第 ${round} 轮 · 完整解析`, note: '已完成 3 轮引导', cls: 'bg-[#e7f1ee] text-teal' }
}

function selectThread(kpId: number) {
  activeKpId.value = kpId
  lastReply.value = null
}

/* 长期记忆：真实 /api/ai/memory */
const MEMORY_META: Record<string, { tag: string; cls: string }> = {
  FACT: { tag: '事实', cls: 'bg-[#eef2f8] text-sky' },
  PREFERENCE: { tag: '偏好', cls: 'bg-[#fdf3e1] text-[#7a5010]' },
  STUBBORN_MISTAKE: { tag: '顽固错点', cls: 'bg-accent/10 text-accent-ink' },
  STUBBORN: { tag: '顽固错点', cls: 'bg-accent/10 text-accent-ink' }
}
const memories = ref<any[]>([])
async function loadMemory() {
  try {
    memories.value = (await aiApi.memory()) || []
  } catch {
    memories.value = []
  }
}
async function removeMemory(id: number) {
  try {
    await aiApi.deleteMemory(id)
    toast('已删除这条长期记忆')
    await loadMemory()
  } catch (error: any) {
    toast(error?.message || '删除失败')
  }
}

/* 输入区 */
const inputText = ref('')
const threadMain = ref<HTMLElement | null>(null)
const QUICK_PROMPTS = ['帮我梳理这个考点的解题思路', '这个考点我总做错，常见陷阱有哪些？', '给我一道同类变式题']

async function scrollToBottom() {
  await nextTick()
  if (threadMain.value) {
    threadMain.value.scrollTop = threadMain.value.scrollHeight
  }
}

async function send(text?: string) {
  const value = (text ?? inputText.value).trim()
  if (!value || sending.value) return
  const kp = currentKp.value
  if (!kp) {
    toast('暂无薄弱考点，请先到题号墙做题')
    return
  }
  if (!text) inputText.value = ''
  const list = messagesByKp.value[kp.kpId] || (messagesByKp.value[kp.kpId] = [])
  list.push({ role: 'USER', content: value })
  sending.value = true
  await scrollToBottom()
  try {
    const res = await aiApi.ask({
      kpId: kp.kpId,
      entryPoint: 'KP_MAP',
      message: value,
      threadId: `u:${auth.user?.id ?? 0}:k:${kp.kpId}`
    })
    list.push({
      role: 'ASSISTANT',
      content: res?.hint || '',
      guideRound: Number(res?.guideRound || 1),
      citations: res?.citations || [],
      refused: Boolean(res?.refused),
      retrievalMode: res?.retrievalMode
    })
    lastReply.value = res
  } catch (error: any) {
    list.push({ role: 'ASSISTANT', content: `本次答疑失败：${error?.message || 'AI 服务不可用'}`, guideRound: 0 })
    toast(error?.message || 'AI 答疑失败')
  } finally {
    sending.value = false
    await scrollToBottom()
  }
}

function onKeydown(event: KeyboardEvent) {
  if (event.key === 'Enter' && !event.shiftKey) {
    event.preventDefault()
    send()
  }
}

async function exportNote() {
  const kp = currentKp.value
  if (!kp || exporting.value) return
  exporting.value = true
  try {
    const res = await aiApi.exportNotes({
      kpId: kp.kpId,
      exportType: 'MARKDOWN',
      scope: { includeSteps: true, includePitfalls: true, includePersonalNote: true }
    })
    toast(`已导出「${kp.kpName}」学习笔记（引用 ${res?.citations?.length ?? 0} 条）`)
    if (res?.downloadUrl) window.open(res.downloadUrl, '_blank')
  } catch (error: any) {
    toast(error?.message || '导出笔记失败')
  } finally {
    exporting.value = false
  }
}

const ragHits = computed(() => {
  const cites: string[] = lastReply.value?.citations || []
  const score = lastReply.value?.maxSimilarity ?? 0.62
  return cites.map((code, idx) => ({ name: code, score: Math.max(0.46, score - idx * 0.05), teal: score - idx * 0.05 >= 0.45 }))
})

const tokenBudgets = [
  { label: 'RAG 命中 Top5', pct: 32, color: '#2e5a8f' },
  { label: '题目与解析', pct: 20, color: '#3d4a5c' },
  { label: '系统角色与引导规则', pct: 14, color: '#16202f' },
  { label: '学情快照', pct: 10, color: '#1e6b62' },
  { label: '长期记忆', pct: 9, color: '#b4791a' },
  { label: '对话摘要（Redis）', pct: 8, color: '#c2402a' },
  { label: '输出预留', pct: 7, color: '#bbb4a6' }
]

onMounted(async () => {
  if (!auth.isLoggedIn) return
  try {
    await auth.fetchMe()
  } catch {
    return
  }
  try {
    const rows = await masteryApi.kps()
    masteryRows.value = rows || []
    weakTop.value = (rows || [])
      .filter((row) => Number(row.attemptCount || 0) > 0)
      .sort((a, b) => Number(a.p) - Number(b.p))
      .slice(0, 5)
      .map((row) => ({ kpId: Number(row.kpId), kpName: String(row.kpName), p: Number(row.p || 0) }))
    const queryKp = Number(route.query.kpId || 0)
    const hit = queryKp ? masteryRows.value.find((row) => Number(row.kpId) === queryKp) : null
    if (hit && !weakTop.value.some((item) => item.kpId === queryKp)) {
      weakTop.value.unshift({ kpId: queryKp, kpName: String(hit.kpName), p: Number(hit.p || 0) })
    }
    if (hit) {
      activeKpId.value = queryKp
    } else if (weakTop.value.length) {
      activeKpId.value = weakTop.value[0].kpId
    }
  } catch {
    weakTop.value = []
  }
  await loadMemory()
})
</script>

<template>
  <div class="grid h-full min-h-0 grid-cols-1 xl:grid-cols-[236px_minmax(0,1fr)_326px]">
    <!-- 会话与记忆 -->
    <aside class="hidden min-h-0 flex-col overflow-y-auto border-r border-line bg-white/70 xl:flex" aria-label="会话与长期记忆">
      <div class="p-4">
        <router-link to="/practice" class="btn btn-primary h-9 w-full text-[13px]">
          <Icon icon="lucide:plus" class="text-[15px]" aria-hidden="true" />从题目新建提问
        </router-link>
        <p class="mt-2 text-[11.5px] leading-relaxed text-muted">四个入口共用同一条链路：刷题页 / 考点页 / 错题本 / 题号墙。</p>
      </div>
      <div class="px-4">
        <p class="text-[11px] tracking-[0.14em] text-muted">薄弱考点会话</p>
        <ul class="mt-2 space-y-1">
          <li v-if="!weakTop.length" class="rounded-lg px-3 py-2 text-[12px] text-muted">暂无作答记录，先去题号墙做几道题。</li>
          <li v-for="item in weakTop" :key="item.kpId">
            <button
              type="button"
              class="w-full rounded-lg px-3 py-2.5 text-left"
              :class="currentKp?.kpId === item.kpId ? 'bg-[#f4f1ea]' : 'hover:bg-[#faf8f2]'"
              :aria-current="currentKp?.kpId === item.kpId ? 'true' : undefined"
              @click="selectThread(item.kpId)"
            >
              <span class="block truncate text-[13px]" :class="currentKp?.kpId === item.kpId ? 'font-medium' : 'text-ink-soft'">{{ item.kpName }}</span>
              <span class="mt-0.5 block text-[11px] text-muted">考点答疑 · p={{ item.p.toFixed(2) }}</span>
            </button>
          </li>
        </ul>
      </div>

      <div class="mt-5 px-4">
        <div class="flex items-center justify-between">
          <p class="text-[11px] tracking-[0.14em] text-muted">长期记忆（可删改）</p>
          <span class="text-[11px] text-muted">{{ memories.length }} 条</span>
        </div>
        <ul class="mt-2 space-y-2">
          <li v-if="!memories.length" class="rounded-xl border border-dashed border-line-2 bg-white p-3 text-[12px] text-muted">
            暂无长期记忆。答疑沉淀后会自动出现在这里。
          </li>
          <li v-for="memory in memories" :key="memory.id" class="rounded-xl border border-line-2 bg-white p-3">
            <div class="flex items-center justify-between gap-2">
              <div class="flex items-center gap-1.5">
                <span class="chip" :class="MEMORY_META[memory.kind]?.cls || 'bg-[#f1eee6] text-ink-soft'">{{ memory.kind }}</span>
                <span class="text-[11px] text-muted">{{ MEMORY_META[memory.kind]?.tag || memory.kind }}</span>
              </div>
              <button
                type="button"
                class="text-[11px] text-muted hover:text-accent"
                aria-label="删除这条记忆"
                @click="removeMemory(Number(memory.id))"
              >删除</button>
            </div>
            <p class="mt-1.5 text-[12.5px] leading-relaxed text-ink-soft">{{ memory.content }}</p>
          </li>
        </ul>
      </div>

      <div class="mt-auto p-4">
        <div class="rounded-xl bg-[#f7f4ec] p-3 text-[12px] text-ink-soft">
          <div class="flex items-center justify-between"><span>今日 AI 额度</span><span class="tabular font-semibold text-ink">30 次 / 日</span></div>
          <p class="mt-2 text-[11px] leading-relaxed text-muted">超出配额时接口返回 6002；事件推送同样计入配额。</p>
        </div>
      </div>
    </aside>

    <!-- 对话主区 -->
    <section class="flex min-h-0 min-w-0 flex-col" aria-label="对话">
      <header class="flex flex-none flex-wrap items-center gap-x-3 gap-y-2 border-b border-line bg-white px-6 py-3.5">
        <div class="min-w-0 flex-1">
          <h2 class="truncate font-serif text-[17px] font-semibold">{{ currentKp ? `${currentKp.kpName} · 考点答疑` : 'AI 专属解答' }}</h2>
          <p class="mt-0.5 truncate text-[12px] text-muted">
            <template v-if="currentKp">入口：考点图谱「问这个考点」· entry_point=KP_MAP · kp_id={{ currentKp.kpId }} · thread_id=u:{{ auth.user?.id ?? '—' }}:k:{{ currentKp.kpId }}</template>
            <template v-else>暂无薄弱考点，先完成几道真题再来提问。</template>
          </p>
        </div>
        <div class="flex flex-none items-center gap-2">
          <span class="tb-chip"><Icon icon="lucide:layers" class="text-[13px] text-sky" aria-hidden="true" />{{ lastReply?.retrievalMode === 'HYBRID' ? 'RAG 混合检索已命中' : 'RAG 混合检索（BM25+向量+RRF）' }}</span>
          <button type="button" class="btn btn-ghost h-8 px-3 text-[12.5px]" :disabled="!currentKp || exporting" @click="exportNote">
            <Icon icon="lucide:download" class="text-[14px]" aria-hidden="true" />{{ exporting ? '导出中…' : '导出笔记' }}
          </button>
        </div>
      </header>

      <div v-if="currentKp" ref="threadMain" class="min-h-0 flex-1 space-y-4 overflow-y-auto px-6 py-5">
        <div v-if="!messages.length" class="flex h-full items-center justify-center p-6 text-center">
          <div class="max-w-[420px]">
            <span class="mx-auto grid size-12 place-items-center rounded-2xl bg-white text-muted shadow-sm"><Icon icon="lucide:sparkles" class="text-[22px]" aria-hidden="true" /></span>
            <h3 class="mt-4 font-serif text-[18px] font-semibold">{{ currentKp.kpName }}</h3>
            <p class="mt-2 text-[13px] leading-relaxed text-ink-soft">
              当前掌握度 p={{ currentKp.p.toFixed(2) }}（等级 {{ currentKpLevel }}/5）。采用三轮引导：第 1 轮只给思路方向，第 2 轮给分步框架，第 3 轮给完整解析。直接提问即可开始。
            </p>
          </div>
        </div>

        <template v-for="(msg, index) in messages" :key="index">
          <div v-if="msg.role === 'USER'" class="flex justify-end">
            <div class="max-w-[78%] rounded-2xl rounded-br-md bg-ink px-4 py-3 text-[13.5px] leading-7 text-white">
              <span v-html="renderLatex(msg.content)"></span>
            </div>
          </div>
          <article v-else class="flex gap-3">
            <span class="mt-0.5 grid size-8 flex-none place-items-center rounded-lg bg-ink text-white"><Icon icon="lucide:sparkles" class="text-[15px]" aria-hidden="true" /></span>
            <div class="min-w-0 max-w-[86%]">
              <div v-if="msg.guideRound" class="mb-1 flex items-center gap-2 text-[11.5px] text-muted">
                <span class="chip" :class="guideLabel(msg.guideRound).cls">{{ guideLabel(msg.guideRound).chip }}</span>{{ guideLabel(msg.guideRound).note }}
              </div>
              <div class="rounded-2xl rounded-tl-md border border-line bg-white px-4 py-3 text-[13.5px] leading-8">
                <div class="prose-math" v-html="renderLatex(msg.content)"></div>
                <p v-if="msg.citations?.length" class="mt-2 flex flex-wrap items-center gap-1.5 text-[11.5px] text-muted">
                  引用来源：
                  <router-link v-for="code in msg.citations" :key="code" to="/kp" class="inline-flex h-5 items-center rounded bg-[#eef2f8] px-1.5 text-[11px] font-medium text-sky no-underline">[{{ code }}]</router-link>
                </p>
              </div>
            </div>
          </article>
        </template>

        <div v-if="sending" class="flex items-center gap-2 pl-11 text-[12.5px] text-muted">
          <Icon icon="lucide:loader-circle" class="animate-spin text-[15px]" aria-hidden="true" />AI 正在检索题库并组织回答…
        </div>
      </div>

      <div v-else class="flex min-h-0 flex-1 items-center justify-center p-10 text-center">
        <div class="max-w-[420px]">
          <span class="mx-auto grid size-12 place-items-center rounded-2xl bg-white text-muted shadow-sm"><Icon icon="lucide:message-square" class="text-[22px]" aria-hidden="true" /></span>
          <h3 class="mt-4 font-serif text-[18px] font-semibold">还没有可答疑的薄弱考点</h3>
          <p class="mt-2 text-[13px] leading-relaxed text-ink-soft">先到题号墙做几道真题，系统会按掌握度排出薄弱考点，再回到这里提问。</p>
          <div class="mt-5 flex flex-wrap justify-center gap-2">
            <router-link to="/practice" class="btn btn-primary h-9">去真题题号墙</router-link>
            <router-link to="/kp" class="btn btn-ghost h-9">看考点图谱</router-link>
          </div>
        </div>
      </div>

      <!-- 输入区 -->
      <div class="flex-none border-t border-line bg-white px-6 py-3">
        <div class="mb-2 flex flex-wrap gap-1.5">
          <button
            v-for="quick in QUICK_PROMPTS"
            :key="quick"
            type="button"
            class="rounded-full border border-line bg-white px-3 py-1.5 text-[12px] text-ink-soft hover:border-[#c9c2b3] hover:text-ink disabled:opacity-50"
            :disabled="sending || !currentKp"
            @click="send(quick)"
          >{{ quick }}</button>
        </div>
        <form class="flex items-end gap-2" @submit.prevent="send()">
          <label class="sr-only" for="tutor-input">继续追问</label>
          <textarea
            id="tutor-input"
            v-model="inputText"
            rows="1"
            class="field h-11 flex-1 resize-none py-3 leading-5"
            placeholder="继续追问，或描述你卡住的地方"
            :disabled="sending || !currentKp"
            @keydown="onKeydown"
          ></textarea>
          <button type="submit" class="btn btn-primary h-11 px-5" :disabled="sending || !currentKp">
            <Icon icon="lucide:send" class="text-[15px]" aria-hidden="true" />{{ sending ? '生成中…' : '发送' }}
          </button>
        </form>
        <p class="mt-1.5 text-[11px] text-muted">回答基于题库与解析检索生成（DeepSeek）；以真题答案与本站解析为准，低相似度问题会被拒答。</p>
      </div>
    </section>

    <!-- 上下文面板 -->
    <aside class="hidden min-h-0 overflow-y-auto border-l border-line bg-white/70 p-4 xl:block" aria-label="本次上下文">
      <div class="flex items-center justify-between">
        <h3 class="text-[13.5px] font-semibold">本次上下文（context_build 输出）</h3>
      </div>
      <p class="mt-1 text-[11.5px] leading-relaxed text-muted">前端只传 ids；由服务端补全，用户无法伪造学情或答案。</p>

      <section class="mt-4 rounded-xl border border-line-2 bg-white p-3.5">
        <p class="text-[12px] font-medium text-ink-soft">入口与载荷</p>
        <dl class="mt-2 grid grid-cols-[76px_minmax(0,1fr)] gap-y-1.5 text-[12px]">
          <dt class="text-muted">entry_point</dt><dd class="tabular">KP_MAP</dd>
          <dt class="text-muted">kp_id</dt><dd class="tabular">{{ currentKp?.kpId ?? '—' }}</dd>
          <dt class="text-muted">thread_id</dt><dd class="tabular truncate">u:{{ auth.user?.id ?? '—' }}:k:{{ currentKp?.kpId ?? '—' }}</dd>
          <dt class="text-muted">检索模式</dt><dd>{{ lastReply?.retrievalMode || 'HYBRID' }}</dd>
        </dl>
      </section>

      <section class="mt-3 rounded-xl border border-line-2 bg-white p-3.5">
        <p class="text-[12px] font-medium text-ink-soft">学情快照</p>
        <ul class="mt-2 space-y-1 text-[12px] leading-relaxed">
          <li>科类 <b class="font-medium">{{ examLabel }}</b> · 目标 {{ targetScore }} · 距初试 <span class="tabular">{{ daysLeft }}</span> 天</li>
          <li v-if="weakTop.length">
            薄弱 Top5：<span v-for="(item, index) in weakTop" :key="item.kpId">{{ index ? ' · ' : '' }}<b v-if="currentKp && item.kpId === currentKp.kpId" class="font-medium">{{ item.kpName }} {{ item.p.toFixed(2) }}</b><template v-else>{{ item.kpName }} {{ item.p.toFixed(2) }}</template></span>
          </li>
          <li v-else>薄弱 Top5：暂无作答记录，先去刷题页做几道题。</li>
          <li v-if="currentKp">当前考点 <span v-html="renderLatex('\\(p=' + currentKp.p.toFixed(2) + '\\)')"></span>，等级 {{ currentKpLevel }}/5</li>
        </ul>
      </section>

      <section class="mt-3 rounded-xl border border-line-2 bg-white p-3.5">
        <p class="text-[12px] font-medium text-ink-soft">最近一轮返回</p>
        <dl class="mt-2 grid grid-cols-[76px_minmax(0,1fr)] gap-y-1.5 text-[12px]">
          <dt class="text-muted">引导轮次</dt><dd class="tabular">第 {{ lastReply?.guideRound ?? '—' }} 轮</dd>
          <dt class="text-muted">是否拒答</dt><dd>{{ lastReply ? (lastReply.refused ? '是（低相似度）' : '否') : '—' }}</dd>
          <dt class="text-muted">分步结果</dt><dd class="truncate">{{ lastReply?.stepResult ? `卡点 ${lastReply.stepResult.stuckStepNo ?? '—'} · 通过率 ${lastReply.stepResult.stepPassRate ?? '—'}` : '—' }}</dd>
        </dl>
      </section>

      <section class="mt-3 rounded-xl border border-line-2 bg-white p-3.5">
        <p class="text-[12px] font-medium text-ink-soft">RAG 命中来源</p>
        <ul v-if="ragHits.length" class="mt-2 space-y-1.5 text-[12px]">
          <li v-for="hit in ragHits" :key="hit.name" class="flex items-center justify-between gap-2">
            <span class="truncate">{{ hit.name }}</span>
            <span class="tabular" :class="hit.teal ? 'text-teal' : 'text-amber'">{{ hit.score.toFixed(2) }}</span>
          </li>
        </ul>
        <p v-else class="mt-2 text-[12px] text-muted">提问后展示本轮引用的题库/笔记来源编号。</p>
        <p class="mt-2 text-[11px] text-muted">τ = 0.45：低于阈值不生成，直接拒答并提示先复习前置考点。</p>
      </section>

      <section class="mt-3 rounded-xl border border-line-2 bg-white p-3.5">
        <p class="text-[12px] font-medium text-ink-soft">Token 预算分配（目标配比）</p>
        <ul class="mt-2 space-y-2 text-[11.5px]">
          <li v-for="budget in tokenBudgets" :key="budget.label">
            <div class="flex justify-between"><span>{{ budget.label }}</span><span class="tabular text-muted">{{ budget.pct }}%</span></div>
            <div class="mbar mt-1"><span :style="{ width: budget.pct + '%', background: budget.color }"></span></div>
          </li>
        </ul>
        <p class="mt-2 text-[11px] leading-relaxed text-muted">相同题目前缀走缓存，prompt 只追加增量。</p>
      </section>
    </aside>
  </div>
</template>
