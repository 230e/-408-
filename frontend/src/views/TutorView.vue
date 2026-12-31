<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Icon } from '@iconify/vue'
import { aiApi, masteryApi } from '../api'
import { getToken } from '../api/http'
import { useAuthStore } from '../stores/auth'
import { renderLatex } from '../utils/latex'
import { toast } from '../utils/toast'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

/* ---------------- 学情（真实 mastery）：薄弱考点与新任务可选考点 ---------------- */
const masteryRows = ref<any[]>([])
const weakTop = ref<{ kpId: number; kpName: string; p: number }[]>([])
const kpOptions = computed(() =>
  masteryRows.value
    .map((row) => ({ kpId: Number(row.kpId), kpName: String(row.kpName), p: Number(row.p || 0) }))
    .sort((a, b) => a.p - b.p)
)

/* ---------------- 会话列表（历史提问）与新建任务 ---------------- */
type SessionItem = {
  sessionId: number
  threadId: string
  title: string
  kpId: number | null
  kpName?: string | null
  questionId?: number | null
  messageCount: number
  lastMessage?: string | null
  updatedAt?: string | null
}
const sessions = ref<SessionItem[]>([])
const activeSessionId = ref<number | null>(null)
const activeSession = computed(() => sessions.value.find((s) => s.sessionId === activeSessionId.value) || null)
const activeKpId = computed<number | null>(() => activeSession.value?.kpId ?? null)
const currentKp = computed(() => {
  const kpId = activeKpId.value
  if (!kpId) return null
  const weak = weakTop.value.find((item) => item.kpId === kpId)
  if (weak) return weak
  const row = masteryRows.value.find((r) => Number(r.kpId) === kpId)
  return { kpId, kpName: activeSession.value?.kpName || row?.kpName || `考点 #${kpId}`, p: Number(row?.p ?? 0) }
})
const currentKpLevel = computed(() => {
  const kpId = currentKp.value?.kpId
  const hit = masteryRows.value.find((row) => Number(row.kpId) === kpId)
  return hit ? Math.max(1, Math.min(5, Math.round(Number(hit.p || 0) * 5) + 1)) : 2
})

type TutorMessage = {
  id?: number
  role: 'USER' | 'ASSISTANT'
  content: string
  guideRound?: number
  citations?: string[]
  refused?: boolean
  streaming?: boolean
}
const messages = ref<TutorMessage[]>([])
const sending = ref(false)
const loadingMessages = ref(false)
const exporting = ref(false)

/* 新建任务弹窗 */
const newOpen = ref(false)
const newKpId = ref<number | null>(null)
const newTitle = ref('')
const creating = ref(false)

const guideLabel = (round: number) => {
  if (!round) return { chip: '生成中', note: '', cls: 'bg-[#f1eee6] text-ink-soft' }
  if (round <= 1) return { chip: '第 1 轮 · 思路提示', note: '只给方向，不给完整步骤', cls: 'bg-[#f1eee6] text-ink-soft' }
  if (round === 2) return { chip: '第 2 轮 · 分步框架', note: '不填数值', cls: 'bg-[#f1eee6] text-ink-soft' }
  if (round === 3) return { chip: '第 3 轮 · 完整解析', note: '附陷阱与模板', cls: 'bg-[#e7f1ee] text-teal' }
  return { chip: `第 ${round} 轮 · 完整解析`, note: '已完成 3 轮引导', cls: 'bg-[#e7f1ee] text-teal' }
}

function fmtTime(value: any) {
  const s = String(value || '').replace('T', ' ')
  return s ? s.slice(5, 16) : ''
}

const threadMain = ref<HTMLElement | null>(null)
async function scrollToBottom() {
  await nextTick()
  if (threadMain.value) threadMain.value.scrollTop = threadMain.value.scrollHeight
}

async function loadSessions() {
  try {
    sessions.value = (await aiApi.sessions()) || []
  } catch {
    sessions.value = []
  }
}

async function selectSession(sessionId: number) {
  if (sending.value) {
    toast('当前回答生成中，请稍候再切换')
    return
  }
  activeSessionId.value = sessionId
  loadingMessages.value = true
  try {
    const res = await aiApi.sessionMessages(sessionId)
    const list: TutorMessage[] = (res?.messages || []).map((m: any) => ({
      id: m.id,
      role: m.role,
      content: m.content || '',
      guideRound: m.guideRound,
      citations: m.citations || [],
      refused: Boolean(m.refused)
    }))
    messages.value = list
  } catch (error: any) {
    messages.value = []
    toast(error?.message || '会话消息加载失败')
  } finally {
    loadingMessages.value = false
    await scrollToBottom()
  }
}

