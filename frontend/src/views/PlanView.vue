<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { Icon } from '@iconify/vue'
import { planApi } from '../api'
import { toast } from '../utils/toast'

const loading = ref(true)
const busy = ref(false)
const data = ref<any>(null)
const targetInput = ref(20)

const days = computed<any[]>(() => data.value?.days || [])
const target = computed(() => Number(data.value?.target || 20))
const done = computed(() => Number(data.value?.done || 0))
const checked = computed(() => Boolean(data.value?.checked))
const percent = computed(() => (target.value ? Math.min(100, Math.round((done.value / target.value) * 100)) : 0))
const remain = computed(() => Math.max(0, target.value - done.value))
const checkedCount = computed(() => Number(data.value?.checkedCount || 0))

function mmdd(value: any) {
  return String(value || '').slice(5, 10)
}

async function load() {
  loading.value = true
  try {
    data.value = await planApi.daily()
    targetInput.value = Number(data.value?.target || 20)
  } catch (error: any) {
    toast(error?.message || '加载每日计划失败')
  } finally {
    loading.value = false
  }
}

async function applyTarget(next: number) {
  if (busy.value) return
  const value = Math.max(5, Math.min(200, Math.round(Number(next) || 20)))
  targetInput.value = value
  if (value === target.value) return
  busy.value = true
  try {
    data.value = await planApi.setDailyTarget(value)
    toast(`每日目标已设为 ${value} 道`)
  } catch (error: any) {
    toast(error?.message || '保存失败')
    targetInput.value = target.value
  } finally {
    busy.value = false
  }
}

