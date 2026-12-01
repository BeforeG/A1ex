import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'

import {
  createConversation,
  deleteConversation,
  listConversations,
  listMessages,
  stopGeneration,
  streamChat,
} from '@/api/chat'
import { useChatStore } from '@/stores/chat'

vi.mock('@/api/chat', () => ({
  listConversations: vi.fn(),
  createConversation: vi.fn(),
  listMessages: vi.fn(),
  deleteConversation: vi.fn(),
  stopGeneration: vi.fn(),
  streamChat: vi.fn(),
  renameConversation: vi.fn(),
}))

const conversation = {
  id: 'c1',
  title: '第一个对话',
  createdAt: '2026-12-01T10:00:00Z',
  updatedAt: '2026-12-01T10:00:00Z',
}

describe('chat store', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.mocked(listConversations).mockReset()
    vi.mocked(createConversation).mockReset()
    vi.mocked(listMessages).mockReset()
    vi.mocked(deleteConversation).mockReset()
    vi.mocked(stopGeneration).mockReset()
    vi.mocked(streamChat).mockReset()
  })

  it('加载会话并在选中时加载消息', async () => {
    vi.mocked(listConversations).mockResolvedValue([conversation])
    vi.mocked(listMessages).mockResolvedValue([])

    const store = useChatStore()
    await store.loadConversations()
    await store.select('c1')

    expect(store.conversations).toHaveLength(1)
    expect(store.currentId).toBe('c1')
    expect(store.current?.title).toBe('第一个对话')
  })

  it('没有会话时发消息会先自动建一个', async () => {
    vi.mocked(createConversation).mockResolvedValue(conversation)
    vi.mocked(streamChat).mockImplementation(async (_id, _content, handlers) => {
      handlers.onToken?.('你好')
      handlers.onDone?.({ messageId: 'm2', status: 'complete', cancelled: false })
    })
    vi.mocked(listMessages).mockResolvedValue([])
    vi.mocked(listConversations).mockResolvedValue([conversation])

    const store = useChatStore()
    await store.send('你好')

    expect(createConversation).toHaveBeenCalled()
    expect(streamChat).toHaveBeenCalledWith('c1', '你好', expect.anything())
    expect(store.streamingContent).toBe('你好')
    expect(store.streaming).toBe(false)
  })

  it('停止生成时调用停止接口并记下 stopped', async () => {
    vi.mocked(listConversations).mockResolvedValue([conversation])
    vi.mocked(listMessages).mockResolvedValue([])
    vi.mocked(stopGeneration).mockResolvedValue({ stopped: true })
    vi.mocked(streamChat).mockImplementation(async (_id, _content, handlers) => {
      handlers.onDone?.({ messageId: 'm2', status: 'partial', cancelled: true })
    })

    const store = useChatStore()
    await store.loadConversations()
    await store.select('c1')
    await store.send('写长一点')
    await store.stop()

    expect(store.stopped).toBe(true)
  })

  it('流式出错时记录错误信息', async () => {
    vi.mocked(listConversations).mockResolvedValue([conversation])
    vi.mocked(listMessages).mockResolvedValue([])
    vi.mocked(streamChat).mockImplementation(async (_id, _content, handlers) => {
      handlers.onError?.('API Key 无效', false)
    })

    const store = useChatStore()
    await store.loadConversations()
    await store.select('c1')
    await store.send('你好')

    expect(store.error).toBe('API Key 无效')
  })

  it('删除会话后从列表移除并清空当前会话', async () => {
    vi.mocked(listConversations).mockResolvedValue([conversation])
    vi.mocked(listMessages).mockResolvedValue([])
    vi.mocked(deleteConversation).mockResolvedValue(undefined)

    const store = useChatStore()
    await store.loadConversations()
    await store.select('c1')
    await store.remove('c1')

    expect(store.conversations).toHaveLength(0)
    expect(store.currentId).toBeNull()
  })
})
