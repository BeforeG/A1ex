/**
 * 知识库接口的客户端：文档列表、导入进度、删除、状态、总开关。
 *
 * 上传用 FormData，不需要自己设 Content-Type（浏览器会带 boundary）。
 */

/** 一篇已导入的文档，对应后端 DocumentRepository.DocumentInfo。 */
export interface KnowledgeDocument {
  id: string
  title: string
  sourcePath: string
  format: 'txt' | 'markdown' | 'pdf' | 'docx'
  sizeBytes: number
  sha256: string
  chunkCount: number
  createdAt: string
}

/** 单个文件的导入结果。 */
export interface ImportFileResult {
  fileName: string
  outcome: 'IMPORTED' | 'DUPLICATE' | 'FAILED'
  message: string
  documentId: string | null
  chunkCount: number
}

/** 一次导入任务的进度。 */
export interface ImportJob {
  id: string
  total: number
  processed: number
  current: string | null
  finished: boolean
  results: ImportFileResult[]
}

/** 知识库状态，用来验收「启动载入」。 */
export interface KnowledgeStatus {
  documents: number
  chunks: number
  indexedChunks: number
  chunksWithoutEmbedding: number
  dimension: number
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const response = await fetch(path, {
    headers: {
      Accept: 'application/json',
      ...(init?.body && !(init.body instanceof FormData)
        ? { 'Content-Type': 'application/json' }
        : {}),
    },
    ...init,
  })
  if (!response.ok) {
    let message = `请求失败（HTTP ${response.status}）`
    try {
      const body = (await response.json()) as { message?: string }
      if (body.message) {
        message = body.message
      }
    } catch {
      // 非 JSON 响应
    }
    throw new Error(message)
  }
  return (await response.json()) as T
}

export function listDocuments(): Promise<KnowledgeDocument[]> {
  return request<KnowledgeDocument[]>('/api/knowledge/documents')
}

/** 一次上传多个文件，后端立刻返回任务 id，结果靠轮询进度拿。 */
export function importFiles(files: File[]): Promise<{ jobId: string; total: number }> {
  const form = new FormData()
  for (const file of files) {
    form.append('files', file)
  }
  return request<{ jobId: string; total: number }>('/api/knowledge/import', {
    method: 'POST',
    body: form,
  })
}

export function getImportJob(jobId: string): Promise<ImportJob> {
  return request<ImportJob>(`/api/knowledge/import/${encodeURIComponent(jobId)}`)
}

export function deleteDocument(id: string): Promise<{ deleted: boolean; removedChunks: number }> {
  return request<{ deleted: boolean; removedChunks: number }>(
    `/api/knowledge/documents/${encodeURIComponent(id)}`,
    { method: 'DELETE' },
  )
}

export function knowledgeStatus(): Promise<KnowledgeStatus> {
  return request<KnowledgeStatus>('/api/knowledge/status')
}

export function getKnowledgeSettings(): Promise<{ enabled: boolean }> {
  return request<{ enabled: boolean }>('/api/knowledge/settings')
}

export function setKnowledgeSettings(enabled: boolean): Promise<{ enabled: boolean }> {
  return request<{ enabled: boolean }>('/api/knowledge/settings', {
    method: 'PUT',
    body: JSON.stringify({ enabled }),
  })
}
