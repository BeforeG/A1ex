import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'

import {
  deleteDocument,
  getImportJob,
  getKnowledgeSettings,
  importFiles,
  knowledgeStatus,
  listDocuments,
  setKnowledgeSettings,
} from '@/api/knowledge'
import KnowledgeView from '@/views/KnowledgeView.vue'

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

vi.mock('@/api/knowledge', () => ({
  listDocuments: vi.fn(),
  knowledgeStatus: vi.fn(),
  getKnowledgeSettings: vi.fn(),
  setKnowledgeSettings: vi.fn(),
  importFiles: vi.fn(),
  getImportJob: vi.fn(),
  deleteDocument: vi.fn(),
}))

const document = {
  id: 'd1',
  title: '产品说明',
  sourcePath: 'C:\\data\\imports\\产品说明.md',
  format: 'markdown' as const,
  sizeBytes: 2048,
  sha256: 'abc',
  chunkCount: 2,
  createdAt: '2026-12-01T10:00:00Z',
}

function mountView() {
  return mount(KnowledgeView, {
    global: { plugins: [ElementPlus], stubs: { teleport: true } },
  })
}

describe('KnowledgeView 知识库页面', () => {
  beforeEach(() => {
    vi.mocked(listDocuments).mockReset().mockResolvedValue([])
    vi.mocked(knowledgeStatus)
      .mockReset()
      .mockResolvedValue({
        documents: 0,
        chunks: 0,
        indexedChunks: 0,
        chunksWithoutEmbedding: 0,
        dimension: -1,
      })
    vi.mocked(getKnowledgeSettings).mockReset().mockResolvedValue({ enabled: true })
    vi.mocked(setKnowledgeSettings).mockReset().mockResolvedValue({ enabled: false })
    vi.mocked(importFiles).mockReset()
    vi.mocked(getImportJob).mockReset()
    vi.mocked(deleteDocument).mockReset().mockResolvedValue({ deleted: true, removedChunks: 2 })
  })

  it('显示开关状态、索引统计和文档列表', async () => {
    vi.mocked(listDocuments).mockResolvedValue([document])
    vi.mocked(knowledgeStatus).mockResolvedValue({
      documents: 1,
      chunks: 2,
      indexedChunks: 2,
      chunksWithoutEmbedding: 0,
      dimension: 512,
    })

    const wrapper = mountView()
    await flushPromises()

    expect(wrapper.text()).toContain('回答前会检索知识库')
    expect(wrapper.text()).toContain('产品说明')
    expect(wrapper.text()).toContain('512')
    expect(wrapper.text()).toContain('markdown')
    wrapper.unmount()
  })

  it('关闭开关会调用后端保存', async () => {
    const wrapper = mountView()
    await flushPromises()

    const toggle = wrapper.findComponent({ name: 'ElSwitch' })
    expect(toggle.exists()).toBe(true)
    toggle.vm.$emit('change', false)
    await flushPromises()

    expect(setKnowledgeSettings).toHaveBeenCalledWith(false)
    expect(wrapper.text()).toContain('已关闭，不检索知识库')
    wrapper.unmount()
  })

  it('删除文档先确认，确认后调用接口并刷新列表', async () => {
    vi.mocked(listDocuments).mockResolvedValue([document])

    const wrapper = mountView()
    await flushPromises()

    const remove = wrapper.findAll('button').find((button) => button.text() === '删除')
    expect(remove).toBeTruthy()
    await remove!.trigger('click')
    await flushPromises()

    expect(deleteDocument).toHaveBeenCalledWith('d1')
    expect(listDocuments).toHaveBeenCalledTimes(2)
    wrapper.unmount()
  })

  it('没有文档时给出引导文案', async () => {
    const wrapper = mountView()
    await flushPromises()

    expect(wrapper.text()).toContain('还没有文档')
    wrapper.unmount()
  })
})
