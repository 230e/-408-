import { getToken, newIdempotencyKey, request } from './http'

export type ExamType = 'NUM1' | 'NUM2' | 'NUM3'

export interface AuthPayload {
  accessToken: string
  expiresIn: number
  user: { id: number; email: string; nickname: string; role: string }
  profile: { examType: ExamType; targetScore?: number; examDate?: string; diagnoseDone?: boolean }
  redirect?: string
}

export const authApi = {
  sendCode: (email: string) => request('/api/auth/code', { method: 'POST', body: { email }, auth: false }),
  login: (body: { email: string; password: string; captcha?: string; rememberMe?: boolean; redirect?: string }) =>
    request<AuthPayload>('/api/auth/login', { method: 'POST', body, auth: false }),
  register: (body: { email: string; password: string; nickname?: string; examType?: ExamType; captcha: string }) =>
    request<AuthPayload>('/api/auth/register', { method: 'POST', body, auth: false }),
  me: () => request<{ user: any; profile: any }>('/api/auth/me'),
  logout: () => request('/api/auth/logout', { method: 'POST' })
}

export const profileApi = {
  get: () => request<any>('/api/profile'),
  update: (body: any) => request<any>('/api/profile', { method: 'PUT', body }),
  diagnose: (choice: string) => request<any>('/api/profile/diagnose', { method: 'POST', body: { choice } })
}

export const kpApi = {
  tree: (examType: ExamType) => request<any[]>(`/api/kp/tree?examType=${examType}`, { auth: false }),
  frequency: (examType: ExamType) => request<any[]>(`/api/kp/frequency?examType=${examType}`),
  detail: (id: number) => request<any>(`/api/kp/${id}`),
  ancestors: (id: number) => request<any[]>(`/api/kp/${id}/ancestors`)
}

export const questionApi = {
  list: (params: Record<string, any>) => {
    const search = new URLSearchParams()
    Object.entries(params).forEach(([key, value]) => {
      if (value !== undefined && value !== null && value !== '') {
        search.append(key, String(value))
      }
    })
    return request<any>(`/api/questions?${search.toString()}`)
  },
  detail: (id: number, hideAnswer = false) =>
    request<any>(`/api/questions/${id}?hideAnswer=${hideAnswer ? 'true' : 'false'}`),
  media: (id: number) => request<any[]>(`/api/questions/${id}/media`),
  papers: (examType?: ExamType) => request<any[]>(`/api/papers${examType ? `?examType=${examType}` : ''}`),
  grid: (paperId: number) => request<any>(`/api/papers/${paperId}/grid`)
}

export interface StepSelfRate {
  seq: number
  selfRate: 'OK' | 'STUCK' | 'UNKNOWN'
  keyExpr?: string
}

export interface AttemptPayload {
  questionId: number
  answer?: string
  costMs: number
  selfRating?: number
  stepResults?: StepSelfRate[]
  stuckStepNo?: number
  entryPoint: 'PRACTICE' | 'KP_TREE' | 'WRONG_BOOK' | 'PLAN' | 'CHAT'
}

export const attemptApi = {
  submit: (payload: AttemptPayload) =>
    request<any>('/api/attempts', {
      method: 'POST',
      body: payload,
      headers: { 'X-Idempotency-Key': newIdempotencyKey() }
    }),
  history: (questionId?: number) =>
    request<any[]>(`/api/attempts${questionId ? `?questionId=${questionId}` : ''}`),
  ask: (attemptId: number, message?: string, threadId?: string) =>
    request<any>(`/api/attempts/${attemptId}/ask`, { method: 'POST', body: { message, threadId } })
}

export const wrongBookApi = {
  list: (params: Record<string, any>) => {
    const search = new URLSearchParams()
    Object.entries(params).forEach(([key, value]) => {
      if (value !== undefined && value !== null && value !== '') {
        search.append(key, String(value))
      }
    })
    return request<any>(`/api/wrong-book?${search.toString()}`)
  },
  clear: (id: number) => request(`/api/wrong-book/${id}`, { method: 'DELETE' })
}

export const reviewApi = {
  today: () => request<any[]>('/api/review/today'),
  done: (id: number) => request<any>(`/api/review/${id}/done`, { method: 'POST' }),
  schedule: (kpId?: number) => request<any[]>(`/api/review/schedule${kpId ? `?kpId=${kpId}` : ''}`)
}

