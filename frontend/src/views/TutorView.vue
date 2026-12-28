<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from 'vue'
import { Icon } from '@iconify/vue'
import { masteryApi } from '../api'
import { useAuthStore } from '../stores/auth'
import { renderLatex } from '../utils/latex'
import { wip } from '../utils/toast'

const auth = useAuthStore()

const EXAM_LABEL: Record<string, string> = { NUM1: '数学一', NUM2: '数学二', NUM3: '数学三' }
const examLabel = computed(() => EXAM_LABEL[auth.examType] || '数学一')
const targetScore = computed(() => auth.profile?.targetScore || 130)
const examDate = computed(() => auth.profile?.examDate || '2027-12-18T08:30:00+08:00')
const daysLeft = computed(() => {
  const diff = new Date(examDate.value).getTime() - Date.now()
  return Math.max(0, Math.ceil(diff / 86400000))
})

/* 长期记忆：AI 服务未接入，先按原型展示示例，管理/删除走建设中提示 */
const memories = ref([
  { id: 1, type: 'FACT', tag: '考纲', cls: 'bg-[#eef2f8] text-sky', text: '数学一考生，目标 130 分；概率论与数理统计是当前最弱模块。' },
  { id: 2, type: 'PREFERENCE', tag: '偏好', cls: 'bg-[#fdf3e1] text-[#7a5010]', text: '希望先给思路再给答案；每次讲解不超过 3 步。' },
  { id: 3, type: 'STUBBORN', tag: '顽固错点', cls: 'bg-accent/10 text-accent-ink', text: '级数判敛：容易把「通项趋于 0」当作收敛的充分条件，已连续 3 次。' }
])

type ThreadKey = 'series' | 'line' | 'eigen'
const THREADS: Record<ThreadKey, { title: string; meta: string; empty?: string }> = {
  series: {
    title: '交错级数：为什么是条件收敛',
    meta: '入口：错题本「为什么错」· entry_point=WRONG_BOOK · question_id=2020-num1-Q11 · thread_id=th_8f31c'
  },
  line: {
    title: '曲线积分：为什么想到补线',
    meta: '入口：刷题页题干旁 · entry_point=PRACTICE · question_id=2024-num1-Q17',
    empty: '这条会话在刷题页的抽屉中展开了第 1 轮「思路提示」，可回到做题页继续三轮引导。'
  },
  eigen: {
    title: '特征值重根时怎么找特征向量',
    meta: '入口：考点图谱「问这个考点」· entry_point=KP_MAP · kp_id=矩阵的特征值与特征向量',
    empty: '这条会话由考点页发起，原型中未逐条展开（同一张 LangGraph 状态图，仅 entry_point 不同）。'
  }
}
const threads: ThreadKey[] = ['series', 'line', 'eigen']
const threadMeta: Record<ThreadKey, { sub: string }> = {
  series: { sub: '级数判敛 · 3 轮引导已完成' },
  line: { sub: '2024 数一 17 题 · 第 2 轮' },
  eigen: { sub: '矩阵特征值 · 昨天' }
}
const activeThread = ref<ThreadKey>('series')
const current = computed(() => THREADS[activeThread.value])
const showConversation = computed(() => activeThread.value === 'series')

function selectThread(key: ThreadKey) {
  activeThread.value = key
}

/* 归因假设-验证（前端演示，AI 服务未接入） */
const diagPicked = ref('')
const diagResult = ref<'accept' | 'reject' | ''>('')
function pickDiag(opt: string) {
  diagPicked.value = opt
  diagResult.value = opt === 'B' ? 'accept' : 'reject'
}

/* 输入区 */
const inputText = ref('')
const threadMain = ref<HTMLElement | null>(null)
const extraQuestions = ref<string[]>([])

async function send(text?: string) {
  const value = (text ?? inputText.value).trim()
  if (!value) return
  if (!text) {
    inputText.value = ''
  }
  extraQuestions.value.push(value)
  wip('AI 专属解答')
  await nextTick()
  if (threadMain.value) {
    threadMain.value.scrollTop = threadMain.value.scrollHeight
  }
}

