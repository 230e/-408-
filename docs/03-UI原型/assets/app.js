/* ==========================================================================
   考研数学智能刷题平台 · 共享脚本
   - 固定版本图标集（Iconify + Lucide）
   - 应用壳体：侧栏导航 + 顶栏（倒计时 / AI 额度 / 主动消息 / 搜索）
   - KaTeX 渲染、Toast
   ========================================================================== */

/* ---------- 图标：固定 Lucide 数据 ---------- */
(() => {
  if (window.fixedLucideReady) return;
  window.fixedLucideReady = (async () => {
    const response = await fetch('https://registry.npmmirror.com/@iconify-json/lucide/1.2.147/files/icons.json');
    if (!response.ok) throw new Error('Icon data unavailable');
    const collection = await response.json();
    if (collection.prefix !== 'lucide' || !collection.icons) {
      throw new Error('Invalid icon data');
    }
    if (customElements.get('iconify-icon')) {
      throw new Error('Reuse the existing icon integration');
    }
    window.IconifyPreload = [{ ...collection, provider: 'fixed' }];
    await new Promise((resolve, reject) => {
      const script = document.createElement('script');
      script.src = 'https://registry.npmmirror.com/iconify-icon/3.0.4/files/dist/iconify-icon.min.js';
      script.onload = resolve;
      script.onerror = () => reject(new Error('Icon component unavailable'));
      document.head.append(script);
    });
    const component = customElements.get('iconify-icon');
    if (!component?.iconLoaded('@fixed:lucide:house')) {
      throw new Error('Icon data was not registered');
    }
    document.documentElement.dataset.icons = 'ready';
    return component;
  })();
  window.fixedLucideReady.catch((error) => {
    document.documentElement.dataset.icons = 'unavailable';
    console.error(error);
  });
})();

