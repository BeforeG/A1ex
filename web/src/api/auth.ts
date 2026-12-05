/**
 * 账号接口：注册、登录、登出、当前用户。
 */

export interface AuthUser {
  id: string
  username: string
  displayName: string
  role: 'admin' | 'user'
}

export interface AuthResult {
  user: AuthUser
  firstAdmin: boolean
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const response = await fetch(path, {
    headers: {
      Accept: 'application/json',
      ...(init?.body ? { 'Content-Type': 'application/json' } : {}),
    },
    ...init,
  })
  if (!response.ok) {
    let message = `请求失败（HTTP ${response.status}）`
    try {
      const body = (await response.json()) as { message?: string }
      if (body.message) {
        message = body.message
      }
    } catch {
      // 非 JSON 响应
    }
    const error = new Error(message) as Error & { status: number }
    error.status = response.status
    throw error
  }
  return (await response.json()) as T
}

/** 当前登录用户；未登录时抛 401。 */
export function fetchMe(): Promise<AuthUser> {
  return request<AuthUser>('/api/auth/me')
}

export function login(username: string, password: string): Promise<AuthResult> {
  return request<AuthResult>('/api/auth/login', {
    method: 'POST',
    body: JSON.stringify({ username, password }),
  })
}

export function register(
  username: string,
  password: string,
  displayName?: string,
): Promise<AuthResult> {
  return request<AuthResult>('/api/auth/register', {
    method: 'POST',
    body: JSON.stringify({ username, password, displayName: displayName ?? '' }),
  })
}

export function logout(): Promise<{ loggedOut: boolean }> {
  return request<{ loggedOut: boolean }>('/api/auth/logout', {
    method: 'POST',
    body: '{}',
  })
}