async function createSession(kpId: number | null, title?: string): Promise<SessionItem | null> {
  if (!kpId) {
    toast('请选择答疑考点')
    return null
  }
  creating.value = true
  try {
    const res = await aiApi.createSession({ kpId, title: title?.trim() || undefined })
    await loadSessions()
    activeSessionId.value = res.sessionId
    messages.value = []
    const found = sessions.value.find((s) => s.sessionId === res.sessionId)
    return (
      found || {
        sessionId: res.sessionId,
        threadId: res.threadId,
        title: res.title,
        kpId: res.kpId,
        kpName: res.kpName,
        messageCount: 0
      }
    )
  } catch (error: any) {
    toast(error?.message || '新建任务失败')
    return null
  } finally {
    creating.value = false
  }
}

function openNewTask() {
  newKpId.value = currentKp.value?.kpId ?? weakTop.value[0]?.kpId ?? kpOptions.value[0]?.kpId ?? null
  newTitle.value = ''
  newOpen.value = true
}

async function confirmNewTask() {
  if (!newKpId.value) {
    toast('请选择答疑考点')
    return
  }
  const kp = kpOptions.value.find((k) => k.kpId === newKpId.value)
  const created = await createSession(newKpId.value, newTitle.value.trim() || `${kp?.kpName || '考点'} · 考点答疑`)
  if (created) {
    newOpen.value = false
    toast('已新建答疑任务，直接提问即可')
  }
}

async function removeSession(session: SessionItem) {
  if (sending.value) {
    toast('当前回答生成中，请稍候')
    return
  }
  try {
    await aiApi.deleteSession(session.sessionId)
    toast('已删除该任务')
    await loadSessions()
    if (activeSessionId.value === session.sessionId) {
      activeSessionId.value = null
      messages.value = []
      if (sessions.value.length) await selectSession(sessions.value[0].sessionId)
    }
  } catch (error: any) {
    toast(error?.message || '删除失败')
  }
}

/* ---------------- 流式答疑（POST /api/ai/chat SSE） ---------------- */
const inputText = ref('')
const QUICK_PROMPTS = ['帮我梳理这个考点的解题思路', '这个考点我总做错，常见陷阱有哪些？', '给我一道同类变式题']

async function send(text?: string) {
  const value = (text ?? inputText.value).trim()
  if (!value || sending.value) return
  let session = activeSession.value
  if (!session) {
    const kp = currentKp.value || weakTop.value[0] || kpOptions.value[0]
    if (!kp) {
      toast('请先新建任务，或先到题号墙做几道真题')
      return
    }
    session = await createSession(kp.kpId, `${kp.kpName} · 考点答疑`)
    if (!session) return
  }
  if (text === undefined) inputText.value = ''
  messages.value.push({ role: 'USER', content: value })
  const assistant: TutorMessage = reactive({
    role: 'ASSISTANT',
    content: '',
    guideRound: 0,
    citations: [],
    refused: false,
    streaming: true
  })
  messages.value.push(assistant)
  sending.value = true
  await scrollToBottom()
  try {
    const resp = await fetch('/api/ai/chat', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Accept: 'text/event-stream',
        Authorization: `Bearer ${getToken()}`
      },
      body: JSON.stringify({
        kpId: session.kpId ?? undefined,
        questionId: session.questionId ?? undefined,
        entryPoint: session.questionId ? 'PRACTICE' : 'KP_MAP',
        message: value,
        threadId: session.threadId
      })
    })
    if (!resp.ok || !resp.body) {
      let msg = '网络异常，请稍后重试'
      try {
        const data = await resp.json()
        if (data?.message) msg = data.message
      } catch {
        // 忽略解析失败
      }
      throw new Error(msg)
    }
    const reader = resp.body.getReader()
    const decoder = new TextDecoder('utf-8')
    let buffer = ''
    let eventName = ''
    let doneData: any = null
    let errorMsg = ''
    while (true) {
      const { value: chunk, done } = await reader.read()
      if (done) break
      buffer += decoder.decode(chunk, { stream: true })
      let idx = buffer.indexOf('\n\n')
      while (idx >= 0) {
        const raw = buffer.slice(0, idx)
        buffer = buffer.slice(idx + 2)
        idx = buffer.indexOf('\n\n')
        const dataLines: string[] = []
        for (const line of raw.split('\n')) {
          if (line.startsWith('event:')) eventName = line.slice(6).trim()
          else if (line.startsWith('data:')) dataLines.push(line.slice(5).trim())
        }
        if (!dataLines.length) continue
        let payload: any
        try {
          payload = JSON.parse(dataLines.join('\n'))
        } catch {
          continue
        }
        if (eventName === 'token') {
          assistant.content += payload.delta || ''
          scrollToBottom()
        } else if (eventName === 'citation') {
          assistant.citations = payload.sourceCodes || []
        } else if (eventName === 'refused') {
          assistant.refused = true
        } else if (eventName === 'done') {
          doneData = payload
        } else if (eventName === 'error') {
          errorMsg = payload.message || 'AI 服务异常'
        }
      }
    }
    assistant.streaming = false
    if (errorMsg) {
      assistant.content = assistant.content || `答疑失败：${errorMsg}`
      toast(errorMsg)
    } else {
      assistant.guideRound = Number(doneData?.guideRound || assistant.guideRound || 1)
    }
  } catch (error: any) {
    assistant.content = assistant.content || `答疑失败：${error?.message || 'AI 服务不可用'}`
    assistant.streaming = false
    toast(error?.message || 'AI 答疑失败')
  } finally {
    assistant.streaming = false
    sending.value = false
    loadSessions()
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
      sessionId: activeSession.value?.sessionId,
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

/* ---------------- 长期记忆（真实 /api/ai/memory） ---------------- */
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
  } catch {
    masteryRows.value = []
    weakTop.value = []
  }
  await loadMemory()
  await loadSessions()

  const queryKp = Number(route.query.kpId || 0)
  if (queryKp) {
    const existing = sessions.value.find((s) => s.kpId === queryKp)
    if (existing) {
      await selectSession(existing.sessionId)
    } else {
      const kp = kpOptions.value.find((k) => k.kpId === queryKp) || weakTop.value.find((k) => k.kpId === queryKp)
      await createSession(queryKp, `${kp?.kpName || '考点'} · 考点答疑`)
    }
    if (route.query.kpId) router.replace({ path: '/tutor' })
  } else if (sessions.value.length) {
    await selectSession(sessions.value[0].sessionId)
  }
})
</script>

