<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { Icon } from '@iconify/vue'
import { aiApi, kpApi, noteApi } from '../api'
import { useAuthStore } from '../stores/auth'
import { renderLatex } from '../utils/latex'
import { toast } from '../utils/toast'

const auth = useAuthStore()

const notes = ref<any[]>([])
const exports = ref<any[]>([])
const loading = ref(true)
const errorMsg = ref('')
const filter = ref<'all' | 'AI' | 'USER'>('all')
const activeId = ref<number | null>(null)

const kpOptions = ref<any[]>([])
const modalOpen = ref(false)
const modalMode = ref<'create' | 'edit'>('create')
const saving = ref(false)
const exportingType = ref<string | null>(null)

async function exportNote(exportType: 'MARKDOWN' | 'PDF' | 'ANKI_CSV') {
  if (exportingType.value) return
  const kpId = activeNote.value?.kpId ?? null
  if (!kpId) {
    toast('该笔记未关联考点，无法生成 AI 导出')
    return
  }
  exportingType.value = exportType
  try {
    const res = await aiApi.exportNotes({
      kpId,
      exportType,
      scope: { includeSteps: true, includePitfalls: true, includePersonalNote: true }
    })
    toast(`已生成 ${EXPORT_LABEL[exportType] || exportType}（引用 ${res?.citations?.length ?? 0} 条${res?.indexed ? '，已写入个人语料' : ''}）`)
    if (res?.downloadUrl) {
      window.open(res.downloadUrl, '_blank')
    }
    await load()
  } catch (error: any) {
    toast(error?.message || 'AI 导出失败')
  } finally {
    exportingType.value = null
  }
}
const form = ref<{ title: string; kpId: number | null; personal: string }>({ title: '', kpId: null, personal: '' })

const aiCount = computed(() => notes.value.filter((n) => n.source === 'AI').length)
const userCount = computed(() => notes.value.filter((n) => n.source === 'USER').length)
const visibleNotes = computed(() => notes.value.filter((n) => filter.value === 'all' || n.source === filter.value))
const activeNote = computed(() => {
  const visible = visibleNotes.value
  return visible.find((n) => n.id === activeId.value) || visible[0] || null
})

const EXPORT_LABEL: Record<string, string> = { MARKDOWN: 'Markdown', PDF: 'PDF', ANKI_CSV: 'Anki CSV' }

function fmtDateTime(value: any, short = false) {
  const s = String(value || '').replace('T', ' ')
  return short ? s.slice(5, 16) : s.slice(0, 16)
}

function stepTitle(step: any) {
  return Array.isArray(step) ? step[0] : step?.title || ''
}

function stepBody(step: any) {
  return Array.isArray(step) ? step[1] : step?.body || ''
}

function setFilter(key: 'all' | 'AI' | 'USER') {
  filter.value = key
  const first = visibleNotes.value[0]
  if (first) {
    activeId.value = first.id
  }
}

function selectNote(id: number) {
  activeId.value = id
}

function collectLeaves(nodes: any[], out: any[] = []) {
  for (const node of nodes || []) {
    if (Number(node.level) === 3) {
      out.push({ id: Number(node.id), name: node.name })
    }
    if (node.children?.length) {
      collectLeaves(node.children, out)
    }
  }
  return out
}

function openCreate() {
  modalMode.value = 'create'
  form.value = { title: '', kpId: kpOptions.value[0]?.id ?? null, personal: '' }
  modalOpen.value = true
}

function openEdit() {
  if (!activeNote.value) return
  modalMode.value = 'edit'
  form.value = {
    title: activeNote.value.title || '',
    kpId: activeNote.value.kpId ?? null,
    personal: activeNote.value.personal || ''
  }
  modalOpen.value = true
}

