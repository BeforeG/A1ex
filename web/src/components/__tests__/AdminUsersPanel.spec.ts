import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import ElementPlus from 'element-plus'

import { listUsers, setUserEnabled } from '@/api/admin'
import AdminUsersPanel from '@/components/AdminUsersPanel.vue'

vi.mock('@/api/admin', () => ({
  listUsers: vi.fn(),
  setUserEnabled: vi.fn(),
  resetUserPassword: vi.fn(),
}))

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
    ElMessage: Object.assign(vi.fn(), { success: vi.fn(), warning: vi.fn(), error: vi.fn() }),
  }
})

const userA = {
  id: 'u1',
  username: 'alice',
  displayName: 'Alice',
  role: 'admin' as const,
  enabled: true,
  createdAt: '2026-01-01T00:00:00Z',
  lastLoginAt: null,
}

const userB = {
  id: 'u2',
  username: 'bob',
  displayName: 'Bob',
  role: 'user' as const,
  enabled: true,
  createdAt: '2026-01-02T00:00:00Z',
  lastLoginAt: null,
}

async function mountPanel() {
  const pinia = createPinia()
  setActivePinia(pinia)
  return mount(AdminUsersPanel, { global: { plugins: [ElementPlus, pinia] } })
}

describe('AdminUsersPanel 用户管理', () => {
  beforeEach(() => {
    vi.mocked(listUsers).mockReset().mockResolvedValue([userA, userB])
    vi.mocked(setUserEnabled)
      .mockReset()
      .mockResolvedValue({ ...userB, enabled: false })
  })

  it('加载并展示用户列表与角色', async () => {
    const wrapper = await mountPanel()
    await flushPromises()

    expect(listUsers).toHaveBeenCalledTimes(1)
    expect(wrapper.text()).toContain('alice')
    expect(wrapper.text()).toContain('bob')
    expect(wrapper.text()).toContain('管理员')
    expect(wrapper.text()).toContain('用户')
    wrapper.unmount()
  })

  it('切换开关时调用启用/停用接口', async () => {
    const wrapper = await mountPanel()
    await flushPromises()

    const switches = wrapper.findAll('input[type="checkbox"]')
    expect(switches.length).toBe(2)
    await switches[1]!.setValue(false)
    await flushPromises()

    expect(setUserEnabled).toHaveBeenCalledWith('u2', false)
    wrapper.unmount()
  })
})
