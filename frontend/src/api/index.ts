import { newIdempotencyKey, request } from './http'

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
    request<any[]>(`/api/attempts${questionId ? `?questionId=${questionId}` : ''}`)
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
  updateToday: (updates: { taskId: number; status: 'DONE' | 'PENDING' }[]) =>
    request<any>('/api/plan/today', { method: 'PUT', body: updates })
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
  updateSteps: (id: number, body: any) =>
    request<any>(`/api/admin/questions/${id}/steps`, { method: 'PUT', body })
}
