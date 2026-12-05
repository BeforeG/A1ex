import { computed, ref } from 'vue'
import { defineStore } from 'pinia'

import {
  approvePlan,
  approveTool,
  createConversation as createConversationApi,
  deleteConversation as deleteConversationApi,
  listConversations,
  listConversationImages,
  listMessages,
  listPlans,
  renameConversation as renameConversationApi,
  resumePlan as resumePlanApi,
  stopGeneration,
  streamChat,
  type ApprovalPayload,
  type ChatImageInput,
  type ChatMessage,
  type Conversation,
  type MessageImageInfo,
  type PlanPayload,
  type PlanProgressPayload,
  type PlanStepPayload,
  type PlanSummary,
  type SourceSnippet,
} from '@/api/chat'

/** 一次工具调用在界面上的状态。 */
export interface ToolStep {
  id: string
  name: string
  arguments: string
  status: 'running' | 'waiting' | 'done' | 'error' | 'rejected'
  result: string | null
}

/**
 * 聊天页状态。
 *
 * 状态分三块：会话列表、当前会话的消息、正在流式输出的临时内容。
 * 流式过程中只改 `streaming*` 这几个字段，结束后重新拉一次消息列表，保证界面和服务端一致。
 */
export const useChatStore = defineStore('chat', () => {
  const conversations = ref<Conversation[]>([])
  const currentId = ref<string | null>(null)
  const messages = ref<ChatMessage[]>([])
  /** 每条消息附带的图片（key 是 messageId），历史渲染用。 */
  const messageImages = ref<Record<string, MessageImageInfo[]>>({})
  const loading = ref(false)
  const error = ref<string | null>(null)

  const streaming = ref(false)
  const streamingContent = ref('')
  const streamingThinking = ref('')
  const stopped = ref(false)

  /** 本轮回答里的工具调用过程（只在流式期间展示，历史消息里暂不落库）。 */
  const toolSteps = ref<ToolStep[]>([])
  /** 正在等待用户确认的工具调用。 */
  const pendingApproval = ref<ApprovalPayload | null>(null)

  /** 计划模式开关：打开后先让模型出计划，用户确认后再执行。 */
  const planMode = ref(false)
  /** 正在等待确认的计划。 */
  const pendingPlan = ref<PlanPayload | null>(null)
  /** 已确认计划的执行状态。 */
  const planSteps = ref<PlanStepPayload[]>([])
  /** 计划执行进度：已完成步数/总步数/估算 token。 */
  const planProgress = ref<PlanProgressPayload | null>(null)
  /** 用户取消了计划。 */
  const planCancelled = ref(false)
  /** 上次没执行完、可以继续的计划。 */
  const suspendedPlan = ref<PlanSummary | null>(null)

  /** 本轮回答用到的知识库资料（来源引用）。 */
  const sources = ref<SourceSnippet[]>([])
  /** 本轮是否收到过后端的 sources 事件；收到但列表为空表示知识库里没有相关内容。 */
  const sourcesReceived = ref(false)

  const current = computed(
    () => conversations.value.find((item) => item.id === currentId.value) ?? null,
  )

  async function loadConversations(): Promise<void> {
    try {
      conversations.value = await listConversations()
    } catch (cause) {
      error.value = cause instanceof Error ? cause.message : String(cause)
    }
  }

  async function select(id: string): Promise<void> {
    currentId.value = id
    error.value = null
    sources.value = []
    sourcesReceived.value = false
    await loadMessages()
    await loadSuspendedPlan()
  }

  /** 找出当前会话里被中断、还能继续执行的计划。 */
  async function loadSuspendedPlan(): Promise<void> {
    if (!currentId.value) {
      suspendedPlan.value = null
      return
    }
    try {
      const plans = await listPlans(currentId.value)
      suspendedPlan.value =
        plans.find((plan) => plan.status === 'suspended' && plan.resumable) ?? null
    } catch (cause) {
      error.value = cause instanceof Error ? cause.message : String(cause)
    }
  }

  async function loadMessages(): Promise<void> {
    if (!currentId.value) {
      messages.value = []
      return
    }
    loading.value = true
    try {
      messages.value = await listMessages(currentId.value)
      messageImages.value = await listConversationImages(currentId.value)
    } catch (cause) {
      error.value = cause instanceof Error ? cause.message : String(cause)
    } finally {
      loading.value = false
    }
  }

  async function create(title?: string): Promise<Conversation | null> {
    try {
      const conversation = await createConversationApi(title)
      conversations.value = [conversation, ...conversations.value]
      currentId.value = conversation.id
      messages.value = []
      return conversation
    } catch (cause) {
      error.value = cause instanceof Error ? cause.message : String(cause)
      return null
    }
  }

  async function rename(id: string, title: string): Promise<void> {
    try {
      const updated = await renameConversationApi(id, title)
      conversations.value = conversations.value.map((item) => (item.id === id ? updated : item))
    } catch (cause) {
      error.value = cause instanceof Error ? cause.message : String(cause)
    }
  }

  async function remove(id: string): Promise<void> {
    try {
      await deleteConversationApi(id)
      conversations.value = conversations.value.filter((item) => item.id !== id)
      if (currentId.value === id) {
        currentId.value = null
        messages.value = []
      }
    } catch (cause) {
      error.value = cause instanceof Error ? cause.message : String(cause)
    }
  }

  /** 发送消息并消费 SSE 流。 */
  async function send(content: string, images: ChatImageInput[] = []): Promise<void> {
    if (!content.trim() || streaming.value) {
      return
    }
    if (!currentId.value) {
      const created = await create()
      if (!created) {
        return
      }
    }
    const conversationId = currentId.value as string
    error.value = null
    streaming.value = true
    stopped.value = false
    streamingContent.value = ''
    streamingThinking.value = ''
    toolSteps.value = []
    sources.value = []
    sourcesReceived.value = false
    pendingApproval.value = null
    pendingPlan.value = null
    planSteps.value = []
    planProgress.value = null
    planCancelled.value = false

    // 先把用户消息显示出来，不用等后端返回
    messages.value = [
      ...messages.value,
      {
        id: `local-${Date.now()}`,
        conversationId,
        seq: Number.MAX_SAFE_INTEGER,
        role: 'USER',
        content,
        thinking: null,
        toolCalls: null,
        status: 'complete',
        createdAt: new Date().toISOString(),
      },
    ]

    try {
      await streamChat(conversationId, content, {
        onThinking: (text) => {
          streamingThinking.value += text
        },
        onToken: (text) => {
          streamingContent.value += text
        },
        onToolRequest: (payload) => {
          toolSteps.value = [
            ...toolSteps.value,
            {
              id: payload.id,
              name: payload.name,
              arguments: payload.arguments,
              status: 'running',
              result: null,
            },
          ]
        },
        onApprovalRequired: (payload) => {
          pendingApproval.value = payload
          const steps = [...toolSteps.value]
          for (let index = steps.length - 1; index >= 0; index--) {
            if (steps[index]!.status === 'running') {
              steps[index] = { ...steps[index]!, status: 'waiting' }
              break
            }
          }
          toolSteps.value = steps
        },
        onToolResult: (payload) => {
          const status = payload.error ? 'error' : 'done'
          toolSteps.value = toolSteps.value.map((step) =>
            step.id === payload.id ? { ...step, status, result: payload.content } : step,
          )
          if (pendingApproval.value) {
            pendingApproval.value = null
          }
        },
        onSources: (payload) => {
          sources.value = payload.snippets
          sourcesReceived.value = true
        },
        onPlanRequired: (payload) => {
          pendingPlan.value = payload
          planSteps.value = payload.steps.map((title, index) => ({
            index: index + 1,
            title,
            status: 'running' as const,
          }))
        },
        onPlanStep: (payload) => {
          const steps = [...planSteps.value]
          const position = steps.findIndex((step) => step.index === payload.index)
          if (position >= 0) {
            steps[position] = { ...steps[position]!, title: payload.title, status: payload.status }
          } else {
            steps.push(payload)
          }
          planSteps.value = steps
          if (payload.status !== 'running') {
            pendingPlan.value = null
          }
        },
        onPlanProgress: (payload) => {
          planProgress.value = payload
        },
        onPlanRejected: () => {
          pendingPlan.value = null
          planCancelled.value = true
        },
        onError: (message) => {
          error.value = message
        },
        onDone: (payload) => {
          stopped.value = payload.cancelled || payload.status === 'partial'
        },
      }, planMode.value, images)
    } catch (cause) {
      error.value = cause instanceof Error ? cause.message : String(cause)
    } finally {
      streaming.value = false
      await loadMessages()
      await loadSuspendedPlan()
      await loadConversations()
    }
  }

  /** 停止生成。 */
  async function stop(): Promise<void> {
    if (!currentId.value || !streaming.value) {
      return
    }
    try {
      await stopGeneration(currentId.value)
    } catch (cause) {
      error.value = cause instanceof Error ? cause.message : String(cause)
    }
  }

  /** 允许或拒绝当前等待确认的工具调用。 */
  async function approve(approved: boolean): Promise<void> {
    const approval = pendingApproval.value
    if (!approval) {
      return
    }
    pendingApproval.value = null
    try {
      await approveTool(approval.requestId, approved)
      toolSteps.value = toolSteps.value.map((step) => {
        if (step.status !== 'waiting') {
          return step
        }
        return { ...step, status: approved ? 'running' : 'rejected' }
      })
    } catch (cause) {
      error.value = cause instanceof Error ? cause.message : String(cause)
    }
  }

  /** 开始执行或取消待确认的计划。 */
  async function decidePlan(approved: boolean): Promise<void> {
    const plan = pendingPlan.value
    if (!plan) {
      return
    }
    pendingPlan.value = null
    try {
      await approvePlan(plan.requestId, approved)
      if (!approved) {
        planCancelled.value = true
      }
    } catch (cause) {
      error.value = cause instanceof Error ? cause.message : String(cause)
    }
  }

  /** 继续执行上一次被中断的计划（只跑没完成的步骤）。 */
  async function resume(): Promise<void> {
    const plan = suspendedPlan.value
    const conversationId = currentId.value
    if (!plan || !conversationId || streaming.value) {
      return
    }
    streaming.value = true
    stopped.value = false
    error.value = null
    streamingContent.value = ''
    streamingThinking.value = ''
    toolSteps.value = []
    sources.value = []
    sourcesReceived.value = false
    planSteps.value = []
    planProgress.value = null
    planCancelled.value = false
    pendingPlan.value = null
    suspendedPlan.value = null
    try {
      await resumePlanApi(conversationId, plan.id, {
        onThinking: (text) => {
          streamingThinking.value += text
        },
        onToken: (text) => {
          streamingContent.value += text
        },
        onPlanStep: (payload) => {
          const steps = [...planSteps.value]
          const position = steps.findIndex((step) => step.index === payload.index)
          if (position >= 0) {
            steps[position] = { ...steps[position]!, title: payload.title, status: payload.status }
          } else {
            steps.push(payload)
          }
          planSteps.value = steps
        },
        onPlanProgress: (payload) => {
          planProgress.value = payload
        },
        onError: (message) => {
          error.value = message
        },
        onDone: (payload) => {
          stopped.value = payload.cancelled || payload.status === 'partial'
        },
      })
    } catch (cause) {
      error.value = cause instanceof Error ? cause.message : String(cause)
    } finally {
      streaming.value = false
      await loadMessages()
      await loadSuspendedPlan()
      await loadConversations()
    }
  }

  return {
    conversations,
    currentId,
    current,
    messages,
    messageImages,
    loading,
    error,
    streaming,
    streamingContent,
    streamingThinking,
    stopped,
    toolSteps,
    pendingApproval,
    planMode,
    pendingPlan,
    planSteps,
    planProgress,
    planCancelled,
    suspendedPlan,
    sources,
    sourcesReceived,
    loadConversations,
    loadMessages,
    loadSuspendedPlan,
    select,
    create,
    rename,
    remove,
    send,
    stop,
    approve,
    decidePlan,
    resume,
  }
})