/* ---------- 应用数据（原型演示用 Mock） ---------- */
window.MathPrepData = {
  user: { name: '林知远', exam: '数学一', target: 130, dayNo: 24, dailyMinutes: 150, avatar: '林' },
  examDate: '2027-12-18T08:30:00+08:00',
  aiQuota: { used: 12, total: 30 },
  notices: [
    {
      id: 'n1',
      type: 'MASTERY_DECAY',
      time: '今天 08:05',
      title: '「等价无穷小」掌握度 9 天未复习',
      body: 'p 从 0.72 → 0.41，考频 16 分/年。建议先做一组抗遗忘复习。',
      action: '排入今日复习',
      href: 'wrong.html',
      accept: '已排入今日任务 · 抗遗忘复习 3 题（约 12 分钟）',
    },
    {
      id: 'n2',
      type: 'PLAN_OVERDUE',
      time: '昨天 21:40',
      title: '近 3 日计划完成率 52%',
      body: '已生成重排草案：把 4 道错题并入本周，单日任务压到 25 分钟。',
      action: '查看重排草案',
      href: 'plan.html#adjust',
    },
    {
      id: 'n3',
      type: 'REVIEW_DUE',
      time: '昨天 08:00',
      title: '今天 2 个考点到期复习',
      body: '级数判敛（第 7 天）、矩阵特征值（第 3 天）。',
      action: '去复习',
      href: 'wrong.html#review',
    },
  ],
  adminNotices: [
    {
      id: 'a1',
      type: 'CORRECTION_TICKET',
      time: '今天 09:12',
      title: '3 条内容纠错工单待核实',
      body: '涉及 2024-num1-Q17 答案步骤、2021-num1-Q17 分值、2020-num1-Q11 解析。更正后将回放重算受影响用户的 mastery。',
      action: '去核实',
      href: 'admin-corrections.html',
      accept: '已认领工单，进入核实队列',
    },
    {
      id: 'a2',
      type: 'IMPORT_FAILED',
      time: '今天 04:06',
      title: '导入批次 #B-20261223-02 有 2 条失败',
      body: 'source_code 重复 1 条、answer 为空 1 条。修复后需重跑批次，索引增量标记已置脏。',
      action: '查看失败行',
      href: 'admin-questions.html#import',
    },
    {
      id: 'a3',
      type: 'EXPORT_BACKLOG',
      time: '昨天 23:40',
      title: '导出任务队列 4 个任务等待执行',
      body: '2 个 WRONG_BOOK_PDF、1 个 MASTERY_CSV、1 个 REPORT_PDF；超 24h 的过期文件由定时任务清理。',
      action: '查看队列',
      href: 'admin-ops.html#exports',
    },
  ],
  adminNav: [
    {
      label: '概览',
      items: [{ page: 'admin', name: '后台概览', href: 'admin.html', icon: 'layout-dashboard' }],
    },
    {
      label: '内容',
      items: [
        { page: 'admin-questions', name: '题库管理', href: 'admin-questions.html', icon: 'square-pen' },
        { page: 'admin-corrections', name: '内容纠错闭环', href: 'admin-corrections.html', icon: 'circle-check', tag: '3' },
        { page: 'admin-kp', name: '考点与考频', href: 'admin-kp.html', icon: 'layers' },
      ],
    },
    {
      label: '运营',
      items: [
        { page: 'admin-users', name: '用户管理', href: 'admin-users.html', icon: 'users' },
        { page: 'eval', name: '评估仪表盘', href: 'eval.html', icon: 'chart-column' },
        { page: 'admin-ops', name: '系统运营与审计', href: 'admin-ops.html', icon: 'file-text' },
      ],
    },
  ],
  nav: [
    {
      label: '学习',
      items: [
        { page: 'home', name: '工作台', href: 'home.html', icon: 'layout-dashboard' },
        { page: 'practice', name: '真题题号墙', href: 'practice.html', icon: 'layout-grid' },
        { page: 'question', name: '做题', href: 'question.html?id=q1', icon: 'square-pen', hide: true },
        { page: 'kp', name: '考点图谱', href: 'kp.html', icon: 'layers' },
        { page: 'formulas', name: '公式速查', href: 'formulas.html', icon: 'sigma' },
        { page: 'tutor', name: 'AI 专属解答', href: 'ai-tutor.html', icon: 'sparkles', tag: 'AI' },
      ],
    },
    {
      label: '复盘',
      items: [
        { page: 'wrong', name: '错题本', href: 'wrong.html', icon: 'notebook-pen' },
        { page: 'report', name: '学情报告', href: 'report.html', icon: 'chart-line' },
        { page: 'notes', name: '我的笔记', href: 'notes.html', icon: 'file-text' },
      ],
    },
    {
      label: '规划',
      items: [
        { page: 'plan', name: '学习计划', href: 'plan.html', icon: 'calendar-days', tag: 'AI' },
        { page: 'mock', name: '整卷模考', href: 'mock.html', icon: 'timer' },
        { page: 'heatmap', name: '年份考点热力图', href: 'heatmap.html', icon: 'grid-3x3' },
      ],
    },
    {
      label: '工具',
      items: [{ page: 'collections', name: '题单与收藏', href: 'collections.html', icon: 'bookmark' }],
    },
    {
      label: '管理',
      items: [
        { page: 'admin', name: '管理后台', href: 'admin.html', icon: 'settings', tag: 'ADMIN' },
        { page: 'eval', name: '评估仪表盘', href: 'eval.html', icon: 'chart-column' },
      ],
    },
  ],
  searchHints: [
    { label: '2024 · 数一 · 17 题　曲线积分与格林公式', href: 'question.html?id=q1', kind: '真题', icon: 'square-pen' },
    { label: '考点 · 等价无穷小', href: 'kp.html#kp-equiv', kind: '考点', icon: 'layers' },
    { label: '考点 · 级数判敛', href: 'kp.html#kp-series', kind: '考点', icon: 'layers' },
    { label: '公式卡 · 泰勒公式展开', href: 'formulas.html#f-taylor', kind: '公式', icon: 'sigma' },
  ],
};

