<script setup lang="ts">
import { computed, ref } from 'vue'
import { Icon } from '@iconify/vue'
import { FORMULA_CARDS as CARDS, type FormulaCard } from '../data/formulaCards'
import { renderLatex } from '../utils/latex'
import { toast } from '../utils/toast'

const CATS = [
  { key: 'all', label: '全部' },
  { key: 'limit', label: '极限 · 连续' },
  { key: 'deriv', label: '微分' },
  { key: 'integral', label: '积分' },
  { key: 'series', label: '级数' },
  { key: 'matrix', label: '矩阵' },
  { key: 'prob', label: '概率统计' }
]

const cat = ref('all')
const query = ref('')
const copiedId = ref('')

const visibleCards = computed(() => {
  const q = query.value.trim().toLowerCase()
  return CARDS.filter((card) => {
    const hitCat = cat.value === 'all' || card.cat === cat.value
    if (!hitCat) return false
    if (!q) return true
    const hay = `${card.keywords} ${card.title} ${card.path} ${card.note}`.toLowerCase()
    return hay.includes(q)
  })
})

function copyLatex(card: FormulaCard) {
  const done = () => {
    copiedId.value = card.id
    toast('已复制 LaTeX 源码')
    window.setTimeout(() => {
      if (copiedId.value === card.id) copiedId.value = ''
    }, 1600)
  }
  if (navigator.clipboard?.writeText) {
    navigator.clipboard.writeText(card.copyLatex).then(done).catch(done)
  } else {
    done()
  }
}
</script>

<template>
  <div class="mx-auto max-w-[1240px] px-7 py-6">
    <div class="flex flex-wrap items-end justify-between gap-4">
      <div>
        <h2 class="font-serif text-[22px] font-semibold">公式定理速查</h2>
        <p class="mt-1 text-[13px] text-muted">本站原创卡片 · KaTeX 渲染 · 每张卡片可一键跳到对应真题；卡片同时作为 RAG 公式卡语料的结构化真源。</p>
      </div>
      <label class="flex h-10 w-[300px] max-w-full items-center gap-2 rounded-lg border border-line bg-white px-3 text-muted focus-within:border-[#2e5a8f] focus-within:ring-3 focus-within:ring-[#2e5a8f]/15">
        <span class="sr-only">搜索公式卡</span>
        <Icon icon="lucide:search" class="text-[15px]" aria-hidden="true" />
        <input v-model="query" type="search" placeholder="搜索：格林、泰勒、分布…" class="min-w-0 flex-1 bg-transparent text-[13px] text-ink outline-none placeholder:text-[#9aa1ac]">
      </label>
    </div>

    <div class="mt-4 flex flex-wrap items-center gap-2" role="group" aria-label="公式分类">
      <button
        v-for="item in CATS"
        :key="item.key"
        type="button"
        class="h-8 rounded-lg px-3.5 text-[12.5px] font-medium text-ink-soft ring-1 ring-line aria-pressed:bg-ink aria-pressed:text-white aria-pressed:ring-ink"
        :aria-pressed="String(cat === item.key)"
        @click="cat = item.key"
      >
        {{ item.key === 'all' ? `全部 ${CARDS.length}` : item.label }}
      </button>
      <span class="ml-auto text-[12px] text-muted">显示 {{ visibleCards.length }} / {{ CARDS.length }} 张</span>
    </div>

    <div v-if="visibleCards.length" class="mt-4 grid gap-4 lg:grid-cols-2">
      <article v-for="card in visibleCards" :id="card.id" :key="card.id" class="rounded-2xl border border-line bg-white p-5">
        <div class="flex items-start justify-between gap-3">
          <div>
            <h3 class="font-serif text-[17px] font-semibold" v-html="renderLatex(card.title)"></h3>
            <p class="mt-0.5 text-[11.5px] text-muted">{{ card.path }}</p>
          </div>
          <div class="flex flex-none gap-1.5">
            <span v-for="exam in card.exams" :key="exam" class="chip bg-[#f1eee6] text-ink-soft">{{ exam }}</span>
          </div>
        </div>
        <div class="math-block mt-3 rounded-xl bg-[#faf8f2] px-5 py-4 text-[15px] leading-10">
          <div v-for="(formula, idx) in card.formulas" :key="idx" v-html="renderLatex(`\\[ ${formula} \\]`)"></div>
        </div>
        <p class="mt-3 text-[12.5px] leading-relaxed text-ink-soft" v-html="renderLatex(card.note)"></p>
        <div class="mt-3 flex flex-wrap items-center gap-2 border-t border-line-2 pt-3">
          <span class="text-[12px] text-muted">关联真题：</span>
          <router-link v-for="ref in card.refs" :key="ref.label" :to="ref.to" class="chip bg-[#eef2f8] text-sky">{{ ref.label }}</router-link>
          <button type="button" class="btn btn-quiet ml-auto h-7 px-2.5 text-[12px]" @click="copyLatex(card)">
            {{ copiedId === card.id ? '已复制' : '复制 LaTeX' }}
          </button>
        </div>
      </article>
    </div>

    <div v-else class="mt-4 rounded-2xl border border-dashed border-line bg-white p-10 text-center text-[13px] text-muted">
      没有匹配的公式卡，试试「格林」「泰勒」「正态」。
    </div>
  </div>
</template>
