import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import ElementPlus from 'element-plus'

import { fetchSettings, testConnection } from '@/api/client'
import SettingsView from '@/views/SettingsView.vue'

vi.mock('@/api/client', () => ({
  fetchSettings: vi.fn(),
  saveModel: vi.fn(),
  saveApiKey: vi.fn(),
  clearApiKey: vi.fn(),
  testConnection: vi.fn(),
  addWorkspace: vi.fn(),
  removeWorkspace: vi.fn(),
  switchDataDirectory: vi.fn(),
  listDirectories: vi.fn(),
}))

const configured = {
  configDir: 'C:\\Users\\me\\.a1ex',
  dataDir: 'D:\\A1ex 数据',
  dataDirUnderCloudSync: false,
  baseUrl: 'https://api.deepseek.com',
  modelName: 'deepseek-flash',
  apiKeyConfigured: true,
  apiKeyMasked: 'sk-1…klmn',
  workspaces: ['D:\\工作区'],
  wizardCompleted: true,
}

function mountView() {
  return mount(SettingsView, { global: { plugins: [ElementPlus] } })
}

describe('SettingsView', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.mocked(fetchSettings).mockReset()
    vi.mocked(testConnection).mockReset()
  })

  it('显示已配置的 Key 掩码、数据目录与工作区', async () => {
    vi.mocked(fetchSettings).mockResolvedValue(configured)

    const wrapper = mountView()
    await flushPromises()

    expect(wrapper.text()).toContain('已配置')
    expect(wrapper.text()).toContain('sk-1…klmn')
    expect(wrapper.text()).toContain('D:\\A1ex 数据')
    expect(wrapper.text()).toContain('D:\\工作区')
  })

  it('测试连接失败时把错误原因显示出来', async () => {
    vi.mocked(fetchSettings).mockResolvedValue(configured)
    vi.mocked(testConnection).mockResolvedValue({
      status: 'NETWORK',
      message: '连接超时，请检查网络或代理',
      httpStatus: null,
    })

    const wrapper = mountView()
    await flushPromises()
    await wrapper.findAll('button').find((button) => button.text().includes('测试连接'))!.trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('连接超时')
  })
})