/* ---------- 数学公式渲染 ---------- */
window.MathPrep = {
  renderMath(root) {
    if (typeof window.renderMathInElement !== 'function') return;
    try {
      window.renderMathInElement(root || document.body, {
        delimiters: [
          { left: '\\(', right: '\\)', display: false },
          { left: '\\[', right: '\\]', display: true },
        ],
        throwOnError: false,
        strict: 'ignore',
        ignoredTags: ['script', 'noscript', 'style', 'textarea', 'pre', 'code', 'option'],
      });
    } catch (error) {
      console.warn('KaTeX render skipped', error);
    }
  },
  daysLeft() {
    const diff = new Date(window.MathPrepData.examDate).getTime() - Date.now();
    return Math.max(0, Math.ceil(diff / 86400000));
  },
  toast(text) {
    let wrap = document.querySelector('.toast-wrap');
    if (!wrap) {
      wrap = document.createElement('div');
      wrap.className = 'toast-wrap';
      wrap.setAttribute('role', 'status');
      wrap.setAttribute('aria-live', 'polite');
      document.body.append(wrap);
    }
    const item = document.createElement('div');
    item.className = 'toast';
    item.innerHTML =
      '<iconify-icon icon="@fixed:lucide:circle-check" aria-hidden="true" style="font-size:15px;color:#8fd0c4"></iconify-icon><span></span>';
    item.querySelector('span').textContent = text;
    wrap.append(item);
    setTimeout(() => item.remove(), 3200);
  },
};

