/**
 * 管理员接口：用户列表、启用/停用、重置密码。
 */

export interface AdminUser {
  id: string
  username: string
  displayName: string
  role: 'admin' | 'user'
  enabled: boolean
  createdAt: string
  lastLoginAt: string | null
}

async function request<T>(path: string, method: string, body?: unknown): Promise<T> {
  const response = await fetch(path, {
    method,
    headers: {
      Accept: 'application/json',
      ...(body === undefined ? {} : { 'Content-Type': 'application/json' }),
    },
    body: body === undefined ? undefined : JSON.stringify(body),
  })
  if (!response.ok) {
    let message = `请求失败（HTTP ${response.status}）`
    try {
      const data = (await response.json()) as { message?: string }
      if (data.message) {
        message = data.message
      }
    } catch {
      // 非 JSON 响应
    }
    throw new Error(message)
  }
  return (await response.json()) as T
}

export function listUsers(): Promise<AdminUser[]> {
  return request<AdminUser[]>('/api/admin/users', 'GET')
}

export function setUserEnabled(id: string, enabled: boolean): Promise<AdminUser> {
  return request<AdminUser>(`/api/admin/users/${id}/enabled`, 'PATCH', { enabled })
}

export function resetUserPassword(
  id: string,
  newPassword: string,
): Promise<{ changed: boolean }> {
  return request<{ changed: boolean }>(`/api/admin/users/${id}/password`, 'POST', { newPassword })
}
