/**
 * 当前账号自己的接口。
 */

async function request<T>(path: string, body: unknown): Promise<T> {
  const response = await fetch(path, {
    method: 'POST',
    headers: { Accept: 'application/json', 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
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

/** 修改自己的密码；成功后所有会话失效，需要重新登录。 */
export function changePassword(
  oldPassword: string,
  newPassword: string,
): Promise<{ changed: boolean }> {
  return request<{ changed: boolean }>('/api/account/password', { oldPassword, newPassword })
}