/* ---------- 壳体装配 ---------- */
(() => {
  const D = window.MathPrepData;
  const icon = (name, cls = '') =>
    `<iconify-icon icon="@fixed:lucide:${name}" aria-hidden="true"${cls ? ` class="${cls}"` : ''}></iconify-icon>`;

  function mountSidebar(host, active) {
    const isAdmin = document.body.dataset.shell === 'admin';
    const groups = (isAdmin ? D.adminNav : D.nav)
      .map((group) => {
        const items = group.items
          .filter((item) => !item.hide)
          .map(
            (item) =>
              `<a class="sb-link" href="${item.href}"${item.page === active ? ' aria-current="page"' : ''}>${icon(item.icon)}<span>${item.name}</span>${
                item.tag ? `<span class="sb-tag">${item.tag}</span>` : ''
              }</a>`
          )
          .join('');
        return `<div><p class="sb-group-label">${group.label}</p>${items}</div>`;
      })
      .join('');

    host.className = 'app-sidebar';
    host.innerHTML = `
      <a class="app-brand" href="${isAdmin ? 'admin.html' : 'home.html'}" aria-label="${isAdmin ? '数研 · 返回后台概览' : '数研 · 返回工作台'}">
        <span class="app-brand-mark" aria-hidden="true">数</span>
        <span class="leading-tight">
          <span class="block text-[15px] font-semibold tracking-wide">${isAdmin ? '数研 · 管理后台' : '数研 · 考研数学'}</span>
          <span class="block text-[10.5px] tracking-[0.18em] text-white/45">${isAdmin ? 'ADMIN CONSOLE' : 'MATH DRILL STUDIO'}</span>
        </span>
      </a>
      <nav class="sb-scroll" aria-label="主导航">${groups}</nav>
      <div class="sb-foot">
        <div class="flex items-center gap-2.5">
          <span class="grid size-9 flex-none place-items-center rounded-full bg-white/10 text-[13px] font-semibold text-white">${isAdmin ? '管' : D.user.avatar}</span>
          <span class="min-w-0 flex-1 leading-tight">
            <span class="block truncate text-[13px] font-medium text-white">${isAdmin ? '内容管理员' : D.user.name}</span>
            <span class="block truncate text-[11px] text-white/50">${isAdmin ? 'ADMIN · 题库与内容' : D.user.exam + ' · 目标 ' + D.user.target + ' 分'}</span>
          </span>
          <a href="${isAdmin ? 'home.html' : 'login.html'}" class="grid size-7 place-items-center rounded-md text-white/45 hover:bg-white/10 hover:text-white" aria-label="${isAdmin ? '返回前台' : '退出登录'}" title="${isAdmin ? '返回前台' : '退出登录'}">${icon(isAdmin ? 'house' : 'log-out')}</a>
        </div>
      </div>`;
  }

  function mountTopbar(host, opts) {
    const left = MathPrep.daysLeft();
    const quota = D.aiQuota;
    const isAdmin = document.body.dataset.shell === 'admin';
    const N = isAdmin ? D.adminNotices : D.notices;
    const headChip = isAdmin
      ? `<a class="tb-chip" href="admin-questions.html">${icon('book-open', 'text-[14px] text-accent')}<span>题库 <b class="tabular font-semibold text-ink">1,180</b> 题</span></a>`
      : `<a class="tb-chip" href="plan.html" title="考试日 ${D.examDate.slice(0, 10)}">${icon('calendar-days', 'text-[14px] text-accent')}<span>距初试 <b class="tabular font-semibold text-ink">${left}</b> 天</span></a>`;
    const quotaHref = isAdmin ? 'admin-ops.html' : 'ai-tutor.html';
    const quotaLabel = isAdmin ? 'AI 配额' : 'AI 额度';
    host.className = 'app-topbar';
    host.innerHTML = `
      <div class="min-w-0">
        <p class="truncate text-[10.5px] tracking-[0.14em] text-muted">${opts.crumb || '数研 / 工作台'}</p>
        <h1 class="truncate font-serif text-[17px] font-semibold leading-tight text-ink">${opts.title || '工作台'}</h1>
      </div>
      <div class="relative ml-auto hidden min-w-0 max-w-[320px] flex-1 md:block">
        <label class="flex h-9 items-center gap-2 rounded-lg border border-line bg-white px-3 text-muted focus-within:border-[#2e5a8f] focus-within:ring-3 focus-within:ring-[#2e5a8f]/15">
          <span class="sr-only">搜索题目、考点或公式</span>
          ${icon('search', 'text-[15px]')}
          <input id="tb-search" type="search" autocomplete="off" placeholder="搜索题目、考点或公式" class="min-w-0 flex-1 bg-transparent text-[13px] text-ink outline-none placeholder:text-[#9aa1ac]">
        </label>
        <div id="tb-search-pop" class="pop hidden p-1.5" style="left:0;right:0;top:44px" role="listbox" aria-label="搜索建议"></div>
      </div>
      ${headChip}
      <a class="tb-chip" href="${quotaHref}" title="AI 日配额">
        ${icon('sparkles', 'text-[14px] text-[#2e5a8f]')}
        <span>${quotaLabel} <b class="tabular font-semibold text-ink">${quota.total - quota.used}</b>/${quota.total}</span>
      </a>
      <button id="tb-bell" type="button" class="tb-icon-btn" aria-haspopup="dialog" aria-expanded="false" aria-label="${isAdmin ? '后台待办' : '主动消息'}，3 条未读">
        ${icon('bell', 'text-[16px]')}
        <span class="tb-dot" id="tb-bell-count">3</span>
      </button>
      <div id="tb-bell-pop" class="pop" style="right:20px;top:64px;width:380px;max-width:calc(100vw - 32px)" role="dialog" aria-label="主动消息" hidden>
        <div class="flex items-center justify-between border-b border-line-2 px-4 py-3">
          <div>
            <p class="text-[13px] font-semibold text-ink">${isAdmin ? '后台待办' : '主动微教练'}</p>
            <p class="text-[11px] text-muted">${isAdmin ? '工单 / 导入批次 / 导出队列 · 写操作均记审计' : '事件触发 · 每日最多 3 条 · 需你确认才写入计划'}</p>
          </div>
          <button type="button" id="tb-read-all" class="text-[12px] text-[#2e5a8f] hover:underline">全部已读</button>
        </div>
        <ul id="tb-bell-list" class="max-h-[340px] overflow-y-auto p-1.5"></ul>
        <div class="flex items-center justify-between border-t border-line-2 px-4 py-2.5 text-[11.5px] text-muted">
          <span>${isAdmin ? '原型演示数据：写操作均记审计日志' : '幂等去重：同一事件当天只推一次'}</span>
          <a href="${isAdmin ? 'admin.html' : 'plan.html'}" class="text-[#2e5a8f] hover:underline">${isAdmin ? '查看后台概览' : '查看学习计划'}</a>
        </div>
      </div>
      <a href="home.html" class="grid size-9 flex-none place-items-center rounded-full bg-ink text-[13px] font-semibold text-white" aria-label="个人工作台">${D.user.avatar}</a>`;

    /* 主动消息列表 */
    const list = host.querySelector('#tb-bell-list');
    const badge = host.querySelector('#tb-bell-count');
    const bell = host.querySelector('#tb-bell');
    const pop = host.querySelector('#tb-bell-pop');

    function renderNotices() {
      const rest = N.filter((n) => !n.done);
      badge.textContent = String(N.filter((n) => !n.read).length);
      badge.hidden = N.every((n) => n.read);
      bell.setAttribute('aria-label', `${isAdmin ? '后台待办' : '主动消息'}，${N.filter((n) => !n.read).length} 条未读`);
      if (!rest.length) {
        list.innerHTML =
          `<li class="px-3 py-8 text-center text-[12.5px] text-muted">${isAdmin ? '待办已处理完。' : '今天的主动消息已处理完，专注刷题即可。'}</li>`;
        return;
      }
      list.innerHTML = rest
        .map(
          (n) => `
          <li class="rounded-lg px-3 py-3 hover:bg-[#fbfaf6]" data-id="${n.id}">
            <div class="flex items-center gap-2">
              <span class="chip bg-accent/10 text-accent-ink">${n.type}</span>
              <span class="text-[11px] text-muted">${n.time}</span>
              ${n.read ? '' : '<span class="ml-auto size-1.5 rounded-full bg-accent"></span>'}
            </div>
            <p class="mt-1.5 text-[13px] font-medium text-ink">${n.title}</p>
            <p class="mt-1 text-[12px] leading-relaxed text-ink-soft">${n.body}</p>
            <div class="mt-2 flex items-center gap-2">
              ${n.done ? `<span class="text-[12px] text-teal">${n.accept || '已处理'}</span>` : `<button type="button" class="btn btn-primary h-7 px-3 text-[12px]" data-accept="${n.id}">${n.action}</button>`}
              <a href="${n.href}" class="btn btn-quiet h-7 px-2.5 text-[12px]">查看依据 ${icon('arrow-right', 'text-[12px]')}</a>
            </div>
          </li>`
        )
        .join('');
    }

    renderNotices();

    bell.addEventListener('click', () => {
      const open = pop.hidden;
      pop.hidden = !open;
      bell.setAttribute('aria-expanded', String(open));
      if (open) N.forEach((n) => (n.read = true));
      renderNotices();
      bell.dispatchEvent(new CustomEvent('notices-read', { bubbles: true }));
    });

    host.querySelector('#tb-read-all').addEventListener('click', () => {
      N.forEach((n) => (n.read = true));
      renderNotices();
    });

    list.addEventListener('click', (event) => {
      const btn = event.target.closest('[data-accept]');
      if (!btn) return;
      const notice = N.find((n) => n.id === btn.dataset.accept);
      if (notice) {
        notice.done = true;
        notice.read = true;
        renderNotices();
        MathPrep.toast(notice.accept || '已处理');
      }
    });

    document.addEventListener('click', (event) => {
      if (!pop.hidden && !pop.contains(event.target) && !bell.contains(event.target)) {
        pop.hidden = true;
        bell.setAttribute('aria-expanded', 'false');
      }
    });

    /* 顶栏搜索：静态联想 */
    const input = host.querySelector('#tb-search');
    const popSearch = host.querySelector('#tb-search-pop');
    function renderHints(items) {
      if (!items.length) {
        popSearch.innerHTML = '<p class="px-3 py-3 text-[12.5px] text-muted">未找到匹配项，可试试「等价无穷小」「格林公式」。</p>';
        return;
      }
      popSearch.innerHTML = items
        .map(
          (item) =>
            `<a class="flex items-center gap-2.5 rounded-lg px-2.5 py-2 text-[12.5px] text-ink hover:bg-[#fbfaf6]" href="${item.href}">
              ${icon(item.icon, 'text-[14px] text-muted')}<span class="min-w-0 flex-1 truncate">${item.label}</span>
              <span class="chip bg-[#f1eee6] text-muted">${item.kind}</span></a>`
        )
        .join('');
    }
    input.addEventListener('focus', () => {
      renderHints(D.searchHints);
      popSearch.classList.remove('hidden');
    });
    input.addEventListener('input', () => {
      const q = input.value.trim();
      renderHints(q ? D.searchHints.filter((h) => h.label.includes(q)) : D.searchHints);
    });
    document.addEventListener('click', (event) => {
      if (!popSearch.contains(event.target) && event.target !== input) popSearch.classList.add('hidden');
    });
  }

  function mount() {
    const page = document.body.dataset.page || '';
    const sidebar = document.getElementById('shell-sidebar');
    const topbar = document.getElementById('shell-topbar');
    if (sidebar) mountSidebar(sidebar, page);
    if (topbar) {
      mountTopbar(topbar, {
        title: document.body.dataset.title || document.title,
        crumb: document.body.dataset.crumb || '数研 / 工作台',
      });
    }
    MathPrep.renderMath(document.body);
  }

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', mount);
  else mount();
  window.addEventListener('load', () => MathPrep.renderMath(document.body));
})();
