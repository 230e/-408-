<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Icon } from '@iconify/vue'
import { useAuthStore } from '../stores/auth'
import { reviewApi } from '../api'
import { toast, wip } from '../utils/toast'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const EXAM_LABEL: Record<string, string> = { NUM1: '数学一', NUM2: '数学二', NUM3: '数学三' }

type NavItem = { name: string; icon: string; to?: string; tag?: string }
const navGroups: { label: string; items: NavItem[] }[] = [
  {
    label: '学习',
    items: [
      { name: '工作台', icon: 'layout-dashboard', to: '/home' },
      { name: '真题题号墙', icon: 'layout-grid', to: '/practice' },
      { name: '考点图谱', icon: 'layers', to: '/kp' },
      { name: '公式速查', icon: 'sigma', to: '/formulas' },
      { name: 'AI 专属解答', icon: 'sparkles', tag: 'AI', to: '/tutor' }
    ]
  },
  {
    label: '复盘',
    items: [
      { name: '错题本', icon: 'notebook-pen', to: '/wrong' },
      { name: '学情报告', icon: 'chart-line', to: '/report' },
      { name: '我的笔记', icon: 'file-text', to: '/notes' }
    ]
  },
  {
    label: '规划',
    items: [
      { name: '学习计划', icon: 'calendar-days', tag: 'AI', to: '/plan' },
      { name: '整卷模考', icon: 'timer', to: '/mock' },
      { name: '年份考点热力图', icon: 'grid-3x3', to: '/heatmap' }
    ]
  },
  {
    label: '工具',
    items: [{ name: '题单与收藏', icon: 'bookmark', to: '/collections' }]
  },
  {
    label: '管理',
    items: [
      { name: '管理后台', icon: 'settings', tag: 'ADMIN', to: '/admin' },
      { name: '评估仪表盘', icon: 'chart-column', to: '/admin/eval' }
    ]
  }
]

const searchHints = [
  { label: '真题题号墙 · 逐年刷真题', to: '/practice', kind: '真题', icon: 'square-pen' },
  { label: '考点 · 等价无穷小', to: '/kp', kind: '考点', icon: 'layers' },
  { label: '考点 · 洛必达法则', to: '/kp', kind: '考点', icon: 'layers' },
  { label: '错题本 · 遮住答案重做', to: '/wrong', kind: '复盘', icon: 'notebook-pen' }
]

const examLabel = computed(() => EXAM_LABEL[auth.examType] || '数学一')
const avatarChar = computed(() => (auth.nickname || '同学').slice(0, 1))
const targetScore = computed(() => auth.profile?.targetScore || 130)
const examDate = computed(() => auth.profile?.examDate || '2027-12-18T08:30:00+08:00')
const daysLeft = computed(() => {
  const diff = new Date(examDate.value).getTime() - Date.now()
  return Math.max(0, Math.ceil(diff / 86400000))
})
const pageTitle = computed(() => String(route.meta.title || '数研'))
const crumb = computed(() => String(route.meta.crumb || '数研 / 工作台'))

const reviews = ref<any[]>([])
const bellOpen = ref(false)
const bellRef = ref<HTMLElement | null>(null)

const notices = computed(() =>
  reviews.value.slice(0, 3).map((item) => ({
    id: item.id,
    type: 'REVIEW_DUE',
    time: String(item.dueAt || '').slice(5, 16).replace('T', ' '),
    title: `${item.sourceCode || `第 ${item.qNo ?? '?'} 题`} 到期复习`,
    body: `复习阶段第 ${(item.stage ?? 0) + 1} 档 · ${item.overdue ? '已逾期，建议先做' : '今天到期'}`,
    href: '/wrong'
  }))
)
const unread = computed(() => notices.value.length)

const searchOpen = ref(false)
const searchText = ref('')
const hintList = computed(() => {
  const q = searchText.value.trim()
  return q ? searchHints.filter((h) => h.label.includes(q)) : searchHints
})

function isActive(item: NavItem) {
  return Boolean(item.to && route.path.startsWith(item.to))
}

function goHint(hint: { to: string }) {
  searchOpen.value = false
  searchText.value = ''
  router.push(hint.to)
}

function openNotice(href: string) {
  bellOpen.value = false
  router.push(href)
}

async function logout() {
  await auth.logout()
  toast('已退出登录')
  router.push('/login')
}

