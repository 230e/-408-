<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { flagApi, listApi } from '../api'
import { toast } from '../utils/toast'

const EXAM_LABEL: Record<string, string> = { NUM1: '数一', NUM2: '数二', NUM3: '数三' }
const TYPE_LABEL: Record<number, string> = { 1: '选择', 2: '填空', 3: '解答' }

const tab = ref<'lists' | 'fav' | 'redo'>('lists')
const loading = ref(true)
const lists = ref<any[]>([])
const favs = ref<any[]>([])
const redos = ref<any[]>([])
const detail = ref<any | null>(null)
const detailLoading = ref(false)

const tabItems = computed(() => [
  { key: 'lists' as const, label: '我的题单', count: lists.value.length },
  { key: 'fav' as const, label: '收藏', count: favs.value.length },
  { key: 'redo' as const, label: '二刷标记', count: redos.value.length }
])

function formatDate(value: any) {
  const text = String(value || '')
  return text.length >= 10 ? text.slice(5, 10) : text || '—'
}
function qTypeLabel(qType: any) {
  return TYPE_LABEL[Number(qType)] || '题目'
}
function kpText(row: any) {
  const names = row?.kpNames || []
  return names.length ? names.join(' · ') : '未挂考点'
}
function listPercent(list: any) {
  const count = Number(list.count || 0)
  if (!count) return 0
  return Math.min(100, Math.round((Number(list.doneCount || 0) / count) * 100))
}
function sampleMore(list: any) {
  return Math.max(0, Number(list.count || 0) - 3)
}
function listTypeLabel(list: any) {
  const name = String(list.name || '')
  if (name.includes('薄弱')) return { text: '薄弱', cls: 'bg-accent/10 text-accent-ink' }
  if (name.includes('模考')) return { text: '模考', cls: 'bg-[#fdf3e1] text-[#7a5010]' }
  return { text: '自定义', cls: 'bg-[#f1eee6] text-ink-soft' }
}

async function load() {
  loading.value = true
  const [listsRes, favRes, redoRes] = await Promise.allSettled([
    listApi.lists(),
    flagApi.list('FAVORITE'),
    flagApi.list('REDO')
  ])
  lists.value = listsRes.status === 'fulfilled' ? listsRes.value || [] : []
  favs.value = favRes.status === 'fulfilled' ? favRes.value || [] : []
  redos.value = redoRes.status === 'fulfilled' ? redoRes.value || [] : []
  loading.value = false
}

async function openList(list: any) {
  detailLoading.value = true
  try {
    const data = await listApi.items(Number(list.id), 1, 50)
    detail.value = data
    requestAnimationFrame(() => {
      document.getElementById('list-detail')?.scrollIntoView({ behavior: 'smooth', block: 'start' })
    })
  } catch (error: any) {
    toast(error?.message || '加载题单详情失败')
  } finally {
    detailLoading.value = false
  }
}

function closeDetail() {
  detail.value = null
}

async function renameList(list: any) {
  const name = window.prompt('重命名题单', list.name)
  if (name == null || !name.trim()) return
  try {
    await listApi.update(Number(list.id), { name: name.trim(), description: list.description || '' })
    toast('题单已重命名')
    if (detail.value?.list?.id === list.id) {
      detail.value.list.name = name.trim()
    }
    await load()
  } catch (error: any) {
    toast(error?.message || '重命名失败')
  }
}

async function createList() {
  const name = window.prompt('题单名称（最多 64 字）')
  if (name == null || !name.trim()) return
  try {
    await listApi.create({ name: name.trim() })
    toast('题单已创建')
    await load()
  } catch (error: any) {
    toast(error?.message || '创建题单失败')
  }
}

async function removeFav(row: any) {
  try {
    await flagApi.remove(Number(row.questionId), 'FAVORITE')
    favs.value = favs.value.filter((item) => Number(item.questionId) !== Number(row.questionId))
    toast('已取消收藏（题号墙星标同步移除）')
  } catch (error: any) {
    toast(error?.message || '取消收藏失败')
  }
}

onMounted(load)
</script>

