import { createRouter, createWebHistory } from 'vue-router'
import { getToken } from '../api/http'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', redirect: '/home' },
    {
      path: '/login',
      name: 'login',
      component: () => import('../views/LoginView.vue'),
      meta: { public: true, title: '登录', crumb: '数研 / 登录' }
    },
    {
      path: '/home',
      name: 'home',
      component: () => import('../views/HomeView.vue'),
      meta: { title: '工作台', crumb: '数研 / 学习 / 工作台' }
    },
    {
      path: '/kp',
      name: 'kp',
      component: () => import('../views/KpTreeView.vue'),
      meta: { title: '考点图谱', crumb: '数研 / 学习 / 考点图谱' }
    },
    {
      path: '/practice',
      name: 'practice',
      component: () => import('../views/PracticeView.vue'),
      meta: { title: '真题题号墙', crumb: '数研 / 学习 / 真题题号墙' }
    },
    {
      path: '/question/:id',
      name: 'question',
      component: () => import('../views/QuestionView.vue'),
      meta: { title: '做题', crumb: '数研 / 学习 / 做题' }
    },
    {
      path: '/wrong',
      name: 'wrong',
      component: () => import('../views/WrongBookView.vue'),
      meta: { title: '错题本', crumb: '数研 / 复盘 / 错题本' }
    },
    {
      path: '/report',
      name: 'report',
      component: () => import('../views/ReportView.vue'),
      meta: { title: '学情报告', crumb: '数研 / 复盘 / 学情报告' }
    },
    {
      path: '/plan',
      name: 'plan',
      component: () => import('../views/PlanView.vue'),
      meta: { title: '学习计划', crumb: '数研 / 规划 / 学习计划' }
    },
    {
      path: '/notes',
      name: 'notes',
      component: () => import('../views/NotesView.vue'),
      meta: { title: '我的笔记', crumb: '数研 / 复盘 / 我的笔记' }
    },
    {
      path: '/heatmap',
      name: 'heatmap',
      component: () => import('../views/HeatmapView.vue'),
      meta: { title: '年份考点热力图', crumb: '数研 / 规划 / 年份考点热力图' }
    },
    {
      path: '/collections',
      name: 'collections',
      component: () => import('../views/CollectionsView.vue'),
      meta: { title: '题单与收藏', crumb: '数研 / 工具 / 题单与收藏' }
    },
    {
      path: '/formulas',
      name: 'formulas',
      component: () => import('../views/FormulasView.vue'),
      meta: { title: '公式定理速查', crumb: '数研 / 学习 / 公式定理速查' }
    },
    {
      path: '/tutor',
      name: 'tutor',
      component: () => import('../views/TutorView.vue'),
      meta: { title: 'AI 专属解答', crumb: '数研 / 学习 / AI 专属解答' }
    },
    {
      path: '/mock',
      name: 'mock',
      component: () => import('../views/MockView.vue'),
      meta: { title: '整卷模考', crumb: '数研 / 规划 / 整卷模考' }
    },
    {
      path: '/diagnostic',
      name: 'diagnostic',
      component: () => import('../views/DiagnosticView.vue'),
      meta: { title: '新手诊断', crumb: '数研 / 新手诊断', shell: 'bare' }
    },
    {
      path: '/admin',
      name: 'admin',
      component: () => import('../views/AdminOverviewView.vue'),
      meta: { title: '后台概览', crumb: '后台 / 概览', shell: 'admin' }
    },
    {
      path: '/admin/questions',
      name: 'admin-questions',
      component: () => import('../views/AdminQuestionsView.vue'),
      meta: { title: '题库管理', crumb: '后台 / 内容 / 题库管理', shell: 'admin' }
    },
    {
      path: '/admin/corrections',
      name: 'admin-corrections',
      component: () => import('../views/AdminCorrectionsView.vue'),
      meta: { title: '内容纠错闭环', crumb: '后台 / 内容 / 内容纠错闭环', shell: 'admin' }
    },
    {
      path: '/admin/users',
      name: 'admin-users',
      component: () => import('../views/AdminUsersView.vue'),
      meta: { title: '用户管理', crumb: '后台 / 运营 / 用户管理', shell: 'admin' }
    },
    {
      path: '/admin/ops',
      name: 'admin-ops',
      component: () => import('../views/AdminOpsView.vue'),
      meta: { title: '系统运营与审计', crumb: '后台 / 运营 / 系统运营与审计', shell: 'admin' }
    },
    {
      path: '/admin/kp',
      name: 'admin-kp',
      component: () => import('../views/AdminKpView.vue'),
      meta: { title: '考点与考频', crumb: '后台 / 内容 / 考点与考频', shell: 'admin' }
    },
    {
      path: '/admin/eval',
      name: 'admin-eval',
      component: () => import('../views/AdminEvalView.vue'),
      meta: { title: '评估仪表盘', crumb: '后台 / 运营 / 评估仪表盘 · ADMIN', shell: 'admin' }
    }
  ]
})

router.beforeEach((to) => {
  const token = getToken()
  if (!to.meta.public && !token) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  if (to.path === '/login' && token) {
    return { path: '/home' }
  }
  document.title = to.meta.title ? `${to.meta.title} · 数研 考研数学` : '数研 · 考研数学'
  return true
})

export default router
