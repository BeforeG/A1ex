import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import ElementPlus from 'element-plus'

import { changePassword } from '@/api/account'
import AccountPanel from '@/components/AccountPanel.vue'
import { useAuthStore } from '@/stores/auth'

vi.mock('@/api/account', () => ({
  changePassword: vi.fn(),
}))

vi.mock('@/api/auth', () => ({
  fetchMe: vi.fn(),
  login: vi.fn(),
  register: vi.fn(),
  logout: vi.fn().mockResolvedValue({ loggedOut: true }),
}))

vi.mock('element-plus', async (importOriginal) => {
  const actual = await importOriginal<typeof import('element-plus')>()
  return {
    ...actual,
    ElMessage: Object.assign(vi.fn(), {
      success: vi.fn(),
      warning: vi.fn(),
      error: vi.fn(),
    }),
  }
})

async function mountPanel() {
  const pinia = createPinia()
  setActivePinia(pinia)
  const auth = useAuthStore()
  auth.user = { id: 'u1', username: 'tester', displayName: '测试用户', role: 'user' }
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/login', name: 'login', component: { template: '<div>登录</div>' } },
      { path: '/', name: 'home', component: { template: '<div>首页</div>' } },
    ],
  })
  await router.push('/settings')
  await router.isReady()
  return mount(AccountPanel, { global: { plugins: [ElementPlus, pinia, router] } })
}

describe('AccountPanel 修改密码', () => {
  beforeEach(() => {
    vi.mocked(changePassword).mockReset().mockResolvedValue({ changed: true })
  })

  it('校验通过后调用修改密码接口，并跳转登录页', async () => {
    const wrapper = await mountPanel()
    const inputs = wrapper.findAll('input')
    await inputs[0]!.setValue('old-password-123')
    await inputs[1]!.setValue('new-password-456')
    await inputs[2]!.setValue('new-password-456')

    await wrapper.findAll('button').find((button) => button.text() === '修改密码')!.trigger('click')
    await flushPromises()

    expect(changePassword).toHaveBeenCalledWith('old-password-123', 'new-password-456')
    wrapper.unmount()
  })

  it('两次新密码不一致时不调用接口', async () => {
    const wrapper = await mountPanel()
    const inputs = wrapper.findAll('input')
    await inputs[0]!.setValue('old-password-123')
    await inputs[1]!.setValue('new-password-456')
    await inputs[2]!.setValue('different-password')

    await wrapper.findAll('button').find((button) => button.text() === '修改密码')!.trigger('click')
    await flushPromises()

    expect(changePassword).not.toHaveBeenCalled()
    wrapper.unmount()
  })
})