async function saveNote() {
  const title = form.value.title.trim()
  if (!title) {
    toast('请先填写笔记标题')
    return
  }
  saving.value = true
  try {
    let saved: any
    if (modalMode.value === 'create') {
      saved = await noteApi.create({ title, kpId: form.value.kpId, personal: form.value.personal })
      toast('已保存手写卡片（source=USER），按 1/3/7/15 天排入复习排期')
    } else if (activeNote.value) {
      saved = await noteApi.update(activeNote.value.id, { title, kpId: form.value.kpId, personal: form.value.personal })
      toast('已保存修改' + (activeNote.value.source === 'AI' ? '，AI 原始版本仍保留在卡片中' : ''))
    }
    modalOpen.value = false
    await load()
    if (saved?.id) {
      activeId.value = saved.id
    }
  } catch (error: any) {
    toast(error?.message || '保存失败')
  } finally {
    saving.value = false
  }
}

async function load() {
  loading.value = true
  errorMsg.value = ''
  try {
    const [list, exps] = await Promise.all([noteApi.list(), noteApi.exports()])
    notes.value = list || []
    exports.value = exps || []
    if (!notes.value.some((n) => n.id === activeId.value)) {
      activeId.value = notes.value[0]?.id ?? null
    }
  } catch (error: any) {
    errorMsg.value = error?.message || '笔记加载失败'
    notes.value = []
    exports.value = []
  } finally {
    loading.value = false
  }
}

onMounted(async () => {
  kpApi
    .tree(auth.examType)
    .then((tree) => {
      kpOptions.value = collectLeaves(tree || [])
    })
    .catch(() => {
      kpOptions.value = []
    })
  await load()
})
</script>

