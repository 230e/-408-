<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Icon } from '@iconify/vue'
import { useAuthStore } from '../stores/auth'
import { adminApi, questionApi } from '../api'
import { toast, wip } from '../utils/toast'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

type NavItem = { name: string; icon: string; to?: string; tag?: string }
const navGroups: { label: string; items: NavItem[] }[] = [
  {
    label: '概览',
    items: [{ name: '后台概览', icon: 'layout-dashboard', to: '/admin' }]
  },
  {
    label: '内容',
    items: [
      { name: '题库管理', icon: 'square-pen', to: '/admin/questions' },
      { name: '内容纠错闭环', icon: 'circle-check', to: '/admin/corrections' },
      { name: '考点与考频', icon: 'layers', to: '/admin/kp' }
    ]
  },
  {
    label: '运营',
    items: [
      { name: '用户管理', icon: 'users', to: '/admin/users' },
      { name: '评估仪表盘', icon: 'chart-column', to: '/admin/eval' },
      { name: '系统运营与审计', icon: 'file-text', to: '/admin/ops' }
    ]
  }
]

const pageTitle = computed(() => String(route.meta.title || '后台概览'))
const crumb = computed(() => String(route.meta.crumb || '后台 / 概览'))
const isAdmin = computed(() => auth.user?.role === 'ADMIN')
const meLoaded = ref(false)

const questionTotal = ref<number | null>(null)
const batches = ref<any[]>([])
const bellOpen = ref(false)
const bellRef = ref<HTMLElement | null>(null)
const searchText = ref('')

const notices = computed(() =>
  batches.value
    .filter((batch) => batch.status !== 'SUCCESS')
    .slice(0, 3)
    .map((batch) => ({
      id: batch.id,
      type: batch.status === 'REJECTED' ? 'IMPORT_REJECTED' : 'IMPORT_FAILED',
      time: String(batch.createdAt || '').slice(5, 16).replace('T', ' '),
      title: `导入批次 #B-${batch.id} ${batch.status}`,
      body: `${batch.fileName || '未命名文件'} · 总数 ${batch.total ?? 0} / 成功 ${batch.success ?? 0} / 失败 ${batch.failed ?? 0}`,
      href: '/admin/questions'
    }))
)
const unread = computed(() => notices.value.length)

function isActive(item: NavItem) {
  if (!item.to) return false
  if (item.to === '/admin') return route.path === '/admin'
  return route.path.startsWith(item.to)
}

function submitSearch() {
  const kw = searchText.value.trim()
  router.push({ path: '/admin/questions', query: kw ? { kw } : {} })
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
    // 401 由 http 层统一处理
  } finally {
    meLoaded.value = true
  }
  try {
    const page = await questionApi.list({ page: 1, size: 1 })
    questionTotal.value = Number(page?.total ?? 0)
  } catch {
    questionTotal.value = null
  }
  try {
    const page = await adminApi.batches(1, 5)
    batches.value = page?.list || []
  } catch {
    batches.value = []
  }
})

onBeforeUnmount(() => document.removeEventListener('click', onDocumentClick))
</script>