<template>
  <div class="grid h-full min-h-0 grid-cols-1 xl:grid-cols-[250px_minmax(0,1fr)]">
    <!-- 任务会话与记忆 -->
    <aside class="hidden min-h-0 flex-col overflow-y-auto border-r border-line bg-white/70 xl:flex" aria-label="答疑任务与长期记忆">
      <div class="p-4">
        <button type="button" class="btn btn-primary h-9 w-full text-[13px]" @click="openNewTask">
          <Icon icon="lucide:plus" class="text-[15px]" aria-hidden="true" />新建任务
        </button>
        <router-link to="/practice" class="btn btn-ghost mt-2 h-9 w-full text-[12.5px]">
          <Icon icon="lucide:square-pen" class="text-[14px]" aria-hidden="true" />从题目新建提问
        </router-link>
        <p class="mt-2 text-[11.5px] leading-relaxed text-muted">从刷题页、考点页、错题本或题号墙进入都可以发起提问。</p>
      </div>

      <div class="px-4">
        <div class="flex items-center justify-between">
          <p class="text-[11px] tracking-[0.14em] text-muted">历史提问（{{ sessions.length }}）</p>
        </div>
        <ul class="mt-2 space-y-1">
          <li v-if="!sessions.length" class="rounded-lg px-3 py-2 text-[12px] leading-relaxed text-muted">还没有答疑任务，点击「新建任务」选择考点开始提问。</li>
          <li v-for="item in sessions" :key="item.sessionId" class="group relative">
            <button
              type="button"
              class="w-full rounded-lg px-3 py-2.5 pr-7 text-left"
              :class="activeSessionId === item.sessionId ? 'bg-[#f4f1ea]' : 'hover:bg-[#faf8f2]'"
              :aria-current="activeSessionId === item.sessionId ? 'true' : undefined"
              @click="selectSession(item.sessionId)"
            >
              <span class="block truncate text-[13px]" :class="activeSessionId === item.sessionId ? 'font-medium' : 'text-ink-soft'">{{ item.title }}</span>
              <span class="mt-0.5 block truncate text-[11px] text-muted">
                {{ item.kpName || 'AI 答疑' }}<template v-if="item.messageCount"> · {{ item.messageCount }} 条</template>
                <template v-if="item.updatedAt"> · {{ fmtTime(item.updatedAt) }}</template>
              </span>
              <span v-if="item.lastMessage" class="mt-1 block truncate text-[11px] text-muted/80">{{ item.lastMessage }}</span>
            </button>
            <button
              type="button"
              class="absolute right-1.5 top-2 hidden size-5 place-items-center rounded text-muted hover:bg-white hover:text-accent group-hover:grid"
              title="删除该任务"
              aria-label="删除该任务"
              @click.stop="removeSession(item)"
            >
              <Icon icon="lucide:x" class="text-[12px]" aria-hidden="true" />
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
                <span class="chip" :class="MEMORY_META[memory.kind]?.cls || 'bg-[#f1eee6] text-ink-soft'">{{ MEMORY_META[memory.kind]?.tag || '记录' }}</span>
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
          <div class="flex items-center justify-between"><span>今日 AI 答疑额度</span><span class="tabular font-semibold text-ink">30 次 / 日</span></div>
          <p class="mt-2 text-[11px] leading-relaxed text-muted">每日 30 次，次日自动恢复。</p>
        </div>
      </div>
    </aside>

    <!-- 对话主区 -->
    <section class="flex min-h-0 min-w-0 flex-col" aria-label="对话">
      <header class="flex flex-none flex-wrap items-center gap-x-3 gap-y-2 border-b border-line bg-white px-6 py-3.5">
        <div class="min-w-0 flex-1">
          <h2 class="truncate font-serif text-[17px] font-semibold">{{ activeSession?.title || (currentKp ? `${currentKp.kpName} · 考点答疑` : 'AI 专属解答') }}</h2>
          <p class="mt-0.5 truncate text-[12px] text-muted">
            <template v-if="activeSession">
              来源：{{ activeSession.questionId ? '刷题页' : '考点图谱' }}
              <template v-if="currentKp"> · 当前考点：{{ currentKp.kpName }}</template>
            </template>
            <template v-else>选择左侧历史提问，或点击「新建任务」开始。</template>
          </p>
        </div>
        <div class="flex flex-none items-center gap-2">
          <button type="button" class="btn btn-ghost h-8 px-3 text-[12.5px]" :disabled="!currentKp || exporting" @click="exportNote">
            <Icon icon="lucide:download" class="text-[14px]" aria-hidden="true" />{{ exporting ? '导出中…' : '导出笔记' }}
          </button>
        </div>
      </header>

      <!-- 无会话 -->
      <div v-if="!activeSession" class="flex min-h-0 flex-1 items-center justify-center p-10 text-center">
        <div class="max-w-[420px]">
          <span class="mx-auto grid size-12 place-items-center rounded-2xl bg-white text-muted shadow-sm"><Icon icon="lucide:message-square" class="text-[22px]" aria-hidden="true" /></span>
          <h3 class="mt-4 font-serif text-[18px] font-semibold">开始一个新的答疑任务</h3>
          <p class="mt-2 text-[13px] leading-relaxed text-ink-soft">点击「新建任务」选择要问的考点；每次任务会保留历史提问，可随时回看继续追问。</p>
          <div class="mt-5 flex flex-wrap justify-center gap-2">
            <button type="button" class="btn btn-primary h-9" @click="openNewTask">新建任务</button>
            <router-link to="/practice" class="btn btn-ghost h-9">去真题题号墙</router-link>
          </div>
        </div>
      </div>

      <template v-else>
        <div ref="threadMain" class="min-h-0 flex-1 space-y-4 overflow-y-auto px-6 py-5">
          <p v-if="loadingMessages" class="py-8 text-center text-[12.5px] text-muted">正在加载历史提问…</p>

          <div v-else-if="!messages.length" class="flex h-full items-center justify-center p-6 text-center">
            <div class="max-w-[420px]">
              <span class="mx-auto grid size-12 place-items-center rounded-2xl bg-white text-muted shadow-sm"><Icon icon="lucide:sparkles" class="text-[22px]" aria-hidden="true" /></span>
              <h3 class="mt-4 font-serif text-[18px] font-semibold">{{ currentKp?.kpName || activeSession.title }}</h3>
              <p class="mt-2 text-[13px] leading-relaxed text-ink-soft">
                <template v-if="currentKp">当前掌握度 {{ Math.round(currentKp.p * 100) }}%（等级 {{ currentKpLevel }}/5）。</template>
                采用三轮引导：第 1 轮只给思路方向，第 2 轮给分步框架，第 3 轮给完整解析。直接提问即可开始。
              </p>
            </div>
          </div>

          <template v-for="(msg, index) in messages" :key="msg.id || index">
            <div v-if="msg.role === 'USER'" class="flex justify-end">
              <div class="max-w-[78%] rounded-2xl rounded-br-md bg-ink px-4 py-3 text-[13.5px] leading-7 text-white">
                <span v-html="renderLatex(msg.content)"></span>
              </div>
            </div>
            <article v-else class="flex gap-3">
              <span class="mt-0.5 grid size-8 flex-none place-items-center rounded-lg bg-ink text-white"><Icon icon="lucide:sparkles" class="text-[15px]" aria-hidden="true" /></span>
              <div class="min-w-0 max-w-[86%]">
                <div class="mb-1 flex items-center gap-2 text-[11.5px] text-muted">
                  <span class="chip" :class="guideLabel(msg.guideRound || 0).cls">{{ guideLabel(msg.guideRound || 0).chip }}</span>
                  <span v-if="msg.guideRound">{{ guideLabel(msg.guideRound).note }}</span>
                  <span v-else-if="msg.streaming">正在检索题库并生成回答…</span>
                </div>
                <div class="rounded-2xl rounded-tl-md border border-line bg-white px-4 py-3 text-[13.5px] leading-8">
                  <div v-if="msg.content" class="prose-math" v-html="renderLatex(msg.content)"></div>
                  <span v-if="msg.streaming" class="ml-0.5 inline-block h-4 w-[2px] animate-pulse bg-ink align-middle"></span>
                  <p v-if="msg.citations?.length" class="mt-2 flex flex-wrap items-center gap-1.5 text-[11.5px] text-muted">
                    引用来源：
                    <router-link v-for="code in msg.citations" :key="code" to="/kp" class="inline-flex h-5 items-center rounded bg-[#eef2f8] px-1.5 text-[11px] font-medium text-sky no-underline">[{{ code }}]</router-link>
                  </p>
                </div>
              </div>
            </article>
          </template>
        </div>

        <!-- 输入区 -->
        <div class="flex-none border-t border-line bg-white px-6 py-3">
          <div class="mb-2 flex flex-wrap gap-1.5">
            <button
              v-for="quick in QUICK_PROMPTS"
              :key="quick"
              type="button"
              class="rounded-full border border-line bg-white px-3 py-1.5 text-[12px] text-ink-soft hover:border-[#c9c2b3] hover:text-ink disabled:opacity-50"
              :disabled="sending"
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
              placeholder="继续追问，或描述你卡住的地方（Enter 发送，Shift+Enter 换行）"
              :disabled="sending"
              @keydown="onKeydown"
            ></textarea>
            <button type="submit" class="btn btn-primary h-11 px-5" :disabled="sending">
              <Icon icon="lucide:send" class="text-[15px]" aria-hidden="true" />{{ sending ? '生成中…' : '发送' }}
            </button>
          </form>
          <p class="mt-1.5 text-[11px] text-muted">回答基于题库与解析生成，以真题答案与本站解析为准。</p>
        </div>
      </template>
    </section>

    <!-- 新建任务弹窗 -->
    <div v-if="newOpen" class="fixed inset-0 z-50 flex items-center justify-center bg-black/30 p-4" @click.self="newOpen = false">
      <div class="w-full max-w-[420px] rounded-2xl border border-line bg-white p-5 shadow-xl" role="dialog" aria-modal="true" aria-label="新建答疑任务">
        <div class="flex items-center justify-between">
          <h3 class="font-serif text-[17px] font-semibold">新建答疑任务</h3>
          <button type="button" class="text-muted hover:text-ink" aria-label="关闭" @click="newOpen = false">
            <Icon icon="lucide:x" class="text-[16px]" aria-hidden="true" />
          </button>
        </div>
        <p class="mt-1 text-[12px] text-muted">选择要问的考点（按掌握度升序排列），任务会保留历史提问。</p>
        <label class="mt-4 block text-[12px] font-medium text-ink-soft" for="new-kp">答疑考点</label>
        <select id="new-kp" v-model.number="newKpId" class="field mt-1.5 h-10 w-full text-[13px]">
          <option v-for="kp in kpOptions" :key="kp.kpId" :value="kp.kpId">{{ kp.kpName }}（p={{ kp.p.toFixed(2) }}）</option>
        </select>
        <label class="mt-3 block text-[12px] font-medium text-ink-soft" for="new-title">任务名称（可选）</label>
        <input id="new-title" v-model="newTitle" type="text" class="field mt-1.5 h-10 w-full text-[13px]" placeholder="留空则使用「考点名 · 考点答疑」" maxlength="40" />
        <div class="mt-4 flex items-center justify-end gap-2 border-t border-line-2 pt-3.5">
          <button type="button" class="btn btn-ghost h-9" @click="newOpen = false">取消</button>
          <button type="button" class="btn btn-primary h-9" :disabled="creating || !newKpId" @click="confirmNewTask">{{ creating ? '创建中…' : '创建任务' }}</button>
        </div>
      </div>
    </div>
  </div>
</template>
