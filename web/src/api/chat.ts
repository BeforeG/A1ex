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
  onToolRequest?: (payload: ToolRequestPayload) => void
  onApprovalRequired?: (payload: ApprovalPayload) => void
  onToolResult?: (payload: ToolResultPayload) => void
  onSources?: (payload: SourcesPayload) => void
  onPlanRequired?: (payload: PlanPayload) => void
  onPlanStep?: (payload: PlanStepPayload) => void
  onPlanProgress?: (payload: PlanProgressPayload) => void
  onPlanRejected?: () => void
  onError?: (message: string, retryable: boolean) => void
  onDone?: (payload: { messageId: string; status: string; cancelled: boolean }) => void
}

/** 待确认的计划。 */
export interface PlanPayload {
  requestId: string
  goal: string
  steps: string[]
}

/** 计划里某一步的状态变化。 */
export interface PlanStepPayload {
  index: number
  title: string
  status: 'running' | 'done' | 'failed'
}

/** 计划执行进度与估算用量。 */
export interface PlanProgressPayload {
  done: number
  total: number
  tokens: number
}

/** 要随消息发出去的一张图片（base64）。 */
export interface ChatImageInput {
  mimeType: string
  data: string
}

/** 历史消息附带的一张图片。 */
export interface MessageImageInfo {
  id: string
  ordinal: number
  mimeType: string
  sizeBytes: number
}

/** 某个会话里每条消息附带的图片，key 是 messageId。 */
export function listConversationImages(
  conversationId: string,
): Promise<Record<string, MessageImageInfo[]>> {
  return json<Record<string, MessageImageInfo[]>>(
    `/api/conversations/${conversationId}/images`,
  )
}

/** 知识库检索到的一条资料，用来在回答下方标注来源。 */
export interface SourceSnippet {
  index: number
  documentId: string
  title: string
  preview: string
  score: number
}

/** 本轮回答用到的资料来源。 */
export interface SourcesPayload {
  snippets: SourceSnippet[]
}

/** 工具执行前的预览，确认弹窗用它说明「改什么、改哪个文件」。 */
export interface ToolPreview {
  summary: string
  target: string | null
  detail: string | null
}

/** 模型请求调用工具。 */
export interface ToolRequestPayload {
  id: string
  name: string
  arguments: string
}

/** 需要用户确认的工具调用。 */
export interface ApprovalPayload {
  requestId: string
  tool: string
  arguments: string
  risk: 'READ' | 'WRITE' | 'DELETE'
  preview?: ToolPreview | null
}

/** 工具执行结果。 */
export interface ToolResultPayload {
  id: string
  name: string
  content: string
  error: boolean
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

/** 允许或拒绝一次工具调用；重复提交不会让工具执行两次。 */
export function approveTool(requestId: string, approved: boolean): Promise<{ applied: boolean }> {
  return json<{ applied: boolean }>(`/api/tool-approvals/${encodeURIComponent(requestId)}`, {
    method: 'POST',
    body: JSON.stringify({ approved }),
  })
}

/** 开始执行或取消一份待确认的计划。 */
export function approvePlan(requestId: string, approved: boolean): Promise<{ applied: boolean }> {
  return json<{ applied: boolean }>(`/api/plan-approvals/${encodeURIComponent(requestId)}`, {
    method: 'POST',
    body: JSON.stringify({ approved }),
  })
}

/**
 * 发送消息并读取 SSE 流。
 *
 * 返回一个函数，调用它可以让前端放弃读取（浏览器关闭连接，后端会停止生成）。
 */
/** 计划列表里的一步。 */
export interface PlanStepSummary {
  id: string
  ordinal: number
  title: string
  status: 'pending' | 'running' | 'done' | 'failed'
  result: string | null
}

/** 会话里的一份计划，用来发现被中断、可以继续执行的计划。 */
export interface PlanSummary {
  id: string
  goal: string
  status: 'pending' | 'running' | 'done' | 'failed' | 'cancelled' | 'suspended'
  resumable: boolean
  createdAt: string
  steps: PlanStepSummary[]
}

export function listPlans(conversationId: string): Promise<PlanSummary[]> {
  return json<PlanSummary[]>(`/api/conversations/${conversationId}/plans`)
}

/** 继续执行被中断的计划，事件流和普通聊天一样。 */
export async function resumePlan(
  conversationId: string,
  planId: string,
  handlers: StreamHandlers,
): Promise<void> {
  const response = await fetch(
    `/api/conversations/${conversationId}/plans/${encodeURIComponent(planId)}/resume`,
    {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Accept: 'text/event-stream' },
      body: '{}',
    },
  )
  if (!response.ok || !response.body) {
    throw new Error(`继续执行失败（HTTP ${response.status}）`)
  }
  await consumeSse(response.body, handlers)
}

/** 把 SSE 响应体按事件分发给回调。 */
async function consumeSse(
  body: ReadableStream<Uint8Array>,
  handlers: StreamHandlers,
): Promise<void> {
  const reader = body.getReader()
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
    } else if (eventName === 'tool_request') {
      handlers.onToolRequest?.(payload as ToolRequestPayload)
    } else if (eventName === 'approval_required') {
      handlers.onApprovalRequired?.(payload as ApprovalPayload)
    } else if (eventName === 'tool_result') {
      handlers.onToolResult?.(payload as ToolResultPayload)
    } else if (eventName === 'sources') {
      handlers.onSources?.(payload as SourcesPayload)
    } else if (eventName === 'plan_required') {
      handlers.onPlanRequired?.(payload as PlanPayload)
    } else if (eventName === 'plan_step') {
      handlers.onPlanStep?.(payload as PlanStepPayload)
    } else if (eventName === 'plan_progress') {
      handlers.onPlanProgress?.(payload as PlanProgressPayload)
    } else if (eventName === 'plan_rejected') {
      handlers.onPlanRejected?.()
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

export async function streamChat(
  conversationId: string,
  content: string,
  handlers: StreamHandlers,
  plan = false,
  images: ChatImageInput[] = [],
): Promise<void> {
  const response = await fetch(`/api/conversations/${conversationId}/chat`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Accept: 'text/event-stream' },
    body: JSON.stringify({ content, plan, images }),
  })
  if (!response.ok || !response.body) {
    throw new Error(`发送失败（HTTP ${response.status}）`)
  }
  await consumeSse(response.body, handlers)
}
