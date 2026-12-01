import { afterEach, describe, expect, it, vi } from 'vitest'

import { streamChat, type SourcesPayload } from '@/api/chat'

/** 把 SSE 文本按块喂给 fetch 的假响应，验证客户端能正确分发事件。 */
function mockStream(chunks: string[]) {
  const encoder = new TextEncoder()
  const encoded = chunks.map((chunk) => encoder.encode(chunk))
  let index = 0
  const reader = {
    read: async () =>
      index < encoded.length
        ? { done: false, value: encoded[index++] }
        : { done: true, value: undefined },
  }
  const fetchMock = vi.fn().mockResolvedValue({ ok: true, body: { getReader: () => reader } })
  vi.stubGlobal('fetch', fetchMock)
  return fetchMock
}

describe('streamChat', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('sources 事件交给 onSources，token 照常拼接', async () => {
    mockStream([
      'event: sources\ndata: {"snippets":[{"index":1,"documentId":"d1","title":"产品说明","preview":"A1ex 支持私有知识库","score":0.81}]}\n\n',
      'event: token\ndata: {"text":"根据资料"}\n\n',
      'event: done\ndata: {"messageId":"m1","status":"complete","cancelled":false}\n\n',
    ])
    let sources: SourcesPayload | null = null
    let content = ''
    let done = false

    await streamChat('c1', '知识库是什么', {
      onSources: (payload) => {
        sources = payload
      },
      onToken: (text) => {
        content += text
      },
      onDone: () => {
        done = true
      },
    })

    expect(content).toBe('根据资料')
    expect(done).toBe(true)
    expect(sources!.snippets).toHaveLength(1)
    expect(sources!.snippets[0]).toMatchObject({
      index: 1,
      documentId: 'd1',
      title: '产品说明',
      preview: 'A1ex 支持私有知识库',
      score: 0.81,
    })
  })

  it('没有 sources 事件时不会调用 onSources', async () => {
    mockStream(['event: token\ndata: {"text":"你好"}\n\n'])
    const onSources = vi.fn()

    await streamChat('c1', '你好', { onSources })

    expect(onSources).not.toHaveBeenCalled()
  })
})
