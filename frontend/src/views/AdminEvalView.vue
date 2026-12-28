<script setup lang="ts">
import { Icon } from '@iconify/vue'
import { wip } from '../utils/toast'

const discipline = [
  '小样本容易过拟合：不拿 20 条测试集的提升当结论',
  'LLM-as-judge 自身有偏差：叠 100 题人工抽检校准',
  '不为刷 Faithfulness 让回答只复述检索内容（会牺牲 Answer Relevancy）',
  '每条对外数字必须附「测试集 N 条 / 内测 M 人 / K 周」'
]
</script>

<template>
  <div class="mx-auto max-w-[1240px] px-7 py-6">
    <section class="rounded-2xl border border-line bg-white p-5">
      <div class="flex flex-wrap items-end justify-between gap-4">
        <div>
          <p class="text-[11.5px] tracking-[0.2em] text-muted">EVAL DASHBOARD · 仅 ADMIN 可见</p>
          <h2 class="mt-1.5 font-serif text-[22px] font-semibold">智能体评估与门控</h2>
          <p class="mt-1 text-[13px] text-muted">
            数据来源 <code class="rounded bg-[#f1eee6] px-1.5 py-0.5 text-[12px]">GET /api/ai/eval/runs</code>；改 prompt / 更新语料 / 调检索参数后由 CI 自动跑固定集并与上一版对比。
          </p>
        </div>
        <div class="rounded-xl bg-[#fdf5f2] px-4 py-3 text-[12px] leading-relaxed text-accent-ink">
          <b class="font-medium">读数说明</b>：本页数值必须由 <code class="rounded bg-white/70 px-1 py-0.5">eval_run</code> 实测填充，并附「golden set N 条 / 内测 M 人 / K 周」口径；未跑出来的指标只写目标值。
        </div>
      </div>

      <div class="mt-4 flex flex-wrap gap-x-6 gap-y-2 border-t border-line-2 pt-3.5 text-[12.5px] text-ink-soft">
        <span>golden set <b class="tabular font-medium text-ink">—</b> 条</span>
        <span>覆盖数一 / 二 / 三 · 选择 / 填空 / 解答 · LaTeX 与口语问法 · 应拒答越界问法</span>
        <span>最近运行 <b class="tabular font-medium text-ink">—</b></span>
        <span>git_sha <code class="rounded bg-[#f1eee6] px-1 py-0.5">—</code></span>
      </div>
    </section>

    <section class="mt-5 grid gap-5 xl:grid-cols-[minmax(0,1.35fr)_minmax(0,0.65fr)]">
      <div class="rounded-2xl border border-line bg-white p-5">
        <div class="flex flex-wrap items-end justify-between gap-3">
          <div>
            <h3 class="text-[14.5px] font-semibold">门控指标与版本对比</h3>
            <p class="mt-0.5 text-[12px] text-muted">AI 服务本期未接入，评估接口返回空时展示本空态；接入后自动填充指标卡、版本对比与失败样例。</p>
          </div>
          <button type="button" class="btn btn-ghost h-8 px-3 text-[12.5px]" @click="wip('评估跑批')">
            <Icon icon="lucide:play" class="text-[14px]" aria-hidden="true" />重新运行评估
          </button>
        </div>
        <div class="mt-6 flex flex-col items-center justify-center rounded-2xl border border-dashed border-line bg-[#faf8f2] px-6 py-12 text-center">
          <span class="grid size-12 place-items-center rounded-2xl bg-white text-muted shadow-sm"><Icon icon="lucide:chart-column" class="text-[22px]" aria-hidden="true" /></span>
          <h4 class="mt-4 font-serif text-[17px] font-semibold">评估数据尚未生成</h4>
          <p class="mt-2 max-w-[460px] text-[12.5px] leading-relaxed text-ink-soft">
            <code class="rounded bg-[#f1eee6] px-1.5 py-0.5 text-[12px]">GET /api/ai/eval/runs</code> 属 AI 服务，本期未接入；接入后由 CI 在每次改 prompt / 语料 / 检索参数时自动跑固定集，
            本页将展示 RAGAS Faithfulness、Answer Relevancy、Context Precision、路由 F1、Recall@10、Precision@3 等门控指标与失败样例抽检。
          </p>
          <div class="mt-5 flex flex-wrap justify-center gap-2">
            <router-link to="/tutor" class="btn btn-primary h-9">查看 AI 专属解答</router-link>
            <router-link to="/admin" class="btn btn-ghost h-9">返回后台概览</router-link>
          </div>
        </div>
      </div>

      <div class="rounded-2xl bg-ink p-5 text-white">
        <p class="text-[11.5px] tracking-[0.16em] text-white/45">评测纪律</p>
        <ul class="mt-2.5 space-y-2 text-[12.5px] leading-relaxed text-white/75">
          <li v-for="item in discipline" :key="item">· {{ item }}</li>
        </ul>
      </div>
    </section>
  </div>
</template>
