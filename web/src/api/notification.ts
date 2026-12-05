/**
 * 应用内通知接口的客户端。
 */

/** 一条通知。 */
export interface NotificationItem {
  id: string
  kind: string
  title: string
  body: string
  read: boolean
  createdAt: string
}

export interface NotificationList {
  unread: number
  notifications: NotificationItem[]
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
    throw new Error(`请求失败（HTTP ${response.status}）`)
  }
  return (await response.json()) as T
}

export function listNotifications(): Promise<NotificationList> {
  return request<NotificationList>('/api/notifications')
}

export function markRead(id: string): Promise<{ updated: boolean }> {
  return request<{ updated: boolean }>(`/api/notifications/${encodeURIComponent(id)}/read`, {
    method: 'POST',
    body: '{}',
  })
}

export function markAllRead(): Promise<{ updated: number }> {
  return request<{ updated: number }>('/api/notifications/read-all', {
    method: 'POST',
    body: '{}',
  })
}