export const masteryApi = {
  radar: () => request<any[]>('/api/mastery/radar'),
  kps: () => request<any[]>('/api/mastery/kps'),
  kp: (id: number) => request<any>(`/api/mastery/kp/${id}`),
  weekly: () => request<any>('/api/report/weekly')
}

export const listApi = {
  lists: () => request<any[]>('/api/lists'),
  create: (body: { name: string; description?: string }) => request<any>('/api/lists', { method: 'POST', body }),
  update: (id: number, body: { name: string; description?: string }) =>
    request<any>(`/api/lists/${id}`, { method: 'PUT', body }),
  remove: (id: number) => request<void>(`/api/lists/${id}`, { method: 'DELETE' }),
  items: (id: number, page = 1, size = 50) => request<any>(`/api/lists/${id}/items?page=${page}&size=${size}`),
  addItems: (id: number, questionIds: number[]) =>
    request<any>(`/api/lists/${id}/items`, { method: 'POST', body: { questionIds } }),
  removeItem: (id: number, questionId: number) =>
    request<void>(`/api/lists/${id}/items/${questionId}`, { method: 'DELETE' })
}

export const flagApi = {
  list: (flagType: string) => request<any[]>(`/api/flags?flagType=${flagType}`),
  set: (questionId: number, body: { flagType: string; note?: string }) =>
    request<any>(`/api/flags/${questionId}`, { method: 'PUT', body }),
  remove: (questionId: number, flagType: string) =>
    request<void>(`/api/flags/${questionId}?flagType=${flagType}`, { method: 'DELETE' })
}

export const noteApi = {
  list: (source?: string) => request<any[]>(`/api/notes${source ? `?source=${source}` : ''}`),
  exports: () => request<any[]>('/api/notes/exports'),
  create: (body: { title: string; kpId?: number | null; personal?: string }) =>
    request<any>('/api/notes', { method: 'POST', body }),
  update: (id: number, body: { title?: string; kpId?: number | null; personal?: string }) =>
    request<any>(`/api/notes/${id}`, { method: 'PUT', body })
}

export interface ExportTaskItem {
  id: number
  kind: string
  status: string
  params?: Record<string, any> | null
  fileSize?: number | null
  expireAt?: string | null
  createdAt?: string | null
  fileName?: string | null
  downloadToken?: string | null
}

export const exportApi = {
  create: (kind: string, params?: Record<string, any>) =>
    request<ExportTaskItem>('/api/export/tasks', { method: 'POST', body: { kind, params } }),
  tasks: (page = 1, size = 10) =>
    request<{ list: ExportTaskItem[]; total: number; page: number; size: number; pages: number }>(
      `/api/export/tasks?page=${page}&size=${size}`
    ),
  detail: (id: number) => request<ExportTaskItem>(`/api/export/tasks/${id}`),
  remove: (id: number) => request<void>(`/api/export/tasks/${id}`, { method: 'DELETE' }),
  async download(task: ExportTaskItem) {
    const res = await fetch(`/api/export/tasks/${task.id}/download?token=${encodeURIComponent(task.downloadToken || '')}`, {
      headers: { Authorization: `Bearer ${getToken()}` },
      credentials: 'include'
    })
    if (!res.ok) {
      let message = `下载失败（HTTP ${res.status}）`
      try {
        const body = await res.json()
        if (body?.message) message = body.message
      } catch {
        // 非 JSON 响应
      }
      throw new Error(message)
    }
    const blob = await res.blob()
    const filename = task.fileName || `export-${task.id}.${task.kind === 'MASTERY_CSV' ? 'csv' : 'pdf'}`
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = filename
    document.body.append(link)
    link.click()
    link.remove()
    setTimeout(() => URL.revokeObjectURL(url), 1000)
    return filename
  }
}

export const statsApi = {
  heatmap: (params: { examType?: ExamType; yearFrom?: number; yearTo?: number; kpLevel?: number }) => {
    const search = new URLSearchParams()
    Object.entries(params).forEach(([key, value]) => {
      if (value !== undefined && value !== null && value !== '') {
        search.append(key, String(value))
      }
    })
    return request<any>(`/api/stats/heatmap?${search.toString()}`)
  }
}

export const mockApi = {
  start: (paperId: number) => request<any>('/api/mock/exams', { method: 'POST', body: { paperId } }),
  history: (page = 1, size = 20) => request<any>(`/api/mock/exams?page=${page}&size=${size}`),
  resume: (mockId: number) => request<any>(`/api/mock/exams/${mockId}`),
  saveAnswer: (mockId: number, body: any) =>
    request<any>(`/api/mock/exams/${mockId}/answers`, { method: 'PUT', body }),
  submit: (mockId: number) => request<any>(`/api/mock/exams/${mockId}/submit`, { method: 'POST' })
}

