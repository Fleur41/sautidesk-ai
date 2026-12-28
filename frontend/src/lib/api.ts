/** The API client: sends the access token, and renews it once when it has expired. */

// Empty means that the backend also serves this page.
const SERVER = (import.meta.env.VITE_API_URL ?? 'http://localhost:8000') || location.origin
const ROOT = `${SERVER.replace(/\/+$/, '')}/api/v1`
const STORAGE_KEY = 'sautidesk.session'

export type Tokens = { access_token: string; refresh_token: string }

/** `message` can be shown to the user. `status` is 0 when the server could not be reached. */
export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly code: string,
    message: string,
  ) {
    super(message)
  }
}

const listeners = new Set<() => void>()

export const session = {
  read(): Tokens | null {
    try {
      return JSON.parse(localStorage.getItem(STORAGE_KEY) ?? 'null')
    } catch {
      return null
    }
  },
  write(tokens: Tokens | null) {
    if (tokens) {
      const { access_token, refresh_token } = tokens
      localStorage.setItem(STORAGE_KEY, JSON.stringify({ access_token, refresh_token }))
    } else {
      localStorage.removeItem(STORAGE_KEY)
    }
    listeners.forEach((listener) => listener())
  },
  signedIn: () => localStorage.getItem(STORAGE_KEY) !== null,
  /** Also hears about sign-in and sign-out in other tabs. */
  subscribe(listener: () => void) {
    listeners.add(listener)
    window.addEventListener('storage', listener)
    return () => {
      listeners.delete(listener)
      window.removeEventListener('storage', listener)
    }
  },
}

const signedOut = () => new ApiError(401, 'signed_out', 'Please sign in again.')

async function send<T>(method: string, path: string, body?: unknown, token?: string): Promise<T> {
  let response: Response
  try {
    response = await fetch(ROOT + path, {
      method,
      headers: {
        ...(body === undefined ? {} : { 'Content-Type': 'application/json' }),
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
      signal: AbortSignal.timeout(20_000),
    })
  } catch {
    throw new ApiError(0, 'offline', "Can't reach SautiDesk. Check your connection and try again.")
  }
  const text = await response.text()
  let data
  try {
    data = text ? JSON.parse(text) : undefined
  } catch {
    data = undefined
  }
  if (response.ok) return data as T
  const error = data?.error
  const field = Array.isArray(error?.details) ? error.details[0]?.message?.replace(/^Value error, /, '') : undefined
  throw new ApiError(
    response.status,
    error?.code ?? 'unexpected',
    field ?? error?.message ?? 'Something went wrong. Please try again.',
  )
}

let refreshing: Promise<string> | null = null

/** Requests that fail together share one refresh. Being offline must not sign anyone out. */
export function renewToken(rejected: string): Promise<string> {
  const current = session.read()
  if (!current) return Promise.reject(signedOut())
  if (current.access_token !== rejected) return Promise.resolve(current.access_token)
  refreshing ??= send<Tokens>('POST', '/auth/refresh', { refresh_token: current.refresh_token })
    .then((tokens) => {
      session.write(tokens)
      return tokens.access_token
    })
    .catch((error: ApiError) => {
      if (error.status !== 401 && error.status !== 403) throw error
      session.write(null)
      throw signedOut()
    })
    .finally(() => {
      refreshing = null
    })
  return refreshing
}

async function request<T>(method: string, path: string, body?: unknown): Promise<T> {
  const token = session.read()?.access_token
  if (!token) throw signedOut()
  try {
    return await send<T>(method, path, body, token)
  } catch (error) {
    if (!(error instanceof ApiError) || error.status !== 401) throw error
    return send<T>(method, path, body, await renewToken(token))
  }
}

type Params = Record<string, string | number | boolean | string[] | undefined>

export const api = {
  get<T>(path: string, params: Params = {}) {
    const query = new URLSearchParams()
    for (const [key, value] of Object.entries(params)) {
      if (Array.isArray(value)) value.forEach((item) => query.append(key, item))
      else if (value !== undefined && value !== '') query.set(key, String(value))
    }
    return request<T>('GET', query.size ? `${path}?${query}` : path)
  },
  post: <T = void>(path: string, body?: unknown) => request<T>('POST', path, body),
  patch: <T = void>(path: string, body: unknown) => request<T>('PATCH', path, body),
  put: <T = void>(path: string, body: unknown) => request<T>('PUT', path, body),
  delete: (path: string) => request<void>('DELETE', path),

  async login(email: string, password: string) {
    session.write(await send<Tokens>('POST', '/auth/login', { email, password }))
  },
  async register(body: Record<'email' | 'password' | 'full_name' | 'business_name', string>) {
    session.write(await send<Tokens>('POST', '/auth/register', body))
  },
  forgotPassword: (email: string) => send<void>('POST', '/auth/password/forgot', { email }),
  /** Ends every session, so this browser is signed out too. */
  async resetPassword(token: string, password: string) {
    await send<void>('POST', '/auth/password/reset', { token, password })
    session.write(null)
  },
  /** The server ends the session on every device. This browser is signed out even if that fails. */
  async logout() {
    await request('POST', '/auth/logout').catch(() => undefined)
    session.write(null)
  },
}

export const LIVE_URL = `${ROOT.replace(/^http/, 'ws')}/live`
