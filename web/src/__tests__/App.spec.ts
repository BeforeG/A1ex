import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import ElementPlus from 'element-plus'

import { exitApp } from '@/api/client'
import App from '@/App.vue'

vi.mock('@/api/client', () => ({
  exitApp: vi.fn(),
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
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [{ path: '/', name: 'home', component: { template: '<div>首页</div>' } }],
  })
  await router.push('/')
  await router.isReady()
  return mount(App, { global: { plugins: [ElementPlus, createPinia(), router] } })
}

describe('App 退出应用', () => {
  beforeEach(() => {
    vi.mocked(exitApp).mockReset().mockResolvedValue({ exiting: true })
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
})
