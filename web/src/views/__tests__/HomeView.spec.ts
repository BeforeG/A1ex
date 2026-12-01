import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import ElementPlus from 'element-plus'

import { fetchHealth } from '@/api/client'
import HomeView from '@/views/HomeView.vue'

vi.mock('@/api/client', () => ({
  fetchHealth: vi.fn(),
}))

const fetchHealthMock = vi.mocked(fetchHealth)

function mountView() {
  return mount(HomeView, { global: { plugins: [ElementPlus] } })
}

describe('HomeView', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    fetchHealthMock.mockReset()
  })

  it('健康检查成功后显示正常与版本号', async () => {
    fetchHealthMock.mockResolvedValue({ status: 'ok', name: 'a1ex', version: '0.0.1' })

    const wrapper = mountView()
    await flushPromises()

    expect(wrapper.text()).toContain('正常')
    expect(wrapper.text()).toContain('0.0.1')
  })

  it('健康检查失败时显示错误信息', async () => {
    fetchHealthMock.mockRejectedValue(new Error('请求 /api/health 失败（HTTP 500）'))

    const wrapper = mountView()
    await flushPromises()

    expect(wrapper.text()).toContain('无法连接')
    expect(wrapper.text()).toContain('HTTP 500')
  })
})