function onKeydown(event: KeyboardEvent) {
  if (event.key === 'Enter' && !event.shiftKey) {
    event.preventDefault()
    send()
  }
}

/* 学情快照：薄弱 Top5 取真实 mastery 数据 */
const masteryRows = ref<any[]>([])
const weakTop = ref<{ kpId: number; kpName: string; p: number }[]>([])
const currentKp = computed(() => weakTop.value.find((item) => item.kpName === '级数判敛') || weakTop.value[0] || null)
const currentKpLevel = computed(() => {
  const kpId = currentKp.value?.kpId
  const hit = masteryRows.value.find((row) => Number(row.kpId) === kpId)
  return hit ? Math.max(1, Math.min(5, Math.round(Number(hit.p || 0) * 5) + 1)) : 2
})

const ragHits = [
  { name: '公式卡 · 莱布尼茨判别法', score: 0.87, teal: true },
  { name: '本站解析 · 2020-num1-Q11', score: 0.84, teal: true },
  { name: '考纲条目 · 无穷级数', score: 0.79, teal: true },
  { name: '真题 · 2019-num1-Q4', score: 0.58, teal: false },
  { name: '真题 · 2016-num3-Q4', score: 0.52, teal: false }
]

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
  } catch {
    weakTop.value = []
  }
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
        <p class="mt-2 text-[11.5px] leading-relaxed text-muted">四个入口共用同一条链路：刷题页 / 考点页 / 错题本 / 题号墙右键。</p>
      </div>
      <div class="px-4">
        <p class="text-[11px] tracking-[0.14em] text-muted">今天的会话</p>
        <ul class="mt-2 space-y-1">
          <li v-for="key in threads" :key="key">
            <button
              type="button"
              class="w-full rounded-lg px-3 py-2.5 text-left"
              :class="activeThread === key ? 'bg-[#f4f1ea]' : 'hover:bg-[#faf8f2]'"
              :aria-current="activeThread === key ? 'true' : undefined"
              @click="selectThread(key)"
            >
              <span class="block truncate text-[13px]" :class="activeThread === key ? 'font-medium' : 'text-ink-soft'">{{ THREADS[key].title }}</span>
              <span class="mt-0.5 block text-[11px] text-muted">{{ threadMeta[key].sub }}</span>
            </button>
          </li>
        </ul>
      </div>

      <div class="mt-5 px-4">
        <div class="flex items-center justify-between">
          <p class="text-[11px] tracking-[0.14em] text-muted">长期记忆（可删改）</p>
          <button type="button" class="text-[11.5px] text-sky hover:underline" @click="wip('长期记忆管理')">管理</button>
        </div>
        <ul class="mt-2 space-y-2">
          <li v-for="memory in memories" :key="memory.id" class="rounded-xl border border-line-2 bg-white p-3">
            <div class="flex items-center justify-between gap-2">
              <div class="flex items-center gap-1.5">
                <span class="chip" :class="memory.cls">{{ memory.type }}</span>
                <span class="text-[11px] text-muted">{{ memory.tag }}</span>
              </div>
              <button
                v-if="memory.type === 'STUBBORN'"
                type="button"
                class="text-[11px] text-muted hover:text-accent"
                aria-label="删除这条记忆"
                @click="wip('删除长期记忆')"
              >删除</button>
            </div>
            <p class="mt-1.5 text-[12.5px] leading-relaxed text-ink-soft">{{ memory.text }}</p>
          </li>
        </ul>
      </div>

      <div class="mt-auto p-4">
        <div class="rounded-xl bg-[#f7f4ec] p-3 text-[12px] text-ink-soft">
          <div class="flex items-center justify-between"><span>今日 AI 额度</span><span class="tabular font-semibold text-ink">12 / 30</span></div>
          <div class="mbar mt-2"><span style="width: 40%; background: #2e5a8f"></span></div>
          <p class="mt-2 text-[11px] leading-relaxed text-muted">事件推送同样计入配额，防止定时任务烧光免费额度。</p>
        </div>
      </div>
    </aside>

    <!-- 对话主区 -->
    <section class="flex min-h-0 min-w-0 flex-col" aria-label="对话">
      <header class="flex flex-none flex-wrap items-center gap-x-3 gap-y-2 border-b border-line bg-white px-6 py-3.5">
        <div class="min-w-0 flex-1">
          <h2 class="truncate font-serif text-[17px] font-semibold">{{ current.title }}</h2>
          <p class="mt-0.5 truncate text-[12px] text-muted">{{ current.meta }}</p>
        </div>
        <div class="flex flex-none items-center gap-2">
          <span class="tb-chip"><Icon icon="lucide:layers" class="text-[13px] text-sky" aria-hidden="true" />RAG Top5 已命中</span>
          <button type="button" class="btn btn-ghost h-8 px-3 text-[12.5px]" @click="wip('导出笔记')">
            <Icon icon="lucide:download" class="text-[14px]" aria-hidden="true" />导出笔记
          </button>
        </div>
      </header>

      <div v-if="showConversation" ref="threadMain" class="min-h-0 flex-1 space-y-4 overflow-y-auto px-6 py-5">
        <!-- 用户提问 -->
        <div class="flex justify-end">
          <div class="max-w-[78%] rounded-2xl rounded-br-md bg-ink px-4 py-3 text-[13.5px] leading-7 text-white">
            <span v-html="renderLatex('2020 数一第 11 题我选了「绝对收敛」，答案说是条件收敛。为什么？\\(\\sum\\limits_{n=1}^{\\infty}\\dfrac{(-1)^{n}}{\\sqrt{n}}\\)')"></span>
          </div>
        </div>
        <p class="text-center text-[11.5px] text-muted">已自动注入：学情快照 · 题目与标准答案 · 本次作答 · 分步结果 · 该考点近 7 次错因 · 长期记忆 · RAG Top5</p>

        <!-- 第 1 轮 -->
        <article class="flex gap-3">
          <span class="mt-0.5 grid size-8 flex-none place-items-center rounded-lg bg-ink text-white"><Icon icon="lucide:sparkles" class="text-[15px]" aria-hidden="true" /></span>
          <div class="min-w-0 max-w-[86%]">
            <div class="mb-1 flex items-center gap-2 text-[11.5px] text-muted"><span class="chip bg-[#f1eee6] text-ink-soft">第 1 轮 · 思路提示</span>只给方向，不给完整步骤</div>
            <div class="rounded-2xl rounded-tl-md border border-line bg-white px-4 py-3 text-[13.5px] leading-8">
              <p>先别急着看交错。判断一个变号级数，第一步永远是问：<b>加了绝对值之后收敛吗？</b></p>
              <p class="mt-1.5" v-html="renderLatex('\\(\\sum \\dfrac{1}{\\sqrt n}\\) 是 \\(p\\) 级数，\\(p=\\dfrac12\\le 1\\)，所以它**不**绝对收敛。')"></p>
              <p class="mt-1.5">
                <span v-html="renderLatex('接下来只需回答：原级数本身收敛吗？交错级数想到莱布尼茨判别法，它的两个条件你验证一下：\\(u_n\\) 是否单调递减，\\(u_n\\to 0\\) 是否成立。')"></span>
                <router-link to="/formulas" class="mx-0.5 inline-flex h-5 items-center rounded bg-[#eef2f8] px-1.5 align-middle text-[11px] font-medium text-sky no-underline">[1]</router-link>
              </p>
            </div>
          </div>
        </article>

        <!-- 用户追问 -->
        <div class="flex justify-end">
          <div class="max-w-[78%] rounded-2xl rounded-br-md bg-ink px-4 py-3 text-[13.5px] leading-7 text-white">还是有点乱，能给我分步的框架吗？不要直接写答案。</div>
        </div>

        <!-- 第 2 轮 -->
        <article class="flex gap-3">
          <span class="mt-0.5 grid size-8 flex-none place-items-center rounded-lg bg-ink text-white"><Icon icon="lucide:sparkles" class="text-[15px]" aria-hidden="true" /></span>
          <div class="min-w-0 max-w-[86%]">
            <div class="mb-1 flex items-center gap-2 text-[11.5px] text-muted"><span class="chip bg-[#f1eee6] text-ink-soft">第 2 轮 · 分步框架</span>不填数值</div>
            <div class="rounded-2xl rounded-tl-md border border-line bg-white px-4 py-3 text-[13.5px] leading-8">
              <ol class="list-decimal space-y-1 pl-5">
                <li><span v-html="renderLatex('写出绝对值级数，判断它是哪类级数、\\(p\\) 是多少，得出是否绝对收敛；')"></span></li>
                <li><span v-html="renderLatex('对原级数检查莱布尼茨两个条件：\\(u_n\\) 单调递减、\\(u_n\\to 0\\)；')"></span></li>
                <li>两条都满足 → 原级数收敛；结合第 1 步的结论，给最终定性。</li>
              </ol>
              <p class="mt-1.5">
                <span v-html="renderLatex('提示：\\(p\\) 级数 \\(\\sum \\frac{1}{n^p}\\) 在 \\(p\\le 1\\) 时发散，这条属于前置考点，你 6 天前错过一次。')"></span>
                <router-link to="/kp" class="mx-0.5 inline-flex h-5 items-center rounded bg-[#eef2f8] px-1.5 align-middle text-[11px] font-medium text-sky no-underline">[2]</router-link>
              </p>
            </div>
          </div>
        </article>

        <!-- 第 3 轮 -->
        <article class="flex gap-3">
          <span class="mt-0.5 grid size-8 flex-none place-items-center rounded-lg bg-ink text-white"><Icon icon="lucide:sparkles" class="text-[15px]" aria-hidden="true" /></span>
          <div class="min-w-0 max-w-[86%]">
            <div class="mb-1 flex items-center gap-2 text-[11.5px] text-muted"><span class="chip bg-[#e7f1ee] text-teal">第 3 轮 · 完整解析</span>附陷阱、模板、同类题</div>
            <div class="rounded-2xl rounded-tl-md border border-line bg-white px-4 py-3 text-[13.5px] leading-8">
              <p v-html="renderLatex('**① 绝对值级数：**\\(\\sum \\left|\\dfrac{(-1)^n}{\\sqrt n}\\right|=\\sum\\dfrac{1}{n^{1/2}}\\)，\\(p=\\frac12\\le1\\)，发散，故不绝对收敛。')"></p>
              <p class="mt-1.5" v-html="renderLatex('**② 原级数：**\\(u_n=\\dfrac{1}{\\sqrt n}\\) 单调递减且 \\(\\lim\\limits_{n\\to\\infty}u_n=0\\)，由莱布尼茨判别法收敛。')"></p>
              <p class="mt-1.5"><b>③ 结论：</b>收敛但不绝对收敛，即<b>条件收敛</b>。</p>
              <div class="mt-2 rounded-xl bg-[#faf8f2] px-3 py-2.5 text-[13px] leading-7">
                <p><b>易错陷阱</b>：把「通项趋于 0」当成收敛的充分条件（它只是必要条件）；跳过绝对值级数的判断。</p>
                <p class="mt-1"><b>母题模板</b>：变号级数 → 先判绝对值（<span v-html="renderLatex('\\(p\\) 级数 / 比值')"></span>）→ 再判原级数（莱布尼茨 / 定义）→ 定性三类。</p>
              </div>
              <p class="mt-1.5 text-[12.5px] text-muted">
                同类题：2019-num1-Q4、2016-num3-Q4
                <router-link to="/practice" class="mx-0.5 inline-flex h-5 items-center rounded bg-[#eef2f8] px-1.5 align-middle text-[11px] font-medium text-sky no-underline">[3]</router-link>
              </p>
            </div>

            <!-- 归因假设-验证 -->
            <div class="mt-3 rounded-2xl border border-[#d8e0ee] bg-[#f4f8fd] p-4">
              <div class="flex flex-wrap items-center gap-2">
                <span class="chip bg-[#e4eefb] text-sky">纠因假设 · METHOD_MISMATCH</span>
                <span class="text-[11.5px] text-muted">confidence 0.72 · 超过 0.6 才发起验证</span>
              </div>
              <p class="mt-2 text-[13px] leading-7 text-ink-soft">我猜你不是不会莱布尼茨判别法，而是把「先判绝对值」这一步漏掉了。用 1 道最小诊断题验证，答对就说明是方法顺序问题：</p>
              <p class="mt-2 text-[13.5px] leading-8" v-html="renderLatex('级数 \\(\\displaystyle\\sum_{n=1}^{\\infty}\\frac{(-1)^{n-1}}{n}\\) 是（　　）')"></p>
              <div class="mt-2 flex flex-wrap gap-2" role="group" aria-label="诊断题选项">
                <button
                  v-for="opt in [{ key: 'A', label: '绝对收敛' }, { key: 'B', label: '条件收敛' }, { key: 'C', label: '发散' }]"
                  :key="opt.key"
                  type="button"
                  class="h-9 rounded-lg border border-line bg-white px-3.5 text-[13px] hover:border-[#c9c2b3] aria-pressed:border-sky aria-pressed:bg-[#e4eefb]"
                  :aria-pressed="diagPicked === opt.key ? 'true' : 'false'"
                  @click="pickDiag(opt.key)"
                >{{ opt.key }} {{ opt.label }}</button>
              </div>
              <div v-if="diagResult" class="mt-3 rounded-xl bg-white px-3.5 py-3 text-[12.5px] leading-relaxed text-ink-soft">
                <template v-if="diagResult === 'accept'">
                  <b class="font-medium text-teal">验证结果：假设被接受（METHOD_MISMATCH）</b><br />
                  答对说明判别法本身没问题，问题出在「先判绝对值再判原级数」的顺序。已写入 hypothesis_test 表；掌握度 p 0.36 → <b>0.41</b>；补漏任务「p 级数判敛（前置）」已排入明天计划。
                </template>
                <template v-else>
                  <b class="font-medium text-accent-ink">验证结果：假设被推翻</b><br />
                  这道题与例题同构，答错说明不是顺序问题，而是莱布尼茨判别法的条件没记牢。已改为补前置考点「正项级数判敛」，并写入 hypothesis_test 记录。
                </template>
              </div>
            </div>
          </div>
        </article>

        <!-- 本轮追问（仅界面骨架，AI 服务未接入） -->
        <div v-for="(question, index) in extraQuestions" :key="index" class="flex justify-end">
          <div class="max-w-[78%] rounded-2xl rounded-br-md bg-ink px-4 py-3 text-[13.5px] leading-7 text-white">{{ question }}</div>
        </div>

        <!-- 回流动作 -->
        <div class="rounded-2xl border border-[#bcd9d2] bg-[#f2f8f6] p-4">
          <p class="text-[12.5px] font-medium text-teal">已回流到你的学习闭环</p>
          <ul class="mt-2 grid gap-1.5 text-[12.5px] text-ink-soft sm:grid-cols-2">
            <li class="flex items-center gap-1.5"><Icon icon="lucide:circle-check" class="text-[14px] text-teal" aria-hidden="true" />已加入错题本（wrong_type=CONCEPT）</li>
            <li class="flex items-center gap-1.5"><Icon icon="lucide:circle-check" class="text-[14px] text-teal" aria-hidden="true" />已排入 3 天后复习（第 1/3/7/15 天）</li>
            <li class="flex items-center gap-1.5"><Icon icon="lucide:circle-check" class="text-[14px] text-teal" aria-hidden="true" />已沉淀知识卡片：变号级数判敛四步</li>
            <li class="flex items-center gap-1.5"><Icon icon="lucide:circle-check" class="text-[14px] text-teal" aria-hidden="true" />已写入长期记忆：STUBBORN_MISTAKE</li>
          </ul>
          <div class="mt-3 flex flex-wrap gap-2">
            <router-link to="/wrong" class="btn btn-ghost h-8 px-3 text-[12.5px]">去错题本</router-link>
            <router-link to="/notes" class="btn btn-ghost h-8 px-3 text-[12.5px]">查看知识卡片</router-link>
            <router-link to="/plan" class="btn btn-ghost h-8 px-3 text-[12.5px]">看计划变化</router-link>
          </div>
        </div>
      </div>

      <!-- 空态 / 其他会话 -->
      <div v-else class="flex min-h-0 flex-1 items-center justify-center p-10 text-center">
        <div class="max-w-[420px]">
          <span class="mx-auto grid size-12 place-items-center rounded-2xl bg-white text-muted shadow-sm"><Icon icon="lucide:message-square" class="text-[22px]" aria-hidden="true" /></span>
          <h3 class="mt-4 font-serif text-[18px] font-semibold">{{ current.title }}</h3>
          <p class="mt-2 text-[13px] leading-relaxed text-ink-soft">{{ current.empty }}</p>
          <div class="mt-5 flex flex-wrap justify-center gap-2">
            <router-link to="/practice" class="btn btn-primary h-9">回到做题页继续</router-link>
            <button type="button" class="btn btn-ghost h-9" @click="selectThread('series')">返回级数会话</button>
          </div>
        </div>
      </div>

      <!-- 输入区 -->
      <div class="flex-none border-t border-line bg-white px-6 py-3">
        <div class="mb-2 flex flex-wrap gap-1.5">
          <button
            v-for="quick in ['再给我 1 道变式题', '把这题的步骤整理成笔记', '我卡在哪一步？']"
            :key="quick"
            type="button"
            class="rounded-full border border-line bg-white px-3 py-1.5 text-[12px] text-ink-soft hover:border-[#c9c2b3] hover:text-ink"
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
            placeholder="继续追问，或说「把刚才的整理成笔记」"
            @keydown="onKeydown"
          ></textarea>
          <button type="submit" class="btn btn-primary h-11 px-5">
            <Icon icon="lucide:send" class="text-[15px]" aria-hidden="true" />发送
          </button>
        </form>
        <p class="mt-1.5 text-[11px] text-muted">回答可能不准确，请以真题答案与本站原创解析为准；无来源支撑的句子会被引用校验器拦截。</p>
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
          <dt class="text-muted">entry_point</dt><dd class="tabular">WRONG_BOOK</dd>
          <dt class="text-muted">question_id</dt><dd class="tabular">2020-num1-Q11</dd>
          <dt class="text-muted">attempt_id</dt><dd class="tabular">att_2f9c41</dd>
          <dt class="text-muted">wrong_type</dt><dd>CONCEPT</dd>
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
        <p class="text-[12px] font-medium text-ink-soft">题目与本次作答</p>
        <p class="mt-2 text-[12px] leading-6 text-ink-soft" v-html="renderLatex('判断 \\(\\sum \\frac{(-1)^n}{\\sqrt n}\\) 的敛散性（选择 · 5 分 · 难度 ●●○）')"></p>
        <dl class="mt-2 grid grid-cols-[76px_minmax(0,1fr)] gap-y-1.5 text-[12px]">
          <dt class="text-muted">你的答案</dt><dd>绝对收敛（错）</dd>
          <dt class="text-muted">正确答案</dt><dd>条件收敛</dd>
          <dt class="text-muted">耗时</dt><dd class="tabular">96 秒</dd>
          <dt class="text-muted">tags</dt><dd>解法模板 · 易错陷阱</dd>
        </dl>
      </section>

      <section class="mt-3 rounded-xl border border-line-2 bg-white p-3.5">
        <p class="text-[12px] font-medium text-ink-soft">RAG 命中 Top5（混合检索 + 重排）</p>
        <ul class="mt-2 space-y-1.5 text-[12px]">
          <li v-for="hit in ragHits" :key="hit.name" class="flex items-center justify-between gap-2">
            <span class="truncate">{{ hit.name }}</span>
            <span class="tabular" :class="hit.teal ? 'text-teal' : 'text-amber'">{{ hit.score.toFixed(2) }}</span>
          </li>
        </ul>
        <p class="mt-2 text-[11px] text-muted">τ = 0.45：低于阈值不生成，直接拒答并提示先复习前置考点。</p>
      </section>

      <section class="mt-3 rounded-xl border border-line-2 bg-white p-3.5">
        <p class="text-[12px] font-medium text-ink-soft">Token 预算分配</p>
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
