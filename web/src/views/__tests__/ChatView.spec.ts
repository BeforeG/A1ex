import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import ElementPlus from 'element-plus'

import {
  approvePlan,
  approveTool,
  listConversationImages,
  listConversations,
  listMessages,
  listPlans,
  resumePlan,
} from '@/api/chat'
import { fetchCapabilities } from '@/api/client'
import { useChatStore } from '@/stores/chat'
import ChatView from '@/views/ChatView.vue'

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

vi.mock('@/api/client', () => ({
  fetchCapabilities: vi.fn(),
}))

const approveMock = vi.mocked(approveTool)
const approvePlanMock = vi.mocked(approvePlan)

function mountView() {
  return mount(ChatView, {
    global: { plugins: [ElementPlus], stubs: { teleport: true } },
  })
}

describe('ChatView 工具确认弹窗', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.mocked(listConversations).mockReset()
    vi.mocked(listMessages).mockReset()
    vi.mocked(listConversations).mockResolvedValue([])
    vi.mocked(listMessages).mockResolvedValue([])
    vi.mocked(listConversationImages).mockResolvedValue({})
    vi.mocked(listPlans).mockResolvedValue([])
    vi.mocked(fetchCapabilities).mockReset().mockResolvedValue({ images: true })
    approveMock.mockReset()
    approveMock.mockResolvedValue({ applied: true })
    approvePlanMock.mockReset()
    approvePlanMock.mockResolvedValue({ applied: true })
  })

  it('显示改哪个文件、改了什么，点允许后通知后端', async () => {
    const store = useChatStore()
    store.pendingApproval = {
      requestId: 'req-1',
      tool: 'write_file',
      arguments: '{"path":"a.txt"}',
      risk: 'WRITE',
      preview: {
        summary: '覆盖文件 a.txt',
        target: 'C:\\work\\a.txt',
        detail: '-旧内容\n+新内容',
      },
    }

    const wrapper = mountView()
    await flushPromises()

    expect(wrapper.text()).toContain('需要你确认')
    expect(wrapper.text()).toContain('覆盖文件 a.txt')
    expect(wrapper.text()).toContain('C:\\work\\a.txt')
    expect(wrapper.text()).toContain('-旧内容')
    expect(wrapper.text()).toContain('+新内容')

    const allow = wrapper.findAll('button').find((button) => button.text() === '允许')
    expect(allow).toBeTruthy()
    await allow!.trigger('click')
    await flushPromises()

    expect(approveMock).toHaveBeenCalledWith('req-1', true)
    wrapper.unmount()
  })

  it('点拒绝时通知后端拒绝', async () => {
    const store = useChatStore()
    store.pendingApproval = {
      requestId: 'req-2',
      tool: 'delete_file',
      arguments: '{"path":"a.txt"}',
      risk: 'DELETE',
      preview: {
        summary: '删除文件 a.txt',
        target: 'C:\\work\\a.txt',
        detail: null,
      },
    }

    const wrapper = mountView()
    await flushPromises()

    expect(wrapper.text()).toContain('删除文件 a.txt')

    const reject = wrapper.findAll('button').find((button) => button.text() === '拒绝')
    expect(reject).toBeTruthy()
    await reject!.trigger('click')
    await flushPromises()

    expect(approveMock).toHaveBeenCalledWith('req-2', false)
    wrapper.unmount()
  })

  it('回答下方显示参考资料编号与标题', async () => {
    const store = useChatStore()
    store.streaming = true
    store.streamingContent = '根据资料，A1ex 支持私有知识库'
    store.sources = [
      {
        index: 1,
        documentId: 'd1',
        title: '产品说明',
        preview: 'A1ex 支持私有知识库',
        score: 0.81,
      },
    ]

    const wrapper = mountView()
    await flushPromises()

    expect(wrapper.text()).toContain('参考资料')
    expect(wrapper.text()).toContain('[1]')
    expect(wrapper.text()).toContain('产品说明')
    expect(wrapper.text()).toContain('A1ex 支持私有知识库')
    wrapper.unmount()
  })

  it('知识库里没有相关内容时如实说明', async () => {
    const store = useChatStore()
    store.streaming = true
    store.streamingContent = '我不太确定'
    store.sources = []
    store.sourcesReceived = true

    const wrapper = mountView()
    await flushPromises()

    expect(wrapper.text()).toContain('知识库中没有找到相关内容')
    wrapper.unmount()
  })

  it('计划模式：展示目标与步骤，点开始执行后通知后端', async () => {
    const store = useChatStore()
    store.pendingPlan = {
      requestId: 'p1',
      goal: '整理项目笔记',
      steps: ['列出文件', '汇总内容', '生成笔记'],
    }

    const wrapper = mountView()
    await flushPromises()

    expect(wrapper.text()).toContain('确认计划')
    expect(wrapper.text()).toContain('整理项目笔记')
    expect(wrapper.text()).toContain('列出文件')
    expect(wrapper.text()).toContain('汇总内容')

    const start = wrapper.findAll('button').find((button) => button.text() === '开始执行')
    expect(start).toBeTruthy()
    await start!.trigger('click')
    await flushPromises()

    expect(approvePlanMock).toHaveBeenCalledWith('p1', true)
    wrapper.unmount()
  })

  it('有中断的计划时显示提示，点继续执行调用续跑接口', async () => {
    const store = useChatStore()
    store.currentId = 'c1'
    store.suspendedPlan = {
      id: 'plan-1',
      goal: '整理项目笔记',
      status: 'suspended',
      resumable: true,
      createdAt: '2026-12-01T10:00:00Z',
      steps: [],
    }
    vi.mocked(resumePlan).mockImplementation(async (_conversationId, _planId, handlers) => {
      handlers.onDone?.({ messageId: 'm2', status: 'complete', cancelled: false })
    })

    const wrapper = mountView()
    await flushPromises()

    expect(wrapper.text()).toContain('上次的计划没有执行完')
    expect(wrapper.text()).toContain('整理项目笔记')

    const button = wrapper.findAll('button').find((item) => item.text() === '继续执行')
    expect(button).toBeTruthy()
    await button!.trigger('click')
    await flushPromises()

    expect(resumePlan).toHaveBeenCalledWith('c1', 'plan-1', expect.anything())
    wrapper.unmount()
  })

  it('计划执行时显示步骤进度', async () => {
    const store = useChatStore()
    store.streaming = true
    store.streamingContent = '正在执行'
    store.planSteps = [
      { index: 1, title: '第一步', status: 'done' },
      { index: 2, title: '第二步', status: 'running' },
      { index: 3, title: '第三步', status: 'running' },
    ]
    store.planProgress = { done: 1, total: 3, tokens: 900 }

    const wrapper = mountView()
    await flushPromises()

    expect(wrapper.text()).toContain('1/3')
    wrapper.unmount()
  })
})