<template>
  <div class="flex h-full min-h-0">
    <aside class="app-sidebar">
      <router-link class="app-brand" to="/admin" aria-label="数研 · 返回后台概览">
        <span class="app-brand-mark" aria-hidden="true">数</span>
        <span class="leading-tight">
          <span class="block text-[15px] font-semibold tracking-wide">数研 · 管理后台</span>
          <span class="block text-[10.5px] tracking-[0.18em] text-white/45">ADMIN CONSOLE</span>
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
          <span class="grid size-9 flex-none place-items-center rounded-full bg-white/10 text-[13px] font-semibold text-white">管</span>
          <span class="min-w-0 flex-1 leading-tight">
            <span class="block truncate text-[13px] font-medium text-white">内容管理员</span>
            <span class="block truncate text-[11px] text-white/50">ADMIN · 题库与内容</span>
          </span>
          <router-link to="/home" class="grid size-7 place-items-center rounded-md text-white/45 hover:bg-white/10 hover:text-white" aria-label="返回前台" title="返回前台">
            <Icon icon="lucide:house" class="text-[15px]" aria-hidden="true" />
          </router-link>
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
              placeholder="搜索 source_code 或题干"
              class="min-w-0 flex-1 bg-transparent text-[13px] text-ink outline-none placeholder:text-[#9aa1ac]"
              @keyup.enter="submitSearch"
            />
          </label>
        </div>
        <router-link class="tb-chip" to="/admin/questions" title="进入题库管理">
          <Icon icon="lucide:book-open" class="text-[14px] text-accent" aria-hidden="true" />
          <span>题库 <b class="tabular font-semibold text-ink">{{ questionTotal == null ? '—' : questionTotal.toLocaleString() }}</b> 题</span>
        </router-link>
        <button type="button" class="tb-chip" title="AI 服务本期未接入" @click="wip('AI 配额')">
          <Icon icon="lucide:sparkles" class="text-[14px] text-[#2e5a8f]" aria-hidden="true" />
          <span>AI 配额 <b class="tabular font-semibold text-ink">—</b>/—</span>
        </button>
        <div ref="bellRef" class="relative">
          <button type="button" class="tb-icon-btn" aria-haspopup="dialog" :aria-expanded="String(bellOpen)" :aria-label="`后台待办，${unread} 条未读`" @click.stop="bellOpen = !bellOpen">
            <Icon icon="lucide:bell" class="text-[16px]" aria-hidden="true" />
            <span v-if="unread" class="tb-dot">{{ unread }}</span>
          </button>
          <div v-if="bellOpen" class="pop" style="right: 0; top: 44px; width: 380px; max-width: calc(100vw - 32px)" role="dialog" aria-label="后台待办">
            <div class="flex items-center justify-between border-b border-line-2 px-4 py-3">
              <div>
                <p class="text-[13px] font-semibold text-ink">后台待办</p>
                <p class="text-[11px] text-muted">工单 / 导入批次 / 导出队列 · 写操作均记审计</p>
              </div>
              <button type="button" class="text-[12px] text-[#2e5a8f] hover:underline" @click="bellOpen = false">全部已读</button>
            </div>
            <ul class="max-h-[340px] overflow-y-auto p-1.5">
              <li v-if="!notices.length" class="px-3 py-8 text-center text-[12.5px] text-muted">待办已处理完。</li>
              <li v-for="notice in notices" :key="notice.id" class="rounded-lg px-3 py-3 hover:bg-[#fbfaf6]">
                <div class="flex items-center gap-2">
                  <span class="chip bg-accent/10 text-accent-ink">{{ notice.type }}</span>
                  <span class="text-[11px] text-muted">{{ notice.time }}</span>
                </div>
                <p class="mt-1.5 text-[13px] font-medium text-ink">{{ notice.title }}</p>
                <p class="mt-1 text-[12px] leading-relaxed text-ink-soft">{{ notice.body }}</p>
                <div class="mt-2 flex items-center gap-2">
                  <button type="button" class="btn btn-primary h-7 px-3 text-[12px]" @click="openNotice(notice.href)">查看失败行</button>
                  <button type="button" class="btn btn-quiet h-7 px-2.5 text-[12px]" @click="openNotice('/admin')">
                    查看后台概览 <Icon icon="lucide:arrow-right" class="text-[12px]" aria-hidden="true" />
                  </button>
                </div>
              </li>
            </ul>
            <div class="flex items-center justify-between border-t border-line-2 px-4 py-2.5 text-[11.5px] text-muted">
              <span>写操作均记审计日志</span>
              <router-link to="/admin" class="text-[#2e5a8f] hover:underline">查看后台概览</router-link>
            </div>
          </div>
        </div>
        <span class="grid size-9 flex-none place-items-center rounded-full bg-ink text-[13px] font-semibold text-white" aria-label="内容管理员">管</span>
      </header>

      <main tabindex="0" class="min-h-0 min-w-0 flex-1 overflow-y-auto">
        <div v-if="meLoaded && !isAdmin" class="mx-auto max-w-[1240px] px-7 pt-5">
          <p class="rounded-xl border border-[#eec4b8] bg-accent/10 px-4 py-3 text-[12.5px] leading-relaxed text-accent-ink" role="alert">
            当前账号不是 ADMIN 角色，后台接口会返回 403。请用管理员账号重新登录后再操作（演示账号可在数据库中升级为 ADMIN）。
          </p>
        </div>
        <router-view />
      </main>
    </div>
  </div>
</template>
