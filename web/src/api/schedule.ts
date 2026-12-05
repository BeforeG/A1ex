/**
 * 定时任务接口的客户端。
 */

/** 一条定时任务。 */
export interface ScheduledTaskView {
  id: string
  name: string
  prompt: string
  schedule: string
  timezone: string
  enabled: boolean
  oneTime: boolean
  nextRunAt: string | null
  createdAt: string
}

/** 一次执行记录。 */
export interface TaskRunView {
  id: string
  taskId: string
  startedAt: string
  finishedAt: string | null
  status: 'running' | 'done' | 'failed' | 'suspended'
  summary: string | null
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

export function listTasks(): Promise<ScheduledTaskView[]> {
  return request<ScheduledTaskView[]>('/api/scheduled-tasks')
}

/** schedule 可以是六段 cron，也可以是 `ONCE:2026-12-06T09:00:00Z`。 */
export function createTask(input: {
  name: string
  prompt: string
  schedule: string
  timezone: string
}): Promise<ScheduledTaskView> {
  return request<ScheduledTaskView>('/api/scheduled-tasks', {
    method: 'POST',
    body: JSON.stringify(input),
  })
}

export function deleteTask(id: string): Promise<{ deleted: boolean }> {
  return request<{ deleted: boolean }>(`/api/scheduled-tasks/${encodeURIComponent(id)}`, {
    method: 'DELETE',
  })
}

export function runTask(id: string): Promise<TaskRunView> {
  return request<TaskRunView>(`/api/scheduled-tasks/${encodeURIComponent(id)}/run`, {
    method: 'POST',
    body: '{}',
  })
}

export function listRuns(id: string): Promise<TaskRunView[]> {
  return request<TaskRunView[]>(`/api/scheduled-tasks/${encodeURIComponent(id)}/runs`)
}
