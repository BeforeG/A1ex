/**
 * 后端聊天接口的客户端。
 *
 * 会话列表等用普通 JSON 请求；发消息用 fetch 读 SSE 流（EventSource 不支持 POST）。
 */

export interface Conversation {
  id: string
  title: string
  createdAt: string
  updatedAt: string
}

export interface ChatMessage {
  id: string
  conversationId: string
  seq: number
  role: 'SYSTEM' | 'USER' | 'ASSISTANT' | 'TOOL'
  content: string
  thinking: string | null
  toolCalls: string | null
  status: string
  createdAt: string
}

/** SSE 事件回调。 */
export interface StreamHandlers {
  onThinking?: (text: string) => void
  onToken?: (text: string) => void
  onError?: (message: string, retryable: boolean) => void
  onDone?: (payload: { messageId: string; status: string; cancelled: boolean }) => void
}

async function json<T>(path: string, init?: RequestInit): Promise<T> {
  const response = await fetch(path, {
    headers: { Accept: 'application/json', ...(init?.body ? { 'Content-Type': 'application/json' } : {}) },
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
  if (response.status === 204) {
    return undefined as T
  }
  return (await response.json()) as T
}

export function listConversations(): Promise<Conversation[]> {
  return json<Conversation[]>('/api/conversations')
}

export function createConversation(title?: string): Promise<Conversation> {
  return json<Conversation>('/api/conversations', {
    method: 'POST',
    body: JSON.stringify({ title: title ?? '' }),
  })
}

export function renameConversation(id: string, title: string): Promise<Conversation> {
  return json<Conversation>(`/api/conversations/${id}`, {
    method: 'PATCH',
    body: JSON.stringify({ title }),
  })
}

export function deleteConversation(id: string): Promise<void> {
  return json<void>(`/api/conversations/${id}`, { method: 'DELETE' })
}

export function listMessages(id: string): Promise<ChatMessage[]> {
  return json<ChatMessage[]>(`/api/conversations/${id}/messages`)
}

export function stopGeneration(id: string): Promise<{ stopped: boolean }> {
  return json<{ stopped: boolean }>(`/api/conversations/${id}/chat/stop`, { method: 'POST' })
}

/**
 * 发送消息并读取 SSE 流。
 *
 * 返回一个函数，调用它可以让前端放弃读取（浏览器关闭连接，后端会停止生成）。
 */
export async function streamChat(
  conversationId: string,
  content: string,
  handlers: StreamHandlers,
): Promise<void> {
  const response = await fetch(`/api/conversations/${conversationId}/chat`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Accept: 'text/event-stream' },
    body: JSON.stringify({ content }),
  })
  if (!response.ok || !response.body) {
    throw new Error(`发送失败（HTTP ${response.status}）`)
  }

  const reader = response.body.getReader()
  const decoder = new TextDecoder()
  let buffer = ''

  const dispatch = (eventName: string, data: string) => {
    let payload: unknown = data
    try {
      payload = JSON.parse(data)
    } catch {
      // 不是 JSON 就按纯文本处理
    }
    if (eventName === 'thinking') {
      handlers.onThinking?.((payload as { text: string }).text ?? '')
    } else if (eventName === 'token') {
      handlers.onToken?.((payload as { text: string }).text ?? '')
    } else if (eventName === 'error') {
      const error = payload as { message?: string; retryable?: boolean }
      handlers.onError?.(error.message ?? '未知错误', Boolean(error.retryable))
    } else if (eventName === 'done') {
      handlers.onDone?.(payload as { messageId: string; status: string; cancelled: boolean })
    }
  }

  while (true) {
    const { done, value } = await reader.read()
    if (done) {
      break
    }
    buffer += decoder.decode(value, { stream: true })
    let separator = buffer.indexOf('\n\n')
    while (separator >= 0) {
      const rawEvent = buffer.slice(0, separator)
      buffer = buffer.slice(separator + 2)
      let eventName = 'message'
      const dataLines: string[] = []
      for (const line of rawEvent.split('\n')) {
        if (line.startsWith('event:')) {
          eventName = line.slice(6).trim()
        } else if (line.startsWith('data:')) {
          dataLines.push(line.slice(5).trim())
        }
      }
      if (dataLines.length > 0) {
        dispatch(eventName, dataLines.join('\n'))
      }
      separator = buffer.indexOf('\n\n')
    }
  }
}