<template>
  <div class="mx-auto max-w-[1240px] px-7 py-6">
    <section class="rounded-2xl border border-line bg-white p-5">
      <div class="flex flex-wrap items-end justify-between gap-4">
        <div>
          <h2 class="font-serif text-[22px] font-semibold">题单与收藏</h2>
          <p class="mt-1 text-[13px] text-muted">自定义题单（每个题单最多 200 题）· 收藏 · 二刷标记。二刷时前端「遮住答案重做」，不计入有效刷题量。</p>
        </div>
        <div class="flex items-center gap-1 rounded-xl bg-[#f4f1ea] p-1" role="tablist" aria-label="分组">
          <button
            v-for="item in tabItems"
            :key="item.key"
            type="button"
            role="tab"
            class="h-9 rounded-lg px-4 text-[13px] font-medium text-ink-soft aria-selected:bg-white aria-selected:text-ink aria-selected:shadow-sm"
            :aria-selected="String(tab === item.key)"
            @click="tab = item.key; detail = null"
          >
            {{ item.label }} <span class="tabular text-muted">{{ item.count }}</span>
          </button>
        </div>
      </div>
    </section>

    <!-- 我的题单 -->
    <template v-if="tab === 'lists'">
      <section v-if="lists.length" class="mt-5 grid gap-5 md:grid-cols-2 xl:grid-cols-3">
        <article v-for="list in lists" :key="list.id" class="flex flex-col rounded-2xl border border-line bg-white p-5">
          <div class="flex items-start justify-between gap-3">
            <div class="min-w-0">
              <h3 class="font-serif text-[17px] font-semibold">{{ list.name }}</h3>
              <p class="mt-1 text-[12.5px] text-ink-soft">{{ list.description || '暂无描述' }}</p>
            </div>
            <span class="chip flex-none" :class="listTypeLabel(list).cls">{{ listTypeLabel(list).text }}</span>
          </div>
          <div class="mt-4 flex items-baseline gap-2">
            <b class="tabular font-serif text-[26px] font-semibold leading-none">{{ list.count }}</b>
            <span class="text-[12.5px] text-muted">/ 200 题 · 已做 {{ list.doneCount }} 题</span>
          </div>
          <div class="mbar mt-3"><span :style="{ width: `${listPercent(list)}%`, background: '#2e5a8f' }"></span></div>
          <div class="mt-3 flex flex-wrap gap-1.5">
            <span v-for="code in (list.sample || []).slice(0, 3)" :key="code" class="chip bg-[#f1eee6] text-ink-soft">{{ code }}</span>
            <span v-if="sampleMore(list)" class="chip bg-[#f1eee6] text-ink-soft">+{{ sampleMore(list) }}</span>
            <span v-if="!list.count" class="text-[12px] text-muted">题单为空：从题号墙或做题页加入题目</span>
          </div>
          <div class="mt-4 flex flex-wrap gap-2 border-t border-line-2 pt-3.5">
            <router-link to="/practice" class="btn btn-primary h-8 px-3 text-[12.5px]">开始刷</router-link>
            <button type="button" class="btn btn-ghost h-8 px-3 text-[12.5px]" :disabled="detailLoading" @click="openList(list)">查看题目</button>
            <button type="button" class="btn btn-quiet h-8 px-2.5 text-[12.5px]" @click="renameList(list)">重命名</button>
          </div>
        </article>
      </section>

      <section v-else-if="!loading" class="mt-5 rounded-2xl border border-dashed border-[#d6cfbf] bg-white/60 px-5 py-8 text-center">
        <p class="text-[13px] text-muted">还没有题单：新建一个题单，把要反复刷的题收在一起（每个题单最多 200 题）。</p>
        <button type="button" class="btn btn-primary mt-4 h-9 px-5 text-[13px]" @click="createList">新建题单</button>
      </section>

      <!-- 题单题目清单 -->
      <section v-if="detail" id="list-detail" class="mt-5 rounded-2xl border border-line bg-white p-5">
        <div class="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h3 class="text-[15px] font-semibold">{{ detail.list.name }} · 题目清单</h3>
            <p class="mt-1 text-[12.5px] text-muted">
              共 {{ detail.list.count }} 题 · 显示前 {{ detail.page.list.length }} 题 · 按加入时间排序
            </p>
          </div>
          <button type="button" class="btn btn-ghost h-8 px-3 text-[12.5px]" @click="closeDetail">收起</button>
        </div>
        <div v-if="detail.page.list.length" class="mt-4 grid gap-2.5 lg:grid-cols-2">
          <div
            v-for="(row, idx) in detail.page.list"
            :key="row.questionId"
            class="flex flex-wrap items-center gap-x-3 gap-y-1 rounded-xl border border-line-2 px-3.5 py-3 text-[12.5px]"
          >
            <span class="tabular text-muted">{{ String(idx + 1).padStart(2, '0') }}</span>
            <span class="font-medium">{{ row.year }} · {{ EXAM_LABEL[row.examType] || '数学' }} · {{ row.qNo }}</span>
            <span class="chip bg-[#f1eee6] text-ink-soft">{{ qTypeLabel(row.qType) }}</span>
            <span class="min-w-0 flex-1 truncate text-ink-soft">{{ kpText(row) }}</span>
            <span :class="row.lastCorrect === 1 ? 'text-teal' : row.lastCorrect === 0 ? 'text-accent-ink' : 'text-muted'">
              {{ row.lastCorrect === 1 ? '做对' : row.lastCorrect === 0 ? '做错' : '未做' }}
            </span>
            <router-link :to="`/question/${row.questionId}`" class="text-sky hover:underline">去做题</router-link>
          </div>
        </div>
        <p v-else class="mt-4 text-[12.5px] text-muted">这个题单还没有题目。</p>
      </section>
    </template>

    <!-- 收藏 -->
    <section v-if="tab === 'fav'" class="mt-5 rounded-2xl border border-line bg-white">
      <div class="flex flex-wrap items-center justify-between gap-3 border-b border-line px-5 py-4">
        <p class="text-[13px] text-ink-soft">收藏用于「重点题反复看」，与错题本互不影响：错题记错因，收藏记关注。</p>
        <router-link to="/practice" class="btn btn-ghost h-8 px-3 text-[12.5px]">在题号墙以星标查看</router-link>
      </div>
      <div v-if="favs.length" class="overflow-x-auto">
        <table class="tbl">
          <thead>
            <tr><th>题目</th><th>考点</th><th>题型</th><th>收藏时间</th><th></th></tr>
          </thead>
          <tbody>
            <tr v-for="row in favs" :key="row.questionId">
              <td class="font-medium">{{ row.year }} · {{ EXAM_LABEL[row.examType] || '数学' }} · {{ row.qNo }}</td>
              <td class="text-ink-soft">{{ kpText(row) }}</td>
              <td><span class="chip bg-[#f1eee6] text-ink-soft">{{ qTypeLabel(row.qType) }}</span></td>
              <td class="tabular text-muted">{{ formatDate(row.flaggedAt) }}</td>
              <td class="whitespace-nowrap text-right">
                <router-link :to="`/question/${row.questionId}`" class="text-sky hover:underline">去做题</router-link>
                <span class="mx-1.5 text-line">|</span>
                <button type="button" class="text-muted hover:text-accent" @click="removeFav(row)">取消收藏</button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <div v-else class="px-5 py-6">
        <div class="rounded-2xl border border-dashed border-[#d6cfbf] bg-white/60 px-4 py-4 text-[12.5px] leading-relaxed text-muted">
          还没有收藏：在做题页点「收藏」，或到题号墙用星标筛选重点题。
        </div>
      </div>
    </section>

    <!-- 二刷标记 -->
    <section v-if="tab === 'redo'" class="mt-5 rounded-2xl border border-line bg-white">
      <div class="flex flex-wrap items-center justify-between gap-3 border-b border-line px-5 py-4">
        <p class="text-[13px] text-ink-soft">二刷时打开「遮住答案重做」，作答不计入首次观测，只用于检验是否真的掌握。</p>
        <span class="chip bg-[#f1eee6] text-ink-soft">二刷率 = 二刷题数 / 已做真题数</span>
      </div>
      <div v-if="redos.length" class="overflow-x-auto">
        <table class="tbl">
          <thead>
            <tr><th>题目</th><th>考点</th><th>上次结果</th><th>标记时间</th><th></th></tr>
          </thead>
          <tbody>
            <tr v-for="row in redos" :key="row.questionId">
              <td class="font-medium">{{ row.year }} · {{ EXAM_LABEL[row.examType] || '数学' }} · {{ row.qNo }}</td>
              <td class="text-ink-soft">{{ kpText(row) }}</td>
              <td>
                <span :class="row.lastCorrect === 1 ? 'text-teal' : row.lastCorrect === 0 ? 'text-accent-ink' : 'text-muted'">
                  {{ row.lastCorrect === 1 ? '做对' : row.lastCorrect === 0 ? '做错' : '未做' }}
                </span>
                <span v-if="row.lastAttemptAt" class="text-muted"> · {{ formatDate(row.lastAttemptAt) }}</span>
              </td>
              <td class="tabular text-muted">{{ formatDate(row.flaggedAt) }}</td>
              <td class="whitespace-nowrap text-right">
                <router-link :to="`/question/${row.questionId}?hide=1`" class="text-sky hover:underline">遮住答案重做</router-link>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <div v-else class="px-5 py-6">
        <div class="rounded-2xl border border-dashed border-[#d6cfbf] bg-white/60 px-4 py-4 text-[12.5px] leading-relaxed text-muted">
          还没有二刷标记：在做题页或题号墙把要二刷的题标为「二刷」。
        </div>
      </div>
    </section>
  </div>
</template>
