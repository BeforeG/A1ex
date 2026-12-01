import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import ElementPlus from 'element-plus'

import { fetchHealth, fetchSettings } from '@/api/client'
import HomeView from '@/views/HomeView.vue'

vi.mock('@/api/client', () => ({
  fetchHealth: vi.fn(),
  fetchSettings: vi.fn(),
}))

const fetchHealthMock = vi.mocked(fetchHealth)
const fetchSettingsMock = vi.mocked(fetchSettings)

function configuredSettings(apiKeyConfigured: boolean) {
  return {
    configDir: 'C:\\Users\\me\\.a1ex',
    dataDir: 'D:\\A1ex 数据',
    dataDirUnderCloudSync: false,
    baseUrl: 'https://api.deepseek.com',
    modelName: 'deepseek-flash',
    apiKeyConfigured,
    apiKeyMasked: apiKeyConfigured ? 'sk-1…klmn' : null,
    workspaces: [],
    wizardCompleted: apiKeyConfigured,
  }
}

function mountView() {
  return mount(HomeView, { global: { plugins: [ElementPlus], stubs: { RouterLink: true } } })
}

describe('HomeView', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    fetchHealthMock.mockReset()
    fetchSettingsMock.mockReset()
  })

  it('健康检查成功后显示正常与版本号', async () => {
    fetchHealthMock.mockResolvedValue({ status: 'ok', name: 'a1ex', version: '0.0.1' })
    fetchSettingsMock.mockResolvedValue(configuredSettings(true))

    const wrapper = mountView()
    await flushPromises()

    expect(wrapper.text()).toContain('正常')
    expect(wrapper.text()).toContain('0.0.1')
    expect(wrapper.text()).toContain('D:\\A1ex 数据')
  })

  it('健康检查失败时显示错误信息', async () => {
    fetchHealthMock.mockRejectedValue(new Error('请求 /api/health 失败（HTTP 500）'))
    fetchSettingsMock.mockResolvedValue(configuredSettings(true))

    const wrapper = mountView()
    await flushPromises()

    expect(wrapper.text()).toContain('无法连接')
    expect(wrapper.text()).toContain('HTTP 500')
  })

  it('没有配置 Key 时提示去设置页', async () => {
    fetchHealthMock.mockResolvedValue({ status: 'ok', name: 'a1ex', version: '0.0.1' })
    fetchSettingsMock.mockResolvedValue(configuredSettings(false))

    const wrapper = mountView()
    await flushPromises()

    expect(wrapper.text()).toContain('还没有配置 API Key')
  })
})
