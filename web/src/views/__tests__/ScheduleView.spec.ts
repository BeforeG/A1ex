import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'

import { createTask, deleteTask, listRuns, listTasks, runTask } from '@/api/schedule'
import ScheduleView from '@/views/ScheduleView.vue'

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

vi.mock('@/api/schedule', () => ({
  listTasks: vi.fn(),
  createTask: vi.fn(),
  deleteTask: vi.fn(),
  runTask: vi.fn(),
  listRuns: vi.fn(),
}))

const task = {
  id: 't1',
  name: '每日待办',
  prompt: '总结今天的待办',
  schedule: '0 0 9 * * *',
  timezone: 'Asia/Shanghai',
  enabled: true,
  oneTime: false,
  nextRunAt: '2026-12-06T01:00:00Z',
  createdAt: '2026-12-05T10:00:00Z',
}

function mountView() {
  return mount(ScheduleView, { global: { plugins: [ElementPlus], stubs: { teleport: true } } })
}

describe('ScheduleView 定时任务页', () => {
  beforeEach(() => {
    vi.mocked(listTasks).mockReset().mockResolvedValue([task])
    vi.mocked(createTask).mockReset().mockResolvedValue(task)
    vi.mocked(deleteTask).mockReset().mockResolvedValue({ deleted: true })
    vi.mocked(runTask).mockReset().mockResolvedValue({
      id: 'r1',
      taskId: 't1',
      startedAt: '2026-12-05T10:00:00Z',
      finishedAt: '2026-12-05T10:00:01Z',
      status: 'done',
      summary: '今天的待办',
    })
    vi.mocked(listRuns).mockReset().mockResolvedValue([])
  })

  it('显示任务、调度和下次执行时间', async () => {
    const wrapper = mountView()
    await flushPromises()

    expect(wrapper.text()).toContain('每日待办')
    expect(wrapper.text()).toContain('0 0 9 * * *')
    expect(wrapper.text()).toContain('2026-12-06T01:00:00Z')
    expect(wrapper.text()).toContain('启用')
    wrapper.unmount()
  })

  it('填表后新建任务', async () => {
    const wrapper = mountView()
    await flushPromises()

    const inputs = wrapper.findAll('input')
    await inputs[0]!.setValue('周报提醒')
    await wrapper.find('textarea').setValue('总结本周工作')

    const create = wrapper.findAll('button').find((button) => button.text() === '新建任务')
    expect(create).toBeTruthy()
    await create!.trigger('click')
    await flushPromises()

    expect(createTask).toHaveBeenCalledWith(
      expect.objectContaining({ name: '周报提醒', prompt: '总结本周工作' }),
    )
    wrapper.unmount()
  })

  it('立即执行会调用接口并刷新', async () => {
    const wrapper = mountView()
    await flushPromises()

    const run = wrapper.findAll('button').find((button) => button.text() === '立即执行')
    expect(run).toBeTruthy()
    await run!.trigger('click')
    await flushPromises()

    expect(runTask).toHaveBeenCalledWith('t1')
    expect(listTasks).toHaveBeenCalledTimes(2)
    wrapper.unmount()
  })
})
