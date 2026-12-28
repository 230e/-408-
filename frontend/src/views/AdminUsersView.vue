<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { adminApi } from '../api'
import { useAuthStore } from '../stores/auth'
import { wip } from '../utils/toast'

const auth = useAuthStore()

const EXAM: Record<string, string> = { NUM1: '数学一', NUM2: '数学二', NUM3: '数学三' }
const STAGE: Record<string, string> = { BASE: '基础', REINFORCE: '强化', SPRINT: '冲刺' }

const rows = ref<any[]>([])
const stats = ref<{ total: number; active7d: number; disabled: number; pendingDeletion: number }>({
  total: 0,
  active7d: 0,
  disabled: 0,
  pendingDeletion: 0
})
const total = ref(0)
const page = ref(1)
const pages = ref(1)
const loading = ref(true)
const errorMsg = ref('')

const kw = ref('')
const role = ref('')
const status = ref('')
const examType = ref('')

const quotaUser = ref<any>(null)
const quotaInput = ref('30')

function fmtDate(value: any) {
  return String(value || '').slice(0, 10) || '—'
}

function fmtLogin(value: any) {
  const s = String(value || '').replace('T', ' ')
  return s ? s.slice(0, 16) : '—'
}

function profileText(row: any) {
  if (row.role === 'ADMIN') return '后台账号'
  const exam = EXAM[row.examType] || '未设置科类'
  const target = row.targetScore == null ? '目标 —' : `目标 ${row.targetScore}`
  const stage = STAGE[row.currentStage] || row.currentStage || '—'
  return `${exam} · ${target} · ${stage}`
}