export const planApi = {
  today: () => request<any>('/api/plan/today'),
  week: () => request<any>('/api/plan/week'),
  daily: () => request<any>('/api/plan/daily'),
  setDailyTarget: (target: number) =>
    request<any>('/api/plan/daily/target', { method: 'PUT', body: { target } }),
  checkin: (checked: boolean) =>
    request<any>('/api/plan/daily/checkin', { method: 'POST', body: { checked } }),
  updateToday: (updates: { taskId: number; status: 'DONE' | 'PENDING' }[]) =>
    request<any>('/api/plan/today', { method: 'PUT', body: updates }),
  rebalance: () => request<any>('/api/plan/rebalance', { method: 'POST' }),
  history: () => request<any[]>('/api/plan/history'),
  draft: (id: number) => request<any>(`/api/plan/drafts/${id}`),
  confirmDraft: (id: number) => request<any>(`/api/plan/drafts/${id}/confirm`, { method: 'POST' })
}

/** AI 服务（FastAPI 8000，经 /api/ai 代理；SSE 见 TutorView 内 fetch 实现） */
export const aiApi = {
  ask: (body: { questionId?: number; kpId?: number; attemptId?: number; stuckStepNo?: number; entryPoint?: string; message: string; threadId?: string }) =>
    request<any>('/api/ai/ask', { method: 'POST', body }),
  sessions: () => request<any[]>('/api/ai/sessions'),
  createSession: (body: { kpId?: number; questionId?: number; title?: string }) =>
    request<any>('/api/ai/sessions', { method: 'POST', body }),
  sessionMessages: (sessionId: number) => request<any>(`/api/ai/sessions/${sessionId}/messages`),
  deleteSession: (sessionId: number) => request<any>(`/api/ai/sessions/${sessionId}`, { method: 'DELETE' }),
  planGenerate: (payload?: { targetScore?: number; dailyMinutes?: number; focusKpIds?: number[]; note?: string }) =>
    request<any>('/api/ai/plan/generate', { method: 'POST', body: payload || {} }),
  planAdjust: (message: string, draftId?: number) =>
    request<any>('/api/ai/plan/adjust', { method: 'PUT', body: { message, draftId } }),
  exportNotes: (body: { kpId?: number; sessionId?: number; exportType: string; scope?: any }) =>
    request<any>('/api/ai/export', { method: 'POST', body }),
  memory: () => request<any[]>('/api/ai/memory'),
  deleteMemory: (id: number) => request<any>(`/api/ai/memory/${id}`, { method: 'DELETE' }),
  evalRuns: (page = 1, size = 10) => request<any>(`/api/ai/eval/runs?page=${page}&size=${size}`),
  evalRunDetail: (runId: number) => request<any>(`/api/ai/eval/runs/${runId}`),
  evalSamples: (runId: number, failedOnly = false) =>
    request<any[]>(`/api/ai/eval/runs/${runId}/samples?failedOnly=${failedOnly}`),
  evalRun: () => request<any>('/api/ai/eval/run', { method: 'POST', body: {} })
}

export const adminApi = {
  importQuestions: (fileName: string, payload: any) =>
    request<any>('/api/admin/questions/import', {
      method: 'POST',
      body: payload,
      headers: { 'X-File-Name': encodeURIComponent(fileName) }
    }),
  batches: (page = 1, size = 20) => request<any>(`/api/admin/import/batches?page=${page}&size=${size}`),
  health: () => request<any>('/api/admin/health'),
  users: (params: { kw?: string; role?: string; status?: string; examType?: string; page?: number; size?: number }) => {
    const search = new URLSearchParams()
    Object.entries(params).forEach(([key, value]) => {
      if (value !== undefined && value !== null && value !== '') {
        search.set(key, String(value))
      }
    })
    const qs = search.toString()
    return request<any>(`/api/admin/users${qs ? `?${qs}` : ''}`)
  },
  exports: () => request<any>('/api/admin/exports'),
  rebuildIndex: () => request<any>('/api/admin/index/rebuild', { method: 'POST', body: {} }),
  updateSteps: (id: number, body: any) =>
    request<any>(`/api/admin/questions/${id}/steps`, { method: 'PUT', body })
}
