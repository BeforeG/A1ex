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

/** 请求失败时抛出，带上 HTTP 状态码方便界面区分错误类型。 */
export class ApiError extends Error {
  readonly status: number

  constructor(message: string, status: number) {
    super(message)
    this.name = 'ApiError'
    this.status = status
  }
}

async function getJson<T>(path: string): Promise<T> {
  const response = await fetch(path, { headers: { Accept: 'application/json' } })
  if (!response.ok) {
    throw new ApiError(`请求 ${path} 失败（HTTP ${response.status}）`, response.status)
  }
  return (await response.json()) as T
}

/** 读取后端健康状态。 */
export function fetchHealth(): Promise<HealthResponse> {
  return getJson<HealthResponse>('/api/health')
}