async function load() {
  loading.value = true
  errorMsg.value = ''
  try {
    const data = await adminApi.users({
      kw: kw.value.trim(),
      role: role.value,
      status: status.value,
      examType: examType.value,
      page: page.value,
      size: 20
    })
    rows.value = data?.list || []
    total.value = Number(data?.total || 0)
    pages.value = Number(data?.pages || 1)
    stats.value = {
      total: Number(data?.stats?.total || 0),
      active7d: Number(data?.stats?.active7d || 0),
      disabled: Number(data?.stats?.disabled || 0),
      pendingDeletion: Number(data?.stats?.pendingDeletion || 0)
    }
  } catch (error: any) {
    errorMsg.value = error?.message || '用户列表加载失败'
    rows.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

function search() {
  page.value = 1
  load()
}

function reset() {
  kw.value = ''
  role.value = ''
  status.value = ''
  examType.value = ''
  search()
}

function openQuota(row: any) {
  quotaUser.value = row
  quotaInput.value = '30'
}

const countText = computed(() => `共 ${stats.value.total} 人 · 筛选命中 ${total.value} 条`)

onMounted(async () => {
  if (!auth.isLoggedIn) return
  try {
    await auth.fetchMe()
  } catch {
    // 401 由 http 层统一处理
  }
  await load()
})
</script>

<template>
  <div class="mx-auto max-w-[1240px] px-7 py-6">
    <section class="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
      <div class="rounded-2xl border border-line bg-white p-5">
        <p class="text-[12px] text-muted">注册用户</p>
        <p class="tabular mt-2 font-serif text-[30px] font-semibold leading-none">{{ stats.total }}</p>
        <p class="mt-2.5 text-[12px] text-ink-soft">公益免费 · 无支付 / 会员 / 多租户</p>
      </div>
      <div class="rounded-2xl border border-line bg-white p-5">
        <p class="text-[12px] text-muted">近 7 日活跃</p>
        <p class="tabular mt-2 font-serif text-[30px] font-semibold leading-none">{{ stats.active7d }}</p>
        <p class="mt-2.5 text-[12px] text-ink-soft">按最近登录时间统计（sys_user.last_login_at）</p>
      </div>
      <div class="rounded-2xl border border-line bg-white p-5">
        <p class="text-[12px] text-muted">已禁用</p>
        <p class="tabular mt-2 font-serif text-[30px] font-semibold leading-none text-accent">{{ stats.disabled }}</p>
        <p class="mt-2.5 text-[12px] text-ink-soft">多为配额绕过 / 批量刷接口</p>
      </div>
      <div class="rounded-2xl border border-line bg-white p-5">
        <p class="text-[12px] text-muted">注销申请</p>
        <p class="tabular mt-2 font-serif text-[30px] font-semibold leading-none text-amber">{{ stats.pendingDeletion }}</p>
        <p class="mt-2.5 text-[12px] text-ink-soft">需人工确认后匿名化（注销流程本期未接入）</p>
      </div>
    </section>

    <section class="mt-5 rounded-2xl border border-line bg-white p-5">
      <div class="flex flex-wrap items-end gap-3">
        <div class="min-w-[220px] flex-1">
          <label for="u-kw" class="mb-1.5 block text-[12px] font-medium text-ink-soft">搜索昵称或邮箱</label>
          <input id="u-kw" v-model="kw" type="search" class="field" placeholder="如 林知远 或 kaoyan.cn" @keyup.enter="search" />
        </div>
        <div>
          <label for="u-role" class="mb-1.5 block text-[12px] font-medium text-ink-soft">角色</label>
          <select id="u-role" v-model="role" class="field w-[120px]" @change="search">
            <option value="">全部</option>
            <option value="USER">USER</option>
            <option value="ADMIN">ADMIN</option>
          </select>
        </div>
        <div>
          <label for="u-status" class="mb-1.5 block text-[12px] font-medium text-ink-soft">状态</label>
          <select id="u-status" v-model="status" class="field w-[140px]" @change="search">
            <option value="">全部</option>
            <option value="1">正常</option>
            <option value="0">已禁用</option>
          </select>
        </div>
        <div>
          <label for="u-exam" class="mb-1.5 block text-[12px] font-medium text-ink-soft">科类</label>
          <select id="u-exam" v-model="examType" class="field w-[120px]" @change="search">
            <option value="">全部</option>
            <option value="NUM1">数学一</option>
            <option value="NUM2">数学二</option>
            <option value="NUM3">数学三</option>
          </select>
        </div>
        <button type="button" class="btn btn-ghost h-10" @click="search">查询</button>
        <button type="button" class="btn btn-quiet h-10" @click="reset">重置</button>
        <span class="ml-auto text-[12.5px] text-muted">{{ countText }}</span>
      </div>
    </section>

    <section class="mt-5 rounded-2xl border border-line bg-white">
      <div class="overflow-x-auto">
        <table class="tbl">
          <thead>
            <tr><th>用户</th><th>科类 / 目标 / 阶段</th><th>注册</th><th>最近登录</th><th>今日 AI 用量</th><th>角色</th><th>状态</th><th></th></tr>
          </thead>
          <tbody>
            <tr v-if="loading">
              <td colspan="8" class="py-12 text-center text-[13px] text-muted">加载中…</td>
            </tr>
            <tr v-else-if="errorMsg">
              <td colspan="8" class="py-12 text-center text-[13px] text-accent-ink">{{ errorMsg }}</td>
            </tr>
            <tr v-else-if="!rows.length">
              <td colspan="8" class="py-12 text-center text-[13px] text-muted">没有匹配的用户。</td>
            </tr>
            <tr v-for="row in rows" v-else :key="row.id">
              <td>
                <span class="font-medium">{{ row.nickname || row.email }}</span>
                <span class="block text-[11.5px] text-muted">{{ row.email }} · uid {{ row.id }}</span>
              </td>
              <td class="whitespace-nowrap text-ink-soft">{{ profileText(row) }}</td>
              <td class="tabular whitespace-nowrap text-muted">{{ fmtDate(row.createdAt) }}</td>
              <td class="whitespace-nowrap text-muted">{{ fmtLogin(row.lastLoginAt) }}</td>
              <td class="tabular whitespace-nowrap text-muted" title="AI 服务本期未接入">—</td>
              <td><span class="chip" :class="row.role === 'ADMIN' ? 'bg-ink text-white' : 'bg-[#f1eee6] text-ink-soft'">{{ row.role }}</span></td>
              <td>
                <span v-if="row.status === 0" class="chip bg-accent/10 text-accent-ink">已禁用</span>
                <span v-else class="chip bg-[#e7f1ee] text-teal">正常</span>
              </td>
              <td class="whitespace-nowrap text-right text-[12.5px]">
                <template v-if="row.role !== 'ADMIN'">
                  <button type="button" class="text-sky hover:underline" @click="openQuota(row)">调整配额</button>
                  <span class="mx-1.5 text-line">|</span>
                  <button type="button" class="text-muted hover:text-accent" @click="wip(row.status === 1 ? '禁用用户' : '启用用户')">{{ row.status === 1 ? '禁用' : '启用' }}</button>
                </template>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <div v-if="pages > 1" class="flex items-center justify-end gap-2 border-t border-line-2 px-5 py-3 text-[12.5px]">
        <button type="button" class="btn btn-quiet h-8 px-3" :disabled="page <= 1" @click="page -= 1; load()">上一页</button>
        <span class="text-muted">第 {{ page }} / {{ pages }} 页</span>
        <button type="button" class="btn btn-quiet h-8 px-3" :disabled="page >= pages" @click="page += 1; load()">下一页</button>
      </div>
    </section>

    <!-- 配额调整面板 -->
    <section v-if="quotaUser" class="mt-5 rounded-2xl border border-[#d8e0ee] bg-[#f4f8fd] p-5" aria-live="polite">
      <div class="flex flex-wrap items-end gap-3">
        <div>
          <p class="text-[13px] font-semibold text-[#2b4468]">调整 AI 日配额</p>
          <p class="mt-1 text-[12.5px] text-ink-soft">{{ quotaUser.nickname || quotaUser.email }}（uid {{ quotaUser.id }}）· 今日已用 — / 30 次</p>
        </div>
        <div class="ml-auto flex flex-wrap items-end gap-2">
          <div>
            <label for="quota-input" class="mb-1.5 block text-[12px] font-medium text-ink-soft">新的日配额（次 / 天）</label>
            <input id="quota-input" v-model="quotaInput" type="number" min="0" max="200" class="field w-[150px]" />
          </div>
          <button type="button" class="btn btn-primary h-10" @click="wip('调整 AI 日配额')">保存</button>
          <button type="button" class="btn btn-ghost h-10" @click="quotaUser = null">取消</button>
        </div>
      </div>
      <p class="mt-3 text-[11.5px] leading-relaxed text-muted">配额键 <code class="rounded bg-white px-1 py-0.5">ai:quota:{uid}:{date}</code>；调整只影响当日与之后，不改历史用量；写操作记审计。</p>
    </section>

    <section class="mt-5 grid gap-5 md:grid-cols-3">
      <div class="rounded-2xl border border-line bg-white p-5">
        <h3 class="text-[14px] font-semibold">数据隔离</h3>
        <ul class="mt-2.5 space-y-2 text-[12.5px] leading-relaxed text-ink-soft">
          <li>· 所有业务查询强制带 <code class="rounded bg-[#f1eee6] px-1 py-0.5">user_id</code>，由 MyBatis-Plus 拦截器统一注入</li>
          <li>· Qdrant 检索固定 <code class="rounded bg-[#f1eee6] px-1 py-0.5">owner_user_id IN (0, uid)</code>，私有笔记不串数据</li>
          <li>· 越权用例常态回归：改 user_id、访问他人 session、导出他人数据</li>
        </ul>
      </div>
      <div class="rounded-2xl border border-line bg-white p-5">
        <h3 class="text-[14px] font-semibold">公益站防滥用</h3>
        <ul class="mt-2.5 space-y-2 text-[12.5px] leading-relaxed text-ink-soft">
          <li>· 邮箱验证码：5 分钟过期，同邮箱 60s 限发，连续错 5 次锁 10 分钟</li>
          <li>· AI 日配额默认 30 次，事件推送也计入配额</li>
          <li>· IP 限流 + SSE 并发上限；JWT 黑名单 jwt:deny:{jti}</li>
        </ul>
      </div>
      <div class="rounded-2xl border border-line bg-white p-5">
        <h3 class="text-[14px] font-semibold">注销与数据可携带</h3>
        <ul class="mt-2.5 space-y-2 text-[12.5px] leading-relaxed text-ink-soft">
          <li>· 用户可先导出错题 PDF / 学情 CSV，再申请注销</li>
          <li>· 注销执行：匿名化昵称与邮箱、清理导出文件、删除私有向量点</li>
          <li>· 审计日志按合规留存，但不再关联可识别信息</li>
        </ul>
      </div>
    </section>
  </div>
</template>
