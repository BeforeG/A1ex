import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import ElementPlus from 'element-plus'

import { fetchMe, logout } from '@/api/auth'
import { exitApp } from '@/api/client'
import { listNotifications, markAllRead, markRead } from '@/api/notification'
import { useAuthStore } from '@/stores/auth'
import App from '@/App.vue'

vi.mock('@/api/client', () => ({
  exitApp: vi.fn(),
}))

vi.mock('@/api/auth', () => ({
  fetchMe: vi.fn(),
  logout: vi.fn(),
}))

vi.mock('@/api/notification', () => ({
  listNotifications: vi.fn(),
  markRead: vi.fn(),
  markAllRead: vi.fn(),
}))

vi.mock('element-plus', async (importOriginal) => {
  const actual = await importOriginal<typeof import('element-plus')>()
  return {
    ...actual,
    ElMessage: Object.assign(vi.fn(), { success: vi.fn(), error: vi.fn() }),
    ElMessageBox: { confirm: vi.fn().mockResolvedValue('confirm') },
  }
})

async function mountApp() {
  const pinia = createPinia()
  setActivePinia(pinia)
  await useAuthStore().loadMe()
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [{ path: '/', name: 'home', component: { template: '<div>首页</div>' } }],
  })
  await router.push('/')
  await router.isReady()
  return mount(App, { global: { plugins: [ElementPlus, pinia, router] } })
}

describe('App 退出应用', () => {
  beforeEach(() => {
    vi.mocked(exitApp).mockReset().mockResolvedValue({ exiting: true })
    vi.mocked(fetchMe).mockReset().mockResolvedValue({
      id: 'u1',
      username: 'tester',
      displayName: '测试用户',
      role: 'user',
    })
    vi.mocked(logout).mockReset().mockResolvedValue({ loggedOut: true })
    vi.mocked(listNotifications).mockReset().mockResolvedValue({
      unread: 0,
      notifications: [],
    })
    vi.mocked(markRead).mockReset().mockResolvedValue({ updated: true })
    vi.mocked(markAllRead).mockReset().mockResolvedValue({ updated: 1 })
  })

  it('点「退出应用」先确认再通知后端', async () => {
    const wrapper = await mountApp()

    const button = wrapper.findAll('button').find((item) => item.text() === '退出应用')
    expect(button).toBeTruthy()
    await button!.trigger('click')
    await flushPromises()

    expect(exitApp).toHaveBeenCalledTimes(1)
    wrapper.unmount()
  })

  it('显示当前用户，点「退出登录」清会话', async () => {
    const wrapper = await mountApp()
    await flushPromises()

    expect(wrapper.text()).toContain('测试用户')

    const button = wrapper.findAll('button').find((item) => item.text() === '退出登录')
    expect(button).toBeTruthy()
    await button!.trigger('click')
    await flushPromises()

    expect(logout).toHaveBeenCalledTimes(1)
    wrapper.unmount()
  })

  it('有未读通知时显示角标，点开后可以全部已读', async () => {
    vi.mocked(listNotifications).mockResolvedValue({
      unread: 1,
      notifications: [
        {
          id: 'n1',
          kind: 'scheduled_write_suspended',
          title: '定时任务有写操作被挂起',
          body: '工具 write_file 未执行',
          read: false,
          createdAt: '2026-12-05T10:00:00Z',
        },
      ],
    })

    const wrapper = await mountApp()
    await flushPromises()

    const bell = wrapper.findAll('button').find((item) => item.text() === '通知')
    expect(bell).toBeTruthy()
    await bell!.trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('定时任务有写操作被挂起')
    expect(wrapper.text()).toContain('工具 write_file 未执行')

    const readAll = wrapper.findAll('button').find((item) => item.text() === '全部已读')
    expect(readAll).toBeTruthy()
    await readAll!.trigger('click')
    await flushPromises()

    expect(markAllRead).toHaveBeenCalledTimes(1)
    wrapper.unmount()
  })
})
