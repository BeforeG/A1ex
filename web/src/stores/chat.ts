import { computed, ref } from 'vue'
import { defineStore } from 'pinia'

import {
  createConversation as createConversationApi,
  deleteConversation as deleteConversationApi,
  listConversations,
  listMessages,
  renameConversation as renameConversationApi,
  stopGeneration,
  streamChat,
  type ChatMessage,
  type Conversation,
} from '@/api/chat'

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
  const loading = ref(false)
  const error = ref<string | null>(null)

  const streaming = ref(false)
  const streamingContent = ref('')
  const streamingThinking = ref('')
  const stopped = ref(false)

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
    await loadMessages()
  }

  async function loadMessages(): Promise<void> {
    if (!currentId.value) {
      messages.value = []
      return
    }
    loading.value = true
    try {
      messages.value = await listMessages(currentId.value)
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
  async function send(content: string): Promise<void> {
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

  return {
    conversations,
    currentId,
    current,
    messages,
    loading,
    error,
    streaming,
    streamingContent,
    streamingThinking,
    stopped,
    loadConversations,
    loadMessages,
    select,
    create,
    rename,
    remove,
    send,
    stop,
  }
})