async function toggleCheckin() {
  if (busy.value) return
  busy.value = true
  const next = !checked.value
  try {
    data.value = await planApi.checkin(next)
    toast(next ? '今日打卡完成 ✓' : '已取消今日打卡')
  } catch (error: any) {
    toast(error?.message || '打卡失败')
  } finally {
    busy.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="mx-auto max-w-[1240px] px-7 py-6">
    <section class="rounded-2xl border border-line bg-white p-5">
      <p class="text-[11.5px] tracking-[0.16em] text-muted">每日刷题计划</p>
      <h2 class="mt-1.5 font-serif text-[23px] font-semibold">今天做够 {{ target }} 道题，完成后打个勾</h2>
      <p class="mt-1 text-[12.5px] text-muted">
        像背单词一样：定好每天做多少道题，做完自动统计进度，完成后打卡；本周打卡一目了然。
      </p>
    </section>

    <div class="mt-5 grid gap-5 xl:grid-cols-[minmax(0,1fr)_320px]">
      <div class="min-w-0 space-y-5">
        <!-- 今日目标 -->
        <section class="rounded-2xl border border-line bg-white p-5">
          <div class="flex flex-wrap items-end justify-between gap-3">
            <div>
              <h3 class="text-[15px] font-semibold">今日进度 · {{ mmdd(data?.date) }}</h3>
              <p class="mt-0.5 text-[12px] text-muted">按今天做过的不同题目数统计（同一题重复做不重复计）</p>
            </div>
            <span v-if="checked" class="chip bg-[#e7f1ee] text-teal">今日已打卡 ✓</span>
            <span v-else class="chip bg-[#f1eee6] text-ink-soft">今日未打卡</span>
          </div>

          <p v-if="loading" class="mt-4 text-[12.5px] text-muted">正在加载…</p>
          <template v-else>
            <div class="mt-4 flex flex-wrap items-end gap-x-3 gap-y-1">
              <span class="tabular font-serif text-[44px] font-semibold leading-none">{{ done }}</span>
              <span class="pb-1 text-[15px] text-muted">/ {{ target }} 道</span>
              <span v-if="remain > 0" class="pb-1 text-[12.5px] text-muted">还差 {{ remain }} 道</span>
              <span v-else class="pb-1 text-[12.5px] text-teal">今日题量已达标</span>
            </div>
            <div class="mt-4 h-2 overflow-hidden rounded-full bg-[#f1eee6]">
              <span
                class="block h-full rounded-full bg-[#16202f] transition-all duration-300"
                :style="{ width: `${percent}%` }"
              ></span>
            </div>
            <div class="mt-4 flex flex-wrap items-center gap-2">
              <router-link to="/practice" class="btn btn-primary h-10 px-5">
                <Icon icon="lucide:pen-line" class="text-[15px]" aria-hidden="true" />去刷题
              </router-link>
              <button
                type="button"
                class="btn h-10 px-5"
                :class="checked ? 'btn-ghost' : 'btn-ghost border-teal text-teal hover:bg-[#e7f1ee]'"
                :disabled="busy"
                :aria-pressed="String(checked)"
                @click="toggleCheckin"
              >
                <Icon :icon="checked ? 'lucide:check-circle-2' : 'lucide:circle'" class="text-[15px]" aria-hidden="true" />
                {{ checked ? '今日已完成（点击取消）' : '今日完成，打卡 ✓' }}
              </button>
            </div>
            <p v-if="!checked && done >= target" class="mt-2 text-[12px] text-teal">
              题量已达标，点一下「今日完成，打卡」记录今天。
            </p>
          </template>
        </section>

        <!-- 本周打卡 -->
        <section class="rounded-2xl border border-line bg-white p-5">
          <div class="flex flex-wrap items-end justify-between gap-3">
            <div>
              <h3 class="text-[15px] font-semibold">本周打卡</h3>
              <p class="mt-0.5 text-[12px] text-muted">
                {{ mmdd(data?.weekFrom) }} 至 {{ mmdd(data?.weekTo) }} · 已打卡 {{ checkedCount }} / 7 天
              </p>
            </div>
          </div>
          <div class="mt-4 grid grid-cols-7 gap-2">
            <div
              v-for="day in days"
              :key="day.date"
              class="rounded-xl border px-1 py-3 text-center"
              :class="day.isToday ? 'border-ink bg-[#faf8f2]' : day.checked ? 'border-[#bcd9d2] bg-[#e7f1ee]/60' : 'border-line bg-white'"
            >
              <p class="text-[11.5px] text-muted">{{ day.weekday }}</p>
              <p class="mt-1 text-[11px] text-muted">{{ mmdd(day.date) }}</p>
              <p class="mt-2 grid place-items-center">
                <span v-if="day.checked" class="grid size-7 place-items-center rounded-full bg-teal text-white">
                  <Icon icon="lucide:check" class="text-[14px]" aria-hidden="true" />
                </span>
                <span
                  v-else
                  class="grid size-7 place-items-center rounded-full border border-dashed"
                  :class="day.isFuture ? 'border-[#d6cfbf] text-[#cfc8b9]' : 'border-[#cfc8b9] text-muted'"
                >
                  <Icon icon="lucide:minus" class="text-[13px]" aria-hidden="true" />
                </span>
              </p>
              <p class="tabular mt-1.5 text-[11.5px]" :class="day.done >= day.target ? 'text-teal' : 'text-muted'">
                {{ day.done }}/{{ day.target }} 道
              </p>
            </div>
          </div>
        </section>
      </div>

      <!-- 右栏：每日目标设置 -->
      <aside class="min-w-0 space-y-5">
        <section class="rounded-2xl border border-line bg-white p-5">
          <h3 class="text-[14px] font-semibold">每日刷题目标</h3>
          <p class="mt-1 text-[12px] leading-relaxed text-muted">
            每天计划做多少道题（5~200 道）。改完立即生效，今日进度按新目标计算。
          </p>
          <div class="mt-4 flex items-center gap-2">
            <button
              type="button"
              class="btn btn-ghost h-10 w-10 px-0 text-[16px]"
              :disabled="busy"
              aria-label="减少 5 道"
              @click="applyTarget(targetInput - 5)"
            >−</button>
            <input
              v-model.number="targetInput"
              type="number"
              min="5"
              max="200"
              class="field h-10 w-20 text-center text-[15px]"
              aria-label="每日刷题目标"
              @change="applyTarget(targetInput)"
            />
            <button
              type="button"
              class="btn btn-ghost h-10 w-10 px-0 text-[16px]"
              :disabled="busy"
              aria-label="增加 5 道"
              @click="applyTarget(targetInput + 5)"
            >+</button>
            <span class="text-[12.5px] text-muted">道 / 天</span>
          </div>
          <button type="button" class="btn btn-primary mt-3 h-9 w-full" :disabled="busy" @click="applyTarget(targetInput)">
            保存目标
          </button>
        </section>

        <section class="rounded-2xl bg-ink p-5 text-white">
          <p class="text-[11.5px] tracking-[0.16em] text-white/45">怎么算完成</p>
          <p class="mt-2 text-[13px] leading-relaxed">
            做够 {{ target }} 道不同题目后，点「今日完成，打卡」即可；打卡记录会保留在本周打卡表里。
          </p>
        </section>
      </aside>
    </div>
  </div>
</template>