<template>
  <div class="mx-auto max-w-[1240px] px-7 py-6">
    <div class="grid gap-5 lg:grid-cols-[308px_minmax(0,1fr)]">
      <!-- 列表 -->
      <aside class="min-w-0 space-y-4">
        <div class="flex items-center justify-between">
          <div>
            <h2 class="font-serif text-[20px] font-semibold">我的笔记</h2>
            <p class="mt-0.5 text-[12px] text-muted">AI 导出与手写卡片统一管理</p>
          </div>
          <button type="button" id="new-note" class="btn btn-ghost h-8 px-3 text-[12.5px]" @click="openCreate">
            <Icon icon="lucide:plus" aria-hidden="true" class="text-[14px]" />新建
          </button>
        </div>
        <div class="flex items-center gap-1 rounded-xl bg-white p-1 ring-1 ring-line" role="tablist" aria-label="笔记来源">
          <button
            type="button"
            role="tab"
            class="ntab h-8 flex-1 rounded-lg text-[12.5px] font-medium text-ink-soft aria-selected:bg-ink aria-selected:text-white"
            :aria-selected="String(filter === 'all')"
            @click="setFilter('all')"
          >全部 {{ notes.length }}</button>
          <button
            type="button"
            role="tab"
            class="ntab h-8 flex-1 rounded-lg text-[12.5px] font-medium text-ink-soft aria-selected:bg-ink aria-selected:text-white"
            :aria-selected="String(filter === 'AI')"
            @click="setFilter('AI')"
          >AI 导出 {{ aiCount }}</button>
          <button
            type="button"
            role="tab"
            class="ntab h-8 flex-1 rounded-lg text-[12.5px] font-medium text-ink-soft aria-selected:bg-ink aria-selected:text-white"
            :aria-selected="String(filter === 'USER')"
            @click="setFilter('USER')"
          >我写的 {{ userCount }}</button>
        </div>

        <div v-if="loading" class="rounded-2xl border border-dashed border-line bg-white px-4 py-6 text-center text-[12.5px] text-muted">正在加载笔记…</div>
        <div v-else-if="errorMsg" class="rounded-2xl border border-dashed border-line bg-white px-4 py-6 text-center text-[12.5px] text-accent-ink">{{ errorMsg }}</div>
        <ul v-else id="note-list" class="space-y-2">
          <li v-if="!visibleNotes.length" class="rounded-2xl border border-dashed border-line bg-white px-4 py-6 text-center text-[12.5px] text-muted">
            {{ filter === 'AI' ? '还没有 AI 导出卡片：答疑与导出服务接入后自动出现在这里。' : filter === 'USER' ? '还没有手写卡片：点右上角「新建」记一条。' : '还没有笔记：点右上角「新建」记一条。' }}
          </li>
          <li v-for="n in visibleNotes" :key="n.id">
            <button
              type="button"
              class="w-full rounded-2xl border px-4 py-3.5 text-left transition"
              :class="activeNote?.id === n.id ? 'border-ink bg-[#faf8f2]' : 'border-line bg-white hover:border-[#c9c2b3]'"
              :data-id="n.id"
              :aria-current="String(activeNote?.id === n.id)"
              @click="selectNote(n.id)"
            >
              <span class="flex items-center gap-2">
                <span class="chip" :class="n.source === 'AI' ? 'bg-[#eef2f8] text-sky' : 'bg-[#f1eee6] text-ink-soft'">{{ n.source === 'AI' ? 'AI 导出' : '我写的' }}</span>
                <span class="ml-auto text-[11px] text-muted">{{ fmtDateTime(n.createdAt, true) }}</span>
              </span>
              <span class="mt-2 block text-[13.5px] font-medium leading-snug">{{ n.title }}</span>
              <span class="mt-1 block text-[11.5px] text-muted">{{ n.kpName }}</span>
            </button>
          </li>
        </ul>

        <div class="rounded-2xl border border-line bg-white p-4">
          <p class="text-[12.5px] font-medium">导出记录（note_export）</p>
          <ul v-if="exports.length" class="mt-2 space-y-2 text-[12px] text-ink-soft">
            <li v-for="exp in exports" :key="exp.id" class="flex items-center justify-between gap-2">
              <span class="min-w-0 truncate">{{ exp.title }} · {{ EXPORT_LABEL[exp.exportType] || exp.exportType }}</span>
              <span class="flex-none text-muted">{{ fmtDateTime(exp.createdAt, true) }}</span>
            </li>
          </ul>
          <p v-else class="mt-2 text-[12px] text-muted">暂无导出记录。</p>
          <p class="mt-2 text-[11.5px] leading-relaxed text-muted">导出会写审计记录，并把卡片切片写入个人向量语料（owner_user_id = 自己）。</p>
        </div>
      </aside>

      <!-- 详情 -->
      <section class="min-w-0 rounded-2xl border border-line bg-white p-6" aria-live="polite">
        <div v-if="loading" class="py-12 text-center text-[12.5px] text-muted">正在加载…</div>
        <div v-else-if="!activeNote" class="rounded-xl border border-dashed border-line px-4 py-12 text-center text-[12.5px] text-muted">
          左侧还没有笔记，点「新建」写第一条手写卡片。
        </div>
        <div v-else id="note-detail">
          <div class="flex flex-wrap items-start justify-between gap-4">
            <div class="min-w-0">
              <div class="flex flex-wrap items-center gap-2">
                <span class="chip" :class="activeNote.source === 'AI' ? 'bg-[#eef2f8] text-sky' : 'bg-[#f1eee6] text-ink-soft'">{{ activeNote.source === 'AI' ? 'AI 导出 · 已通过引用校验' : '用户手写' }}</span>
                <span class="chip bg-[#f1eee6] text-ink-soft">{{ activeNote.exam }}</span>
                <span class="chip bg-[#f1eee6] text-ink-soft">{{ activeNote.kpName }}</span>
              </div>
              <h3 class="mt-2.5 font-serif text-[22px] font-semibold leading-snug">{{ activeNote.title }}</h3>
              <p class="mt-1 text-[12px] text-muted"><code>{{ activeNote.kpPath || '—' }}</code> · 生成/更新于 {{ fmtDateTime(activeNote.createdAt) }}</p>
            </div>
            <div class="flex flex-none flex-wrap gap-2">
              <button type="button" class="btn btn-ghost h-9 exp" :disabled="!!exportingType" @click="exportNote('MARKDOWN')">
                <Icon icon="lucide:download" aria-hidden="true" class="text-[14px]" />{{ exportingType === 'MARKDOWN' ? '生成中…' : 'Markdown' }}
              </button>
              <button type="button" class="btn btn-ghost h-9 exp" :disabled="!!exportingType" @click="exportNote('PDF')">{{ exportingType === 'PDF' ? '生成中…' : 'PDF' }}</button>
              <button type="button" class="btn btn-ghost h-9 exp" :disabled="!!exportingType" @click="exportNote('ANKI_CSV')">{{ exportingType === 'ANKI_CSV' ? '生成中…' : 'Anki' }}</button>
              <button type="button" id="note-edit" class="btn btn-primary h-9" @click="openEdit">
                <Icon icon="lucide:pencil" aria-hidden="true" class="text-[14px]" />编辑
              </button>
            </div>
          </div>

          <div class="mt-5 grid gap-5 lg:grid-cols-[minmax(0,1fr)_236px]">
            <div class="min-w-0 space-y-4">
              <div>
                <h4 class="text-[13px] font-semibold text-ink-soft">定理与公式</h4>
                <div class="math-block mt-2 rounded-xl bg-[#faf8f2] px-5 py-4 text-[15px] leading-10">
                  <template v-if="activeNote.theorems?.length">
                    <div v-for="(t, idx) in activeNote.theorems" :key="idx" v-html="renderLatex(`\\[ ${t} \\]`)"></div>
                  </template>
                  <p v-else class="text-[12.5px] text-muted">（这张卡片没有公式定理）</p>
                </div>
              </div>

              <div v-if="activeNote.steps?.length">
                <h4 class="text-[13px] font-semibold text-ink-soft">做题步骤</h4>
                <ol class="mt-2 space-y-2.5">
                  <li v-for="(s, i) in activeNote.steps" :key="i" class="flex gap-3 rounded-xl border border-line-2 p-3.5">
                    <span class="grid size-6 flex-none place-items-center rounded-full bg-ink text-[12px] font-semibold text-white">{{ i + 1 }}</span>
                    <span class="min-w-0">
                      <span class="block text-[13.5px] font-medium">{{ stepTitle(s) }}</span>
                      <span class="mt-1 block text-[12.5px] leading-7 text-ink-soft" v-html="renderLatex(stepBody(s))"></span>
                    </span>
                  </li>
                </ol>
              </div>

              <div v-if="activeNote.pitfalls?.length || activeNote.template" class="grid gap-4 md:grid-cols-2">
                <div v-if="activeNote.pitfalls?.length" class="rounded-xl bg-[#fdf5f2] p-4">
                  <h4 class="text-[13px] font-semibold text-accent-ink">易错陷阱</h4>
                  <ul class="mt-2 space-y-1.5 text-[12.5px] leading-7 text-ink-soft">
                    <li v-for="(p, idx) in activeNote.pitfalls" :key="idx" v-html="`· ${renderLatex(p)}`"></li>
                  </ul>
                </div>
                <div v-if="activeNote.template" class="rounded-xl bg-[#f2f8f6] p-4">
                  <h4 class="text-[13px] font-semibold text-teal">母题解法模板</h4>
                  <p class="mt-2 text-[12.5px] leading-7 text-ink-soft" v-html="renderLatex(activeNote.template)"></p>
                </div>
              </div>

              <div class="rounded-xl border border-line-2 p-4">
                <h4 class="text-[13px] font-semibold text-ink-soft">结合你历史错因的提醒</h4>
                <p v-if="activeNote.personal" class="mt-2 text-[12.5px] leading-7 text-ink-soft" v-html="renderLatex(activeNote.personal)"></p>
                <p v-else class="mt-2 text-[12.5px] leading-7 text-muted">（还没有手写补充，点右上角「编辑」写下你的提醒）</p>
              </div>

              <div class="rounded-xl border border-line-2 p-4">
                <h4 class="text-[13px] font-semibold text-ink-soft">引用来源（逐句校验，无来源支撑的句子会被拦截）</h4>
                <ul v-if="activeNote.citations?.length" class="mt-2 flex flex-wrap gap-1.5">
                  <li v-for="(c, idx) in activeNote.citations" :key="idx" class="chip bg-[#eef2f8] text-sky">{{ c }}</li>
                </ul>
                <p v-else class="mt-2 text-[12px] text-muted">暂无引用来源（手写卡片由本人负责）。</p>
              </div>
            </div>

            <aside class="min-w-0 space-y-4">
              <div class="rounded-xl bg-[#faf8f2] p-4">
                <p class="text-[12.5px] font-medium">复习排期</p>
                <ul v-if="activeNote.reviewDates?.length" class="mt-2.5 space-y-2 text-[12px] text-ink-soft">
                  <li v-for="(d, i) in activeNote.reviewDates" :key="i" class="flex items-center gap-2">
                    <span class="grid size-5 flex-none place-items-center rounded-full bg-white text-[10.5px] font-semibold ring-1 ring-line">{{ i + 1 }}</span>{{ d }}
                  </li>
                </ul>
                <p class="mt-2.5 text-[11.5px] leading-relaxed text-muted">按艾宾浩斯第 1 / 3 / 7 / 15 天排入 review_schedule。</p>
              </div>
              <div class="rounded-xl border border-line-2 p-4">
                <p class="text-[12.5px] font-medium">导出格式</p>
                <ul class="mt-2 space-y-1 text-[12px] leading-relaxed text-ink-soft">
                  <li>· Markdown（默认，含 LaTeX）</li>
                  <li>· PDF（渲染后落库，一次性下载令牌）</li>
                  <li>· Anki 卡片 CSV（正面：公式 / 背面：模板）</li>
                </ul>
              </div>
              <router-link to="/tutor" class="btn btn-ghost h-9 w-full text-[12.5px]">
                <Icon icon="lucide:sparkles" aria-hidden="true" class="text-[14px] text-sky" />回到答疑继续问
              </router-link>
            </aside>
          </div>
        </div>
      </section>
    </div>

    <!-- 新建 / 编辑弹窗 -->
    <div v-if="modalOpen" class="fixed inset-0 z-50 flex items-center justify-center bg-black/30 p-4" @click.self="modalOpen = false">
      <div class="w-full max-w-[520px] rounded-2xl border border-line bg-white p-5 shadow-xl" role="dialog" aria-modal="true" :aria-label="modalMode === 'create' ? '新建笔记' : '编辑笔记'">
        <div class="flex items-center justify-between">
          <h3 class="font-serif text-[17px] font-semibold">{{ modalMode === 'create' ? '新建手写笔记' : '编辑笔记' }}</h3>
          <button type="button" class="text-muted hover:text-ink" aria-label="关闭" @click="modalOpen = false">
            <Icon icon="lucide:x" class="text-[16px]" aria-hidden="true" />
          </button>
        </div>
        <label class="mt-4 block text-[12.5px] text-ink-soft">
          标题
          <input
            v-model="form.title"
            type="text"
            maxlength="128"
            placeholder="例如：定积分换元三步走"
            class="mt-1 h-10 w-full rounded-lg border border-line bg-white px-3 text-[13px] text-ink outline-none focus:border-[#2e5a8f]"
          />
        </label>
        <label class="mt-3 block text-[12.5px] text-ink-soft">
          关联考点
          <select v-model="form.kpId" class="mt-1 h-10 w-full rounded-lg border border-line bg-white px-3 text-[13px] text-ink outline-none focus:border-[#2e5a8f]">
            <option :value="null">不关联考点</option>
            <option v-for="kp in kpOptions" :key="kp.id" :value="kp.id">{{ kp.name }}</option>
          </select>
        </label>
        <label class="mt-3 block text-[12.5px] text-ink-soft">
          正文 / 手写补充（支持 $...$ 行内公式）
          <textarea
            v-model="form.personal"
            rows="6"
            placeholder="写下你的做题提醒、易错点…"
            class="mt-1 w-full rounded-lg border border-line bg-white px-3 py-2 text-[13px] text-ink outline-none focus:border-[#2e5a8f]"
          ></textarea>
        </label>
        <div class="mt-4 flex justify-end gap-2">
          <button type="button" class="btn btn-ghost h-9 px-4 text-[12.5px]" @click="modalOpen = false">取消</button>
          <button type="button" class="btn btn-primary h-9 px-4 text-[12.5px]" :disabled="saving" @click="saveNote">{{ saving ? '保存中…' : '保存' }}</button>
        </div>
      </div>
    </div>
  </div>
</template>