function onDocumentClick(event: MouseEvent) {
  const target = event.target as Node
  if (bellRef.value && !bellRef.value.contains(target)) {
    bellOpen.value = false
  }
}

onMounted(async () => {
  document.addEventListener('click', onDocumentClick)
  if (!auth.isLoggedIn) {
    return
  }
  try {
    await auth.fetchMe()
  } catch {
    return
  }
  try {
    reviews.value = await reviewApi.today()
  } catch {
    reviews.value = []
  }
})

onBeforeUnmount(() => document.removeEventListener('click', onDocumentClick))
</script>

<template>
  <div class="flex h-full min-h-0">
    <aside class="app-sidebar">
      <router-link class="app-brand" to="/home" aria-label="数研 · 返回工作台">
        <span class="app-brand-mark" aria-hidden="true">数</span>
        <span class="leading-tight">
          <span class="block text-[15px] font-semibold tracking-wide">数研 · 考研数学</span>
          <span class="block text-[10.5px] tracking-[0.18em] text-white/45">MATH DRILL STUDIO</span>
        </span>
      </router-link>
      <nav class="sb-scroll" aria-label="主导航">
        <div v-for="group in navGroups" :key="group.label">
          <p class="sb-group-label">{{ group.label }}</p>
          <template v-for="item in group.items" :key="item.name">
            <router-link v-if="item.to" class="sb-link" :to="item.to" :aria-current="isActive(item) ? 'page' : undefined">
              <Icon :icon="`lucide:${item.icon}`" class="text-[16px] opacity-90" aria-hidden="true" />
              <span>{{ item.name }}</span>
              <span v-if="item.tag" class="sb-tag">{{ item.tag }}</span>
            </router-link>
            <button v-else type="button" class="sb-link" @click="wip(item.name)">
              <Icon :icon="`lucide:${item.icon}`" class="text-[16px] opacity-90" aria-hidden="true" />
              <span>{{ item.name }}</span>
              <span v-if="item.tag" class="sb-tag">{{ item.tag }}</span>
            </button>
          </template>
        </div>
      </nav>
      <div class="sb-foot">
        <div class="flex items-center gap-2.5">
          <span class="grid size-9 flex-none place-items-center rounded-full bg-white/10 text-[13px] font-semibold text-white">{{ avatarChar }}</span>
          <span class="min-w-0 flex-1 leading-tight">
            <span class="block truncate text-[13px] font-medium text-white">{{ auth.nickname }}</span>
            <span class="block truncate text-[11px] text-white/50">{{ examLabel }} · 目标 {{ targetScore }} 分</span>
          </span>
          <button type="button" class="grid size-7 place-items-center rounded-md text-white/45 hover:bg-white/10 hover:text-white" aria-label="退出登录" title="退出登录" @click="logout">
            <Icon icon="lucide:log-out" class="text-[15px]" aria-hidden="true" />
          </button>
        </div>
      </div>
    </aside>

    <div class="flex min-w-0 flex-1 flex-col">
      <header class="app-topbar">
        <div class="min-w-0">
          <p class="truncate text-[10.5px] tracking-[0.14em] text-muted">{{ crumb }}</p>
          <h1 class="truncate font-serif text-[17px] font-semibold leading-tight text-ink">{{ pageTitle }}</h1>
        </div>
        <div class="relative ml-auto hidden min-w-0 max-w-[320px] flex-1 md:block">
          <label class="flex h-9 items-center gap-2 rounded-lg border border-line bg-white px-3 text-muted focus-within:border-[#2e5a8f] focus-within:ring-3 focus-within:ring-[#2e5a8f]/15">
            <span class="sr-only">搜索题目、考点或公式</span>
            <Icon icon="lucide:search" class="text-[15px]" aria-hidden="true" />
            <input
              v-model="searchText"
              type="search"
              autocomplete="off"
              placeholder="搜索题目、考点或公式"
              class="min-w-0 flex-1 bg-transparent text-[13px] text-ink outline-none placeholder:text-[#9aa1ac]"
              @focus="searchOpen = true"
            />
          </label>
          <div v-if="searchOpen" class="pop p-1.5" style="left: 0; right: 0; top: 44px" role="listbox" aria-label="搜索建议">
            <template v-if="hintList.length">
              <button
                v-for="hint in hintList"
                :key="hint.label"
                type="button"
                class="flex w-full items-center gap-2.5 rounded-lg px-2.5 py-2 text-[12.5px] text-ink hover:bg-[#fbfaf6]"
                @click="goHint(hint)"
              >
                <Icon :icon="`lucide:${hint.icon}`" class="text-[14px] text-muted" aria-hidden="true" />
                <span class="min-w-0 flex-1 truncate text-left">{{ hint.label }}</span>
                <span class="chip bg-[#f1eee6] text-muted">{{ hint.kind }}</span>
              </button>
            </template>
            <p v-else class="px-3 py-3 text-[12.5px] text-muted">未找到匹配项，可试试「等价无穷小」「题号墙」。</p>
          </div>
        </div>
        <button type="button" class="tb-chip" title="考试日" @click="wip('学习计划')">
          <Icon icon="lucide:calendar-days" class="text-[14px] text-accent" aria-hidden="true" />
          <span>距初试 <b class="tabular font-semibold text-ink">{{ daysLeft }}</b> 天</span>
        </button>
        <button type="button" class="tb-chip" title="AI 日配额" @click="router.push('/tutor')">
          <Icon icon="lucide:sparkles" class="text-[14px] text-[#2e5a8f]" aria-hidden="true" />
          <span>AI 额度 <b class="tabular font-semibold text-ink">30</b>/30</span>
        </button>
        <div ref="bellRef" class="relative">
          <button type="button" class="tb-icon-btn" aria-haspopup="dialog" :aria-expanded="String(bellOpen)" :aria-label="`主动消息，${unread} 条未读`" @click.stop="bellOpen = !bellOpen">
            <Icon icon="lucide:bell" class="text-[16px]" aria-hidden="true" />
            <span v-if="unread" class="tb-dot">{{ unread }}</span>
          </button>
          <div v-if="bellOpen" class="pop" style="right: 0; top: 44px; width: 380px; max-width: calc(100vw - 32px)" role="dialog" aria-label="主动消息">
            <div class="flex items-center justify-between border-b border-line-2 px-4 py-3">
              <div>
                <p class="text-[13px] font-semibold text-ink">主动微教练</p>
                <p class="text-[11px] text-muted">事件触发 · 每日最多 3 条 · 需你确认才写入计划</p>
              </div>
              <button type="button" class="text-[12px] text-[#2e5a8f] hover:underline" @click="bellOpen = false">全部已读</button>
            </div>
            <ul class="max-h-[340px] overflow-y-auto p-1.5">
              <li v-if="!notices.length" class="px-3 py-8 text-center text-[12.5px] text-muted">今天的主动消息已处理完，专注刷题即可。</li>
              <li v-for="notice in notices" :key="notice.id" class="rounded-lg px-3 py-3 hover:bg-[#fbfaf6]">
                <div class="flex items-center gap-2">
                  <span class="chip bg-accent/10 text-accent-ink">{{ notice.type }}</span>
                  <span class="text-[11px] text-muted">{{ notice.time }}</span>
                </div>
                <p class="mt-1.5 text-[13px] font-medium text-ink">{{ notice.title }}</p>
                <p class="mt-1 text-[12px] leading-relaxed text-ink-soft">{{ notice.body }}</p>
                <div class="mt-2 flex items-center gap-2">
                  <button type="button" class="btn btn-primary h-7 px-3 text-[12px]" @click="openNotice(notice.href)">去复习</button>
                  <button type="button" class="btn btn-quiet h-7 px-2.5 text-[12px]" @click="openNotice('/kp')">
                    查看依据 <Icon icon="lucide:arrow-right" class="text-[12px]" aria-hidden="true" />
                  </button>
                </div>
              </li>
            </ul>
            <div class="flex items-center justify-between border-t border-line-2 px-4 py-2.5 text-[11.5px] text-muted">
              <span>幂等去重：同一事件当天只推一次</span>
              <button type="button" class="text-[#2e5a8f] hover:underline" @click="wip('学习计划')">查看学习计划</button>
            </div>
          </div>
        </div>
        <button type="button" class="grid size-9 flex-none place-items-center rounded-full bg-ink text-[13px] font-semibold text-white" aria-label="个人工作台" @click="wip('工作台')">{{ avatarChar }}</button>
      </header>

      <main tabindex="0" class="min-h-0 min-w-0 flex-1 overflow-y-auto">
        <router-view />
      </main>
    </div>
  </div>
</template>
