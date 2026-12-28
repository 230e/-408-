<script setup lang="ts">
import { Icon } from '@iconify/vue'
import { wip } from '../utils/toast'

const actions = [
  { title: '① 升版本 + 留快照', desc: 'answer_version + 1、写 correction_note / corrected_at、记 import_batch 操作者。' },
  { title: '② 算影响面', desc: '按 question_kp 找 kp_id，查 attempt（含 step_results），列出受影响 user_id 与后续观测序列。' },
  { title: '③ 全量回放重算', desc: 'BKT 非线性，不能只加减偏移；按时间顺序回放，覆盖 mastery.p 与 review_stage。' },
  { title: '④ 连带修正 + 通知', desc: 'plan_task 重排一次、错题本重归类、Qdrant 重新 upsert、agent_memory 标 needs_review；站内通知用户。' }
]
</script>

<template>
  <div class="mx-auto max-w-[1240px] px-7 py-6">
    <!-- 说明 -->
    <section class="rounded-2xl border border-line bg-white p-5">
      <div class="flex flex-wrap items-start justify-between gap-4">
        <div class="min-w-0 max-w-[760px]">
          <h2 class="font-serif text-[20px] font-semibold">内容纠错闭环</h2>
          <p class="mt-1 text-[13px] leading-relaxed text-ink-soft">
            人工录入真题，答案 / 解析录错会污染一批用户的 <code class="rounded bg-[#f1eee6] px-1.5 py-0.5 text-[12px]">correct</code> 与 <code class="rounded bg-[#f1eee6] px-1.5 py-0.5 text-[12px]">mastery</code>。
            更正不是「改一行字」：要升版本、算影响面、<b class="font-medium text-ink">按时间顺序全量回放重算</b>，再通知用户。
          </p>
        </div>
        <div class="flex flex-wrap gap-2 text-[12px]">
          <span class="rounded-xl bg-[#f7f4ec] px-3.5 py-2.5"><b class="tabular block text-[18px] font-semibold text-accent">—</b>待核实</span>
          <span class="rounded-xl bg-[#f7f4ec] px-3.5 py-2.5"><b class="tabular block text-[18px] font-semibold">—</b>今日已更正</span>
          <span class="rounded-xl bg-[#f7f4ec] px-3.5 py-2.5"><b class="tabular block text-[18px] font-semibold">—</b>本月更正</span>
        </div>
      </div>
    </section>

    <div class="mt-5 grid gap-5 lg:grid-cols-[300px_minmax(0,1fr)]">
      <!-- 工单队列 -->
      <aside class="min-w-0">
        <div class="flex items-center justify-between">
          <h3 class="text-[14px] font-semibold">工单队列</h3>
          <span class="text-[12px] text-muted">共 0 条 · 0 待核实</span>
        </div>
        <div class="mt-3 rounded-2xl border border-dashed border-line bg-white px-4 py-8 text-center">
          <span class="mx-auto grid size-10 place-items-center rounded-xl bg-[#faf8f2] text-muted"><Icon icon="lucide:inbox" class="text-[19px]" aria-hidden="true" /></span>
          <p class="mt-3 text-[13px] font-medium">暂无纠错工单</p>
          <p class="mt-1.5 text-[11.5px] leading-relaxed text-muted">纠错工单表与提交接口本期未接入；接入后前台题目页「纠错反馈」、人工抽检与导入校验失败行会自动进入本队列。</p>
        </div>
        <div class="mt-4 rounded-2xl border border-dashed border-[#d6cfbf] bg-white/60 px-4 py-3 text-[11.5px] leading-relaxed text-muted">
          来源有三：用户报错（前台题目页「纠错反馈」）、人工抽检（评估失败样例）、导入校验失败行。
        </div>
      </aside>

      <!-- 工单详情 -->
      <section class="min-w-0 space-y-5" aria-live="polite">
        <div class="rounded-2xl border border-line bg-white p-5">
          <h3 class="text-[14.5px] font-semibold">更正内容</h3>
          <p class="mt-0.5 text-[12px] text-muted">提交后 answer_version + 1，原答案与解析保留快照便于审计与回滚。</p>
          <form class="mt-4 grid gap-4 md:grid-cols-2" @submit.prevent="wip('内容纠错闭环')">
            <div class="md:col-span-2">
              <label for="fix-answer" class="mb-1.5 block text-[12px] font-medium text-ink-soft">答案（判分唯一真源，LaTeX）</label>
              <textarea id="fix-answer" rows="2" class="field h-auto py-2.5 text-[13px] leading-6" placeholder="选择左侧工单后显示当前答案" disabled></textarea>
            </div>
            <div class="md:col-span-2">
              <label for="fix-analysis" class="mb-1.5 block text-[12px] font-medium text-ink-soft">解析（本站原创，逐句需有引用来源）</label>
              <textarea id="fix-analysis" rows="3" class="field h-auto py-2.5 text-[13px] leading-6" placeholder="选择左侧工单后显示当前解析" disabled></textarea>
            </div>
            <div>
              <label for="fix-score" class="mb-1.5 block text-[12px] font-medium text-ink-soft">卷面分值（真值，未确认留空）</label>
              <input id="fix-score" type="text" class="field" inputmode="decimal" placeholder="—" disabled />
            </div>
            <div>
              <label for="fix-kp" class="mb-1.5 block text-[12px] font-medium text-ink-soft">主考点</label>
              <select id="fix-kp" class="field" disabled>
                <option>暂无工单</option>
              </select>
            </div>
            <div class="md:col-span-2">
              <label for="fix-note" class="mb-1.5 block text-[12px] font-medium text-ink-soft">更正说明与依据（必填，写入 correction_note）</label>
              <textarea id="fix-note" rows="2" class="field h-auto py-2.5 text-[13px] leading-6" placeholder="如：核对 2024 真题原卷 P3，第 3 步积分下限应为 1、上限 0，原解析符号写反。" disabled></textarea>
            </div>
          </form>

          <div class="mt-4 flex flex-wrap items-center gap-2 border-t border-line-2 pt-4">
            <button type="button" class="btn btn-ghost h-9" @click="wip('计算影响面')">
              <Icon icon="lucide:filter" class="text-[14px]" aria-hidden="true" />计算影响面
            </button>
            <button type="button" class="btn btn-primary h-9" @click="wip('内容纠错闭环')">提交更正并重算</button>
            <span class="text-[11.5px] text-muted">不提交则不修改任何数据</span>
          </div>
        </div>

        <!-- 执行步骤说明 -->
        <div class="rounded-2xl border border-line bg-white p-5">
          <h3 class="text-[14.5px] font-semibold">更正执行的四个动作</h3>
          <div class="mt-3 grid gap-3 md:grid-cols-2">
            <div v-for="action in actions" :key="action.title" class="rounded-xl bg-[#faf8f2] p-4">
              <p class="text-[12.5px] font-medium">{{ action.title }}</p>
              <p class="mt-1 text-[12px] leading-relaxed text-ink-soft">{{ action.desc }}</p>
            </div>
          </div>
        </div>
      </section>
    </div>
  </div>
</template>
