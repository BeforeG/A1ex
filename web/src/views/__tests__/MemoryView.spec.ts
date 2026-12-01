import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'

import {
  confirmMemory,
  deleteMemory,
  listMemories,
  rejectMemory,
  setMemoryEnabled,
} from '@/api/memory'
import MemoryView from '@/views/MemoryView.vue'

vi.mock('element-plus', async (importOriginal) => {
  const actual = await importOriginal<typeof import('element-plus')>()
  return {
    ...actual,
    ElMessage: Object.assign(vi.fn(), {
      success: vi.fn(),
      warning: vi.fn(),
      error: vi.fn(),
    }),
    ElMessageBox: {
      confirm: vi.fn().mockResolvedValue('confirm'),
    },
  }
})

vi.mock('@/api/memory', () => ({
  listMemories: vi.fn(),
  confirmMemory: vi.fn(),
  rejectMemory: vi.fn(),
  deleteMemory: vi.fn(),
  setMemoryEnabled: vi.fn(),
}))

const pendingItem = {
  id: 'm1',
  kind: 'preference' as const,
  content: '用户喜欢简洁的回答',
  status: 'pending' as const,
  createdAt: '2026-12-01T10:00:00Z',
  confirmedAt: null,
}

const confirmedItem = {
  id: 'm2',
  kind: 'fact' as const,
  content: '用户在做 Java 项目',
  status: 'confirmed' as const,
  createdAt: '2026-12-01T09:00:00Z',
  confirmedAt: '2026-12-01T09:30:00Z',
}

function mountView() {
  return mount(MemoryView, { global: { plugins: [ElementPlus], stubs: { teleport: true } } })
}

describe('MemoryView 记忆管理页', () => {
  beforeEach(() => {
    vi.mocked(listMemories)
      .mockReset()
      .mockResolvedValue({ enabled: true, memories: [pendingItem, confirmedItem] })
    vi.mocked(confirmMemory).mockReset().mockResolvedValue({ updated: true })
    vi.mocked(rejectMemory).mockReset().mockResolvedValue({ updated: true })
    vi.mocked(deleteMemory).mockReset().mockResolvedValue({ deleted: true })
    vi.mocked(setMemoryEnabled).mockReset().mockResolvedValue({ enabled: false })
  })

  it('显示开关状态、待确认与已确认数量', async () => {
    const wrapper = mountView()
    await flushPromises()

    expect(wrapper.text()).toContain('会提取记忆并注入画像')
    expect(wrapper.text()).toContain('待确认（1）')
    expect(wrapper.text()).toContain('已确认（1）')
    expect(wrapper.text()).toContain('用户喜欢简洁的回答')
    wrapper.unmount()
  })

  it('点确认会调用接口并刷新', async () => {
    const wrapper = mountView()
    await flushPromises()

    const confirm = wrapper.findAll('button').find((button) => button.text() === '确认')
    expect(confirm).toBeTruthy()
    await confirm!.trigger('click')
    await flushPromises()

    expect(confirmMemory).toHaveBeenCalledWith('m1')
    expect(listMemories).toHaveBeenCalledTimes(2)
    wrapper.unmount()
  })

  it('点拒绝会调用接口', async () => {
    const wrapper = mountView()
    await flushPromises()

    const reject = wrapper.findAll('button').find((button) => button.text() === '拒绝')
    expect(reject).toBeTruthy()
    await reject!.trigger('click')
    await flushPromises()

    expect(rejectMemory).toHaveBeenCalledWith('m1')
    wrapper.unmount()
  })

  it('关闭开关会调用后端保存', async () => {
    const wrapper = mountView()
    await flushPromises()

    const toggle = wrapper.findComponent({ name: 'ElSwitch' })
    toggle.vm.$emit('change', false)
    await flushPromises()

    expect(setMemoryEnabled).toHaveBeenCalledWith(false)
    expect(wrapper.text()).toContain('已关闭，不提取也不注入')
    wrapper.unmount()
  })

  it('已确认记忆可以删除，删除前先确认', async () => {
    const wrapper = mountView()
    await flushPromises()

    const confirmedTab = wrapper
      .findAll('.el-tabs__item')
      .find((tab) => tab.text().includes('已确认'))
    expect(confirmedTab).toBeTruthy()
    await confirmedTab!.trigger('click')
    await flushPromises()

    const remove = wrapper.findAll('button').find((button) => button.text() === '删除')
    expect(remove).toBeTruthy()
    await remove!.trigger('click')
    await flushPromises()

    expect(deleteMemory).toHaveBeenCalledWith('m2')
    wrapper.unmount()
  })
})
