<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Icon } from '@iconify/vue'
import { useAuthStore } from '../stores/auth'
import { renderLatex } from '../utils/latex'
import { toast } from '../utils/toast'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const account = ref('')
const password = ref('')
const captcha = ref('')
const captchaCode = ref('')
const remember = ref(true)
const showPwd = ref(false)
const errorText = ref('')
const errorTone = ref<'error' | 'info'>('error')
const loading = ref(false)

const redirect = computed(() => String(route.query.redirect || '/home'))
const formulaHtml = computed(() =>
  renderLatex('$$\\lim_{x\\to 0}\\frac{\\tan x - \\sin x}{x^3} = \\frac{1}{2}$$')
)

function refreshCaptcha() {
  const chars = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789'
  let code = ''
  for (let i = 0; i < 4; i += 1) {
    code += chars[Math.floor(Math.random() * chars.length)]
  }
  captchaCode.value = code
}

function showError(text: string, tone: 'error' | 'info' = 'error') {
  errorText.value = text
  errorTone.value = tone
}

function forgot() {
  showError('已向绑定邮箱发送重置链接（本地未接入邮件服务，验证码见后端日志）。', 'info')
}

async function submit() {
  if (loading.value) {
    return
  }
  const name = account.value.trim()
  if (!name || !password.value) {
    showError('请填写账号和密码。')
    return
  }
  if (captcha.value.trim().length !== 4) {
    showError('请输入右侧 4 位图形验证码。')
    return
  }
  if (captcha.value.trim().toUpperCase() !== captchaCode.value) {
    showError('图形验证码不正确，请重新输入。')
    refreshCaptcha()
    captcha.value = ''
    return
  }
  errorText.value = ''
  loading.value = true
  try {
    await auth.login({
      email: name,
      password: password.value,
      rememberMe: remember.value,
      redirect: redirect.value
    })
    router.push(redirect.value)
  } catch (error: any) {
    showError(error?.message || '登录失败，请稍后重试。')
    refreshCaptcha()
    captcha.value = ''
  } finally {
    loading.value = false
  }
}

refreshCaptcha()
</script>

