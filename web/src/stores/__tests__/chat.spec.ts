import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'

import {
  approvePlan,
  approveTool,
  createConversation,
  deleteConversation,
  listConversations,
  listMessages,
  listConversationImages,
  listPlans,
  resumePlan,
  stopGeneration,
  streamChat,
} from '@/api/chat'
import { useChatStore } from '@/stores/chat'

vi.mock('@/api/chat', () => ({
  listConversations: vi.fn(),
  createConversation: vi.fn(),
  listMessages: vi.fn(),
  listConversationImages: vi.fn(),
  listPlans: vi.fn(),
  resumePlan: vi.fn(),
  deleteConversation: vi.fn(),
  stopGeneration: vi.fn(),
  streamChat: vi.fn(),
  renameConversation: vi.fn(),
  approveTool: vi.fn(),
  approvePlan: vi.fn(),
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
    vi.mocked(listConversationImages).mockReset().mockResolvedValue({})
    vi.mocked(listPlans).mockReset().mockResolvedValue([])
    vi.mocked(resumePlan).mockReset()
    vi.mocked(deleteConversation).mockReset()
    vi.mocked(stopGeneration).mockReset()
    vi.mocked(streamChat).mockReset()
    vi.mocked(approveTool).mockReset()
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
    expect(streamChat).toHaveBeenCalledWith('c1', '你好', expect.anything(), false, [])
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

  const approval = {
    requestId: 'req-1',
    tool: 'write_file',
    arguments: '{"path":"a.txt"}',
    risk: 'WRITE' as const,
    preview: { summary: '覆盖文件 a.txt', target: 'C:\\work\\a.txt', detail: '-旧\n+新' },
  }

  it('记录工具调用过程，允许后状态变为已完成', async () => {
    vi.mocked(listConversations).mockResolvedValue([conversation])
    vi.mocked(listMessages).mockResolvedValue([])
    vi.mocked(approveTool).mockResolvedValue({ applied: true })

    const store = useChatStore()
    vi.mocked(streamChat).mockImplementation(async (_id, _content, handlers) => {
      handlers.onToolRequest?.({
        id: 'call-1',
        name: 'write_file',
        arguments: '{"path":"a.txt"}',
      })
      handlers.onApprovalRequired?.(approval)
      await store.approve(true)
      handlers.onToolResult?.({
        id: 'call-1',
        name: 'write_file',
        content: '已写入 a.txt',
        error: false,
      })
      handlers.onDone?.({ messageId: 'm2', status: 'complete', cancelled: false })
    })

    await store.loadConversations()
    await store.select('c1')
    await store.send('写文件')

    expect(approveTool).toHaveBeenCalledWith('req-1', true)
    expect(store.pendingApproval).toBeNull()
    expect(store.toolSteps).toHaveLength(1)
    expect(store.toolSteps[0]!.status).toBe('done')
    expect(store.toolSteps[0]!.result).toBe('已写入 a.txt')
  })

  it('拒绝确认后不执行，步骤显示失败结果', async () => {
    vi.mocked(listConversations).mockResolvedValue([conversation])
    vi.mocked(listMessages).mockResolvedValue([])
    vi.mocked(approveTool).mockResolvedValue({ applied: true })

    const store = useChatStore()
    vi.mocked(streamChat).mockImplementation(async (_id, _content, handlers) => {
      handlers.onToolRequest?.({ id: 'call-1', name: 'write_file', arguments: '{}' })
      handlers.onApprovalRequired?.(approval)
      await store.approve(false)
      handlers.onToolResult?.({
        id: 'call-1',
        name: 'write_file',
        content: '用户拒绝了这次工具调用',
        error: true,
      })
      handlers.onDone?.({ messageId: 'm2', status: 'complete', cancelled: false })
    })

    await store.loadConversations()
    await store.select('c1')
    await store.send('写文件')

    expect(approveTool).toHaveBeenCalledWith('req-1', false)
    expect(store.toolSteps[0]!.status).toBe('error')
    expect(store.toolSteps[0]!.result).toContain('拒绝')
  })

  it('等待确认时把预览暴露给界面', async () => {
    vi.mocked(listConversations).mockResolvedValue([conversation])
    vi.mocked(listMessages).mockResolvedValue([])
    vi.mocked(approveTool).mockResolvedValue({ applied: true })

    const store = useChatStore()
    let seen: unknown = null
    vi.mocked(streamChat).mockImplementation(async (_id, _content, handlers) => {
      handlers.onToolRequest?.({ id: 'call-1', name: 'write_file', arguments: '{}' })
      handlers.onApprovalRequired?.(approval)
      seen = store.pendingApproval
      expect(store.toolSteps[0]!.status).toBe('waiting')
      await store.approve(true)
      handlers.onDone?.({ messageId: 'm2', status: 'complete', cancelled: false })
    })

    await store.loadConversations()
    await store.select('c1')
    await store.send('写文件')

    expect(seen).toMatchObject({
      requestId: 'req-1',
      preview: { target: 'C:\\work\\a.txt' },
    })
    expect(store.pendingApproval).toBeNull()
  })

  it('收到知识库来源时记下来，切换会话后清空', async () => {
    vi.mocked(listConversations).mockResolvedValue([conversation])
    vi.mocked(listMessages).mockResolvedValue([])

    const store = useChatStore()
    vi.mocked(streamChat).mockImplementation(async (_id, _content, handlers) => {
      handlers.onSources?.({
        snippets: [
          {
            index: 1,
            documentId: 'd1',
            title: '产品说明',
            preview: 'A1ex 支持私有知识库',
            score: 0.81,
          },
        ],
      })
      handlers.onToken?.('根据资料')
      handlers.onDone?.({ messageId: 'm2', status: 'complete', cancelled: false })
    })

    await store.loadConversations()
    await store.select('c1')
    await store.send('知识库是什么')

    expect(store.sources).toHaveLength(1)
    expect(store.sources[0]!.title).toBe('产品说明')
    expect(store.sourcesReceived).toBe(true)

    await store.select('c1')
    expect(store.sources).toHaveLength(0)
    expect(store.sourcesReceived).toBe(false)
  })

  it('知识库开着但没检索到内容时，记下来以便界面如实说明', async () => {
    vi.mocked(listConversations).mockResolvedValue([conversation])
    vi.mocked(listMessages).mockResolvedValue([])

    const store = useChatStore()
    vi.mocked(streamChat).mockImplementation(async (_id, _content, handlers) => {
      handlers.onSources?.({ snippets: [] })
      handlers.onToken?.('这个问题我不确定')
      handlers.onDone?.({ messageId: 'm2', status: 'complete', cancelled: false })
    })

    await store.loadConversations()
    await store.select('c1')
    await store.send('一个知识库里没有的问题')

    expect(store.sources).toHaveLength(0)
    expect(store.sourcesReceived).toBe(true)
  })

  it('计划模式：收到计划后确认，步骤状态更新，发送时带上 plan 标记', async () => {
    vi.mocked(listConversations).mockResolvedValue([conversation])
    vi.mocked(listMessages).mockResolvedValue([])
    vi.mocked(approvePlan).mockResolvedValue({ applied: true })

    const store = useChatStore()
    store.planMode = true
    vi.mocked(streamChat).mockImplementation(async (_id, _content, handlers) => {
      handlers.onPlanRequired?.({
        requestId: 'p1',
        goal: '整理项目笔记',
        steps: ['列出文件', '汇总内容'],
      })
      expect(store.pendingPlan?.goal).toBe('整理项目笔记')
      expect(store.planSteps).toHaveLength(2)
      await store.decidePlan(true)
      handlers.onPlanStep?.({ index: 1, title: '列出文件', status: 'done' })
      handlers.onPlanProgress?.({ done: 1, total: 2, tokens: 1200 })
      handlers.onPlanStep?.({ index: 2, title: '汇总内容', status: 'done' })
      handlers.onDone?.({ messageId: 'm2', status: 'complete', cancelled: false })
    })

    await store.loadConversations()
    await store.select('c1')
    await store.send('帮我整理项目笔记')

    expect(approvePlan).toHaveBeenCalledWith('p1', true)
    expect(store.pendingPlan).toBeNull()
    expect(store.planSteps.map((step) => step.status)).toEqual(['done', 'done'])
    expect(store.planProgress?.done).toBe(1)
    expect(store.planProgress?.tokens).toBe(1200)
    expect(streamChat).toHaveBeenCalledWith('c1', '帮我整理项目笔记', expect.anything(), true, [])
  })

  it('取消计划后标记为已取消', async () => {
    vi.mocked(listConversations).mockResolvedValue([conversation])
    vi.mocked(listMessages).mockResolvedValue([])
    vi.mocked(approvePlan).mockResolvedValue({ applied: true })

    const store = useChatStore()
    vi.mocked(streamChat).mockImplementation(async (_id, _content, handlers) => {
      handlers.onPlanRequired?.({ requestId: 'p1', goal: '目标', steps: ['一步'] })
      await store.decidePlan(false)
      handlers.onPlanRejected?.()
      handlers.onDone?.({ messageId: 'm2', status: 'complete', cancelled: false })
    })

    await store.loadConversations()
    await store.select('c1')
    await store.send('帮我做点事')

    expect(approvePlan).toHaveBeenCalledWith('p1', false)
    expect(store.planCancelled).toBe(true)
    expect(store.pendingPlan).toBeNull()
  })

  it('发现被中断的计划，续跑时调用续跑接口', async () => {
    vi.mocked(listConversations).mockResolvedValue([conversation])
    vi.mocked(listMessages).mockResolvedValue([])
    const suspended = {
      id: 'p1',
      goal: '整理项目笔记',
      status: 'suspended' as const,
      resumable: true,
      createdAt: '2026-12-01T10:00:00Z',
      steps: [],
    }
    vi.mocked(listPlans)
      .mockResolvedValueOnce([suspended])
      .mockResolvedValue([])
    vi.mocked(resumePlan).mockImplementation(async (_conversationId, _planId, handlers) => {
      handlers.onPlanStep?.({ index: 2, title: '第二步', status: 'done' })
      handlers.onDone?.({ messageId: 'm2', status: 'complete', cancelled: false })
    })

    const store = useChatStore()
    await store.loadConversations()
    await store.select('c1')

    expect(store.suspendedPlan?.id).toBe('p1')

    await store.resume()

    expect(resumePlan).toHaveBeenCalledWith('c1', 'p1', expect.anything())
    expect(store.suspendedPlan).toBeNull()
  })

  it('发消息时把图片一起传给后端，并加载历史图片', async () => {
    vi.mocked(listConversations).mockResolvedValue([conversation])
    vi.mocked(listMessages).mockResolvedValue([])
    vi.mocked(listConversationImages).mockResolvedValue({ m1: [] })
    vi.mocked(streamChat).mockImplementation(async (_id, _content, handlers) => {
      handlers.onToken?.('看到图片了')
      handlers.onDone?.({ messageId: 'm2', status: 'complete', cancelled: false })
    })

    const store = useChatStore()
    await store.loadConversations()
    await store.select('c1')
    await store.send('这是什么', [{ mimeType: 'image/png', data: 'AAAA' }])

    expect(streamChat).toHaveBeenCalledWith(
      'c1',
      '这是什么',
      expect.anything(),
      false,
      [{ mimeType: 'image/png', data: 'AAAA' }],
    )
    expect(store.messageImages).toEqual({ m1: [] })
  })
})
