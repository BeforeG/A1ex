import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import ElementPlus from 'element-plus'

import { login } from '@/api/auth'
import LoginView from '@/views/LoginView.vue'

vi.mock('@/api/auth', () => ({
  fetchMe: vi.fn(),
  login: vi.fn(),
  register: vi.fn(),
  logout: vi.fn(),
}))

vi.mock('element-plus', async (importOriginal) => {
  const actual = await importOriginal<typeof import('element-plus')>()
  return {
    ...actual,
    ElMessage: Object.assign(vi.fn(), { success: vi.fn(), error: vi.fn() }),
  }
})

async function mountView() {
  const pinia = createPinia()
  setActivePinia(pinia)
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/login', name: 'login', component: LoginView },
      { path: '/', name: 'home', component: { template: '<div>首页</div>' } },
    ],
  })
  await router.push('/login')
  await router.isReady()
  return mount(LoginView, { global: { plugins: [ElementPlus, pinia, router] } })
}

describe('LoginView 登录页', () => {
  beforeEach(() => {
    vi.mocked(login).mockReset()
  })

  it('填写用户名密码后调用登录接口并跳转首页', async () => {
    vi.mocked(login).mockResolvedValue({
      user: { id: 'u1', username: 'tester', displayName: '测试用户', role: 'user' },
      firstAdmin: false,
    })

    const wrapper = await mountView()
    await flushPromises()

    const inputs = wrapper.findAll('input')
    await inputs[0]!.setValue('tester')
    await inputs[1]!.setValue('password-12345')

    const submit = wrapper.findAll('button').find((button) => button.text() === '登录')
    expect(submit).toBeTruthy()
    await submit!.trigger('click')
    await flushPromises()

    expect(login).toHaveBeenCalledWith('tester', 'password-12345')
    wrapper.unmount()
  })

  it('登录失败时显示错误信息', async () => {
    vi.mocked(login).mockRejectedValue(new Error('用户名或密码不正确'))

    const wrapper = await mountView()
    await flushPromises()

    const inputs = wrapper.findAll('input')
    await inputs[0]!.setValue('tester')
    await inputs[1]!.setValue('wrong-password')

    await wrapper.findAll('button').find((button) => button.text() === '登录')!.trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('用户名或密码不正确')
    wrapper.unmount()
  })
})
