import MarkdownIt from 'markdown-it'
import hljs from 'highlight.js'
import DOMPurify from 'dompurify'

/**
 * Markdown 渲染 + XSS 过滤。
 *
 * 模型输出是不可信内容，一律先渲染成 HTML 再交给 DOMPurify 清洗；清洗后只保留安全的标签与属性，
 * 脚本、事件处理器、iframe 之类都会被去掉。
 */
type MarkdownItInstance = InstanceType<typeof MarkdownIt>

const markdown: MarkdownItInstance = new MarkdownIt({
  html: false, // 不允许模型输出里夹带原始 HTML
  linkify: true,
  breaks: true,
  highlight(code: string, language: string): string {
    if (language && hljs.getLanguage(language)) {
      try {
        return `<pre class="hljs"><code>${hljs.highlight(code, { language }).value}</code></pre>`
      } catch {
        // 落到下面的纯文本高亮
      }
    }
    return `<pre class="hljs"><code>${markdown.utils.escapeHtml(code)}</code></pre>`
  },
})

const ALLOWED_TAGS = [
  'p', 'br', 'strong', 'em', 'del', 'blockquote', 'ul', 'ol', 'li', 'code', 'pre',
  'span', 'h1', 'h2', 'h3', 'h4', 'h5', 'h6', 'a', 'table', 'thead', 'tbody', 'tr', 'th', 'td', 'hr',
]

/** 把 Markdown 渲染成安全的 HTML。 */
export function renderMarkdown(source: string | null | undefined): string {
  const text = source ?? ''
  const html = markdown.render(text)
  return DOMPurify.sanitize(html, {
    ALLOWED_TAGS,
    ALLOWED_ATTR: ['href', 'title', 'target', 'rel', 'class'],
    FORBID_TAGS: ['script', 'style', 'iframe', 'object', 'embed', 'form', 'input'],
  })
}
