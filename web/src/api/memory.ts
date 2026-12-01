/**
 * 长期记忆接口的客户端：列表、确认/拒绝、删除、总开关。
 */

/** 一条记忆。 */
export interface MemoryItem {
  id: string
  kind: 'preference' | 'fact' | 'profile'
  content: string
  status: 'pending' | 'confirmed' | 'rejected'
  createdAt: string
  confirmedAt: string | null
}

/** 列表 + 开关状态。 */
export interface MemoryList {
  enabled: boolean
  memories: MemoryItem[]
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
    throw new Error(message)
  }
  return (await response.json()) as T
}

export function listMemories(): Promise<MemoryList> {
  return request<MemoryList>('/api/memories')
}

/** 确认一条待确认记忆，确认后才进入画像。 */
export function confirmMemory(id: string): Promise<{ updated: boolean }> {
  return request<{ updated: boolean }>(`/api/memories/${encodeURIComponent(id)}/confirm`, {
    method: 'POST',
    body: '{}',
  })
}

export function rejectMemory(id: string): Promise<{ updated: boolean }> {
  return request<{ updated: boolean }>(`/api/memories/${encodeURIComponent(id)}/reject`, {
    method: 'POST',
    body: '{}',
  })
}

export function deleteMemory(id: string): Promise<{ deleted: boolean }> {
  return request<{ deleted: boolean }>(`/api/memories/${encodeURIComponent(id)}`, {
    method: 'DELETE',
  })
}

export function setMemoryEnabled(enabled: boolean): Promise<{ enabled: boolean }> {
  return request<{ enabled: boolean }>('/api/memories/settings', {
    method: 'PUT',
    body: JSON.stringify({ enabled }),
  })
}