<template>
  <div class="grid h-full min-h-0 lg:grid-cols-[1.08fr_1fr]">
    <!-- 左：品牌与产品主张 -->
    <section class="ink-panel relative hidden min-h-0 flex-col justify-between overflow-y-auto p-10 text-white lg:flex xl:p-14">
      <div class="flex items-center gap-3">
        <span class="app-brand-mark">数</span>
        <div class="leading-tight">
          <p class="text-[15px] font-semibold tracking-wide">数研 · 考研数学</p>
          <p class="text-[10.5px] tracking-[0.2em] text-white/45">MATH DRILL STUDIO</p>
        </div>
      </div>

      <div class="max-w-[520px] py-10">
        <p class="text-[11.5px] tracking-[0.24em] text-white/50">数学一 / 数学二 / 数学三 · 2009—2026 真题</p>
        <h1 class="mt-4 font-serif text-[40px] font-semibold leading-[1.24] xl:text-[46px]">
          把每一道真题，<br />刷成你的<span class="text-[#ef876f]">分数</span>。
        </h1>
        <p class="mt-5 text-[14.5px] leading-relaxed text-white/70">
          刷题、复盘、规划，一条闭环走完。判分与掌握度由规则确定性计算，AI 智能体只做三件事：专属解答、重排计划、导出笔记。
        </p>

        <div class="mt-8 rounded-2xl border border-white/12 bg-white/[0.055] p-5 backdrop-blur-sm">
          <div class="flex items-center justify-between text-[11.5px] text-white/55">
            <span>今日微教练 · 推荐理由由规则计算，数字不经过大模型</span>
            <span class="rounded-full bg-[#ef876f]/20 px-2 py-0.5 text-[#ffb7a4]">MASTERY_DECAY</span>
          </div>
          <p class="mt-3 text-[25px] leading-none text-white/90" v-html="formulaHtml"></p>
          <div class="mt-4 flex flex-wrap gap-x-6 gap-y-2 text-[12px] text-white/60">
            <span>等价无穷小 · <b class="text-white">p 0.72 → 0.41</b></span>
            <span>9 天未复习</span>
            <span>考频 <b class="text-white">16 分 / 年</b></span>
          </div>
        </div>
      </div>

      <div class="grid max-w-[520px] grid-cols-3 gap-4 border-t border-white/10 pt-6 text-white/70">
        <div>
          <p class="font-serif text-[24px] text-white">1,180<span class="text-[13px] text-white/50"> 题</span></p>
          <p class="mt-1 text-[12px] text-white/50">真题 + 原创分步解析</p>
        </div>
        <div>
          <p class="font-serif text-[24px] text-white">16<span class="text-[13px] text-white/50"> 工具</span></p>
          <p class="mt-1 text-[12px] text-white/50">LangGraph 答疑智能体</p>
        </div>
        <div>
          <p class="font-serif text-[24px] text-white">0<span class="text-[13px] text-white/50"> 元</span></p>
          <p class="mt-1 text-[12px] text-white/50">公益免费 · 无广告</p>
        </div>
      </div>
    </section>

    <!-- 右：登录表单 -->
    <main class="flex min-h-0 items-center justify-center overflow-y-auto px-6 py-10">
      <div class="w-full max-w-[392px]">
        <div class="mb-8 flex items-center gap-3 lg:hidden">
          <span class="app-brand-mark">数</span>
          <p class="text-[15px] font-semibold">数研 · 考研数学</p>
        </div>

        <p class="text-[11.5px] tracking-[0.2em] text-muted">WELCOME BACK</p>
        <h2 class="mt-2 font-serif text-[30px] font-semibold leading-tight">欢迎回来</h2>
        <p class="mt-2 text-[13.5px] text-ink-soft">登录后继续刷题、复盘和排计划。</p>

        <div class="mt-6 flex items-start gap-3 rounded-xl border border-[#d8e0ee] bg-[#f2f6fc] px-4 py-3">
          <Icon icon="lucide:corner-down-right" class="mt-0.5 text-[15px] text-sky" aria-hidden="true" />
          <p class="text-[12.5px] leading-relaxed text-[#2b4468]">
            登录后将回到：<b class="font-medium">{{ redirect }}</b>
            <span class="mt-0.5 block text-[11.5px] text-[#5b7091]">redirect 机制保证被登录打断的刷题流程可以恢复</span>
          </p>
        </div>

        <form class="mt-6 space-y-4" novalidate @submit.prevent="submit">
          <div>
            <label for="account" class="mb-1.5 block text-[12.5px] font-medium text-ink-soft">手机号 / 邮箱</label>
            <input id="account" v-model="account" class="field" type="text" autocomplete="username" placeholder="请输入手机号或邮箱" />
          </div>
          <div>
            <div class="mb-1.5 flex items-baseline justify-between">
              <label for="password" class="block text-[12.5px] font-medium text-ink-soft">密码</label>
              <button type="button" class="text-[12px] text-sky hover:underline" @click="showPwd = !showPwd">{{ showPwd ? '隐藏' : '显示' }}</button>
            </div>
            <input
              id="password"
              v-model="password"
              class="field"
              :type="showPwd ? 'text' : 'password'"
              autocomplete="current-password"
              placeholder="请输入登录密码"
            />
          </div>
          <div>
            <label for="captcha" class="mb-1.5 block text-[12.5px] font-medium text-ink-soft">图形验证码</label>
            <div class="flex items-center gap-3">
              <input
                id="captcha"
                v-model="captcha"
                class="field flex-1 tracking-[0.2em]"
                type="text"
                maxlength="4"
                inputmode="text"
                autocomplete="off"
                placeholder="4 位验证码"
              />
              <button
                type="button"
                class="relative h-10 w-[112px] flex-none select-none overflow-hidden rounded-lg border border-line bg-[#f1eee6] font-serif text-[21px] font-semibold italic tracking-[0.28em] text-ink"
                aria-label="图形验证码，点击刷新"
                title="看不清？点击刷新"
                @click="refreshCaptcha(); captcha = ''"
              >
                <span class="relative z-10">{{ captchaCode }}</span>
                <span
                  class="pointer-events-none absolute inset-0 opacity-40"
                  style="background: repeating-linear-gradient(112deg, transparent 0 9px, #c2402a 9px 10px, transparent 10px 20px)"
                ></span>
              </button>
            </div>
          </div>

          <p
            v-if="errorText"
            class="rounded-lg px-3 py-2 text-[12.5px]"
            :class="errorTone === 'info' ? 'bg-[#f2f6fc] text-[#2b4468]' : 'bg-accent/10 text-accent-ink'"
            role="alert"
          >
            {{ errorText }}
          </p>

          <div class="flex items-center justify-between pt-1 text-[12.5px]">
            <label class="inline-flex cursor-pointer items-center gap-2 text-ink-soft">
              <input v-model="remember" type="checkbox" class="size-4 rounded border-line accent-[#c2402a]" />
              记住我（30 天内免登录）
            </label>
            <button type="button" class="text-sky hover:underline" @click="forgot">忘记密码</button>
          </div>

          <button type="submit" class="btn btn-primary mt-2 h-11 w-full text-[14.5px]" :disabled="loading">
            {{ loading ? '正在登录…' : '登录并继续刷题' }}
          </button>
        </form>

        <div class="my-6 flex items-center gap-3 text-[11.5px] text-muted">
          <span class="h-px flex-1 bg-line"></span>其他方式<span class="h-px flex-1 bg-line"></span>
        </div>
        <div class="grid grid-cols-2 gap-3">
          <button type="button" class="btn btn-ghost" @click="toast('「邮箱验证码登录」建设中')">
            <Icon icon="lucide:mail" class="text-[15px]" aria-hidden="true" />邮箱验证码
          </button>
          <button type="button" class="btn btn-ghost" @click="toast('「微信扫码登录」建设中')">
            <Icon icon="lucide:message-circle" class="text-[15px]" aria-hidden="true" />微信扫码
          </button>
        </div>

        <p class="mt-7 text-center text-[13px] text-ink-soft">
          还没有账号？<button type="button" class="font-medium text-accent hover:underline" @click="toast('「注册」建设中：按原型 diagnostic.html 做新手分流')">
            立即注册（公益免费）
          </button>
        </p>

        <div class="mt-8 rounded-xl border border-dashed border-[#d6cfbf] bg-white/60 px-4 py-3 text-[12px] leading-relaxed text-muted">
          <b class="font-medium text-ink-soft">本地联调提示</b>：账号填注册时使用的邮箱；无 SMTP 时后端仅打印验证码到日志。
        </div>

        <p class="mt-8 text-center text-[11px] text-muted">用户协议 · 隐私政策 · 公益免费，无支付与会员</p>
      </div>
    </main>
  </div>
</template>
