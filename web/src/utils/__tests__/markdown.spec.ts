import { describe, expect, it } from 'vitest'

import { renderMarkdown } from '@/utils/markdown'

describe('renderMarkdown', () => {
  it('渲染普通 Markdown', () => {
    const html = renderMarkdown('# 标题\n\n**加粗** 与 `代码`')

    expect(html).toContain('<h1>标题</h1>')
    expect(html).toContain('<strong>加粗</strong>')
    expect(html).toContain('<code>代码</code>')
  })

  it('去掉脚本标签与事件处理器（XSS 过滤）', () => {
    const html = renderMarkdown('<script>alert(1)</script>\n\n<img src=x onerror="alert(1)">')

    // html:false 会把标签转义成纯文本，所以不会有可执行的标签
    expect(html).not.toContain('<script')
    expect(html).not.toContain('<img')
    expect(html).toContain('&lt;script')
    expect(html.toLowerCase()).not.toContain('href="javascript:')
  })

  it('不允许 iframe 与表单', () => {
    const html = renderMarkdown('<iframe src="https://evil.example"></iframe><form><input></form>')

    expect(html).not.toContain('<iframe')
    expect(html).not.toContain('<form')
    expect(html).not.toContain('<input')
  })

  it('代码块带高亮标记', () => {
    const html = renderMarkdown('```java\nint a = 1;\n```')

    expect(html).toContain('class="hljs"')
  })

  it('空内容返回空串', () => {
    expect(renderMarkdown(null)).toBe('')
    expect(renderMarkdown('')).toBe('')
  })
})
