const TOKEN_KEY = 'kymath_token'

export interface ApiErrorPayload {
  code: number
  message: string
  data?: any
  traceId?: string
}

export class ApiError extends Error {
  code: number
  data: any
  traceId?: string

  constructor(payload: ApiErrorPayload) {
    super(payload.message || '请求失败')
    this.code = payload.code
    this.data = payload.data
    this.traceId = payload.traceId
  }
}

export function getToken(): string {
  return localStorage.getItem(TOKEN_KEY) || ''
}

export function setToken(token: string) {
  localStorage.setItem(TOKEN_KEY, token)
}

export function clearToken() {
  localStorage.removeItem(TOKEN_KEY)
}

let refreshing: Promise<boolean> | null = null

async function tryRefresh(): Promise<boolean> {
  if (!refreshing) {
    refreshing = fetch('/api/auth/refresh', { method: 'POST', credentials: 'include' })
      .then(async (res) => {
        const body = await res.json().catch(() => null)
        if (res.ok && body && body.code === 0 && body.data?.accessToken) {
          setToken(body.data.accessToken)
          return true
        }
        return false
      })
      .catch(() => false)
      .finally(() => {
        refreshing = null
      })
  }
  return refreshing
}

interface RequestOptions {
  method?: string
  body?: any
  headers?: Record<string, string>
  auth?: boolean
  _retried?: boolean
}

export async function request<T = any>(path: string, options: RequestOptions = {}): Promise<T> {
  const { method = 'GET', body, headers = {}, auth = true, _retried = false } = options
  const finalHeaders: Record<string, string> = { ...headers }
  if (body !== undefined) {
    finalHeaders['Content-Type'] = 'application/json'
  }
  if (auth) {
    const token = getToken()
    if (token) {
      finalHeaders['Authorization'] = `Bearer ${token}`
    }
  }

  const res = await fetch(path, {
    method,
    headers: finalHeaders,
    body: body === undefined ? undefined : JSON.stringify(body),
    credentials: 'include'
  })

  const text = await res.text()
  let payload: any = null
  try {
    payload = text ? JSON.parse(text) : null
  } catch {
    payload = null
  }

  if (res.status === 401 && auth && !_retried) {
    if (await tryRefresh()) {
      return request<T>(path, { ...options, _retried: true })
    }
    clearToken()
    if (!location.pathname.startsWith('/login')) {
      location.href = `/login?redirect=${encodeURIComponent(location.pathname + location.search)}`
    }
    throw new ApiError({ code: 2001, message: '登录已过期，请重新登录' })
  }

  if (!payload) {
    throw new ApiError({ code: res.status, message: `服务端返回异常（HTTP ${res.status}）` })
  }
  if (payload.code !== 0) {
    throw new ApiError(payload as ApiErrorPayload)
  }
  return payload.data as T
}

export function newIdempotencyKey(): string {
  if (crypto && 'randomUUID' in crypto) {
    return crypto.randomUUID()
  }
  return `${Date.now()}-${Math.random().toString(16).slice(2)}`
}
