import { defineStore } from 'pinia'
import { authApi, kpApi, type AuthPayload, type ExamType } from '../api'
import { clearToken, getToken, setToken } from '../api/http'

const EXAM_KEY = 'kymath_exam_type'

export const useAuthStore = defineStore('auth', {
  state: () => ({
    token: getToken(),
    user: null as any,
    profile: null as any,
    examType: (localStorage.getItem(EXAM_KEY) || 'NUM1') as ExamType
  }),
  getters: {
    isLoggedIn: (state) => Boolean(state.token),
    nickname: (state) => state.user?.nickname || state.user?.email || '同学'
  },
  actions: {
    apply(payload: AuthPayload) {
      setToken(payload.accessToken)
      this.token = payload.accessToken
      this.user = payload.user
      this.profile = payload.profile
      if (payload.profile?.examType) {
        this.setExamType(payload.profile.examType)
      }
    },
    async login(body: { email: string; password: string; captcha?: string; rememberMe?: boolean; redirect?: string }) {
      const data = await authApi.login(body)
      this.apply(data)
      return data
    },
    async register(body: { email: string; password: string; nickname?: string; examType?: ExamType; captcha: string }) {
      const data = await authApi.register(body)
      this.apply(data)
      return data
    },
    async fetchMe() {
      if (!this.token) {
        return
      }
      const data = await authApi.me()
      this.user = data.user
      this.profile = data.profile
      if (data.profile?.examType) {
        this.setExamType(data.profile.examType)
      }
    },
    async logout() {
      try {
        await authApi.logout()
      } catch {
        // 忽略登出接口失败，本地一定要清干净
      }
      clearToken()
      this.token = ''
      this.user = null
      this.profile = null
    },
    setExamType(type: ExamType) {
      this.examType = type
      localStorage.setItem(EXAM_KEY, type)
      if (this.profile) {
        this.profile.examType = type
      }
    },
    async syncExamType(type: ExamType) {
      this.setExamType(type)
      if (this.isLoggedIn) {
        try {
          await kpApi.tree(type)
        } catch {
          // 仅预热后端缓存，失败不影响前端切换
        }
      }
    }
  }
})
