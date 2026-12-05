/**
 * 与后端通信的唯一入口。
 *
 * 所有请求都走相对路径：开发时由 Vite 代理转发到 127.0.0.1:8080，
 * 打包后由 Spring Boot 同源提供，因此不需要配置地址。
 */

/** 后端健康检查的响应体，与 agent-app 的 HealthController.Health 一一对应。 */
export interface HealthResponse {
  status: string
  name: string
  version: string
}

/** 设置页的数据，对应 SettingsController 的 SettingsView（不含明文 Key）。 */
export interface SettingsView {
  configDir: string
  dataDir: string
  dataDirUnderCloudSync: boolean
  baseUrl: string
  modelName: string
  apiKeyConfigured: boolean
  apiKeyMasked: string | null
  workspaces: string[]
  wizardCompleted: boolean
}

/** 连接测试结果的分类，与后端 ConnectionStatus 对应。 */
export type ConnectionStatus = 'OK' | 'MISSING_KEY' | 'INVALID_KEY' | 'NETWORK' | 'SERVER'

export interface ConnectionTestResult {
  status: ConnectionStatus
  message: string
  httpStatus: number | null
}

/** 一个目录条目。 */
export interface DirectoryEntry {
  name: string
  path: string
}

export interface DirectoryListing {
  path: string
  parent: string | null
  directories: DirectoryEntry[]
}

export interface DataDirectoryChange {
  dataDir: string
  restartRequired: boolean
  filesCopied: number
  bytesCopied: number
}

/** 请求失败时抛出，带上 HTTP 状态码方便界面区分错误类型。 */
export class ApiError extends Error {
  readonly status: number

  constructor(message: string, status: number) {
    super(message)
    this.name = 'ApiError'
    this.status = status
  }
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const response = await fetch(path, {
    headers: { Accept: 'application/json', ...(init?.body ? { 'Content-Type': 'application/json' } : {}) },
    ...init,
  })
  if (!response.ok) {
    let message = `请求 ${path} 失败（HTTP ${response.status}）`
    try {
      const body = (await response.json()) as { message?: string }
      if (body.message) {
        message = body.message
      }
    } catch {
      // 响应不是 JSON，用默认提示
    }
    throw new ApiError(message, response.status)
  }
  if (response.status === 204) {
    return undefined as T
  }
  return (await response.json()) as T
}

/** 读取后端健康状态。 */
export function fetchHealth(): Promise<HealthResponse> {
  return request<HealthResponse>('/api/health')
}

/** 读取全部设置。 */
export function fetchSettings(): Promise<SettingsView> {
  return request<SettingsView>('/api/settings')
}

/** 保存模型地址与名字。 */
export function saveModel(baseUrl: string, modelName: string): Promise<SettingsView> {
  return request<SettingsView>('/api/settings/model', {
    method: 'PUT',
    body: JSON.stringify({ baseUrl, modelName }),
  })
}

/** 保存 API Key（响应里只有掩码）。 */
export function saveApiKey(apiKey: string): Promise<SettingsView> {
  return request<SettingsView>('/api/settings/api-key', {
    method: 'PUT',
    body: JSON.stringify({ apiKey }),
  })
}

/** 删除 API Key。 */
export function clearApiKey(): Promise<SettingsView> {
  return request<SettingsView>('/api/settings/api-key', { method: 'DELETE' })
}

/** 测试模型连接。 */
export function testConnection(): Promise<ConnectionTestResult> {
  return request<ConnectionTestResult>('/api/settings/test-connection', {
    method: 'POST',
    body: '{}',
  })
}

/** 加入工作区。 */
export function addWorkspace(path: string): Promise<{ workspaces: string[] }> {
  return request<{ workspaces: string[] }>('/api/settings/workspaces', {
    method: 'POST',
    body: JSON.stringify({ path }),
  })
}

/** 移除工作区。 */
export function removeWorkspace(path: string): Promise<{ workspaces: string[] }> {
  return request<{ workspaces: string[] }>('/api/settings/workspaces/remove', {
    method: 'POST',
    body: JSON.stringify({ path }),
  })
}

/** 更换数据目录（后端返回 restartRequired）。 */
export function switchDataDirectory(path: string): Promise<DataDirectoryChange> {
  return request<DataDirectoryChange>('/api/settings/data-directory', {
    method: 'POST',
    body: JSON.stringify({ path }),
  })
}

/** 浏览目录。 */
export function listDirectories(path?: string): Promise<DirectoryListing> {
  const query = path ? `?path=${encodeURIComponent(path)}` : ''
  return request<DirectoryListing>(`/api/settings/directories${query}`)
}

/** 退出应用：后端返回后稍等片刻结束进程，前端只能提示用户。 */
export function exitApp(): Promise<{ exiting: boolean }> {
  return request<{ exiting: boolean }>('/api/app/exit', { method: 'POST', body: '{}' })
}

/** 当前模型能力（例如是否支持图片输入），界面据此禁用入口。 */
export function fetchCapabilities(): Promise<{ images: boolean }> {
  return request<{ images: boolean }>('/api/settings/capabilities')
}
