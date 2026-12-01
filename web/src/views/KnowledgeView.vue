<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'

import {
  deleteDocument,
  getImportJob,
  getKnowledgeSettings,
  importFiles,
  knowledgeStatus,
  listDocuments,
  setKnowledgeSettings,
  type ImportJob,
  type KnowledgeDocument,
  type KnowledgeStatus,
} from '@/api/knowledge'

/** 知识库页面：总开关、导入文件、导入进度、文档列表。状态都在本组件里，够用且不引入 Pinia。 */
const documents = ref<KnowledgeDocument[]>([])
const status = ref<KnowledgeStatus | null>(null)
const enabled = ref(true)
const loading = ref(false)
const importing = ref(false)
const job = ref<ImportJob | null>(null)
const error = ref<string | null>(null)
const fileInput = ref<HTMLInputElement | null>(null)
let pollTimer: number | null = null

function describeError(cause: unknown): string {
  return cause instanceof Error ? cause.message : String(cause)
}

async function refresh(): Promise<void> {
  loading.value = true
  error.value = null
  try {
    documents.value = await listDocuments()
    status.value = await knowledgeStatus()
  } catch (cause) {
    error.value = describeError(cause)
  } finally {
    loading.value = false
  }
}

async function loadSettings(): Promise<void> {
  try {
    const result = await getKnowledgeSettings()
    enabled.value = result.enabled
  } catch (cause) {
    error.value = describeError(cause)
  }
}

onMounted(async () => {
  await loadSettings()
  await refresh()
})

onUnmounted(() => {
  stopPolling()
})

async function onToggle(value: boolean): Promise<void> {
  try {
    const result = await setKnowledgeSettings(value)
    enabled.value = result.enabled
    ElMessage.success(result.enabled ? '知识库已开启' : '知识库已关闭，文档和向量都保留')
  } catch (cause) {
    enabled.value = !value
    error.value = describeError(cause)
  }
}

function pickFiles(): void {
  fileInput.value?.click()
}

async function onFiles(event: Event): Promise<void> {
  const input = event.target as HTMLInputElement
  const files = Array.from(input.files ?? [])
  input.value = ''
  if (files.length === 0) {
    return
  }
  importing.value = true
  error.value = null
  try {
    const created = await importFiles(files)
    job.value = {
      id: created.jobId,
      total: created.total,
      processed: 0,
      current: null,
      finished: false,
      results: [],
    }
    startPolling(created.jobId)
  } catch (cause) {
    importing.value = false
    error.value = describeError(cause)
  }
}

function startPolling(jobId: string): void {
  stopPolling()
  pollTimer = window.setInterval(async () => {
    try {
      const current = await getImportJob(jobId)
      job.value = current
      if (current.finished) {
        stopPolling()
        importing.value = false
        await refresh()
        const failed = current.results.filter((item) => item.outcome === 'FAILED').length
        ElMessage[failed > 0 ? 'warning' : 'success'](
          failed > 0 ? `导入结束，${failed} 个文件失败` : '导入完成',
        )
      }
    } catch (cause) {
      stopPolling()
      importing.value = false
      error.value = describeError(cause)
    }
  }, 500)
}

function stopPolling(): void {
  if (pollTimer !== null) {
    window.clearInterval(pollTimer)
    pollTimer = null
  }
}

async function onDelete(item: KnowledgeDocument): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `删除「${item.title}」？它的切块和向量会一起删除，删除后检索不到。`,
      '删除文档',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await deleteDocument(item.id)
    await refresh()
    ElMessage.success('已删除')
  } catch (cause) {
    error.value = describeError(cause)
  }
}

function outcomeLabel(outcome: string): string {
  if (outcome === 'IMPORTED') {
    return '已导入'
  }
  return outcome === 'DUPLICATE' ? '已存在' : '失败'
}

function outcomeTagType(outcome: string): 'success' | 'warning' | 'danger' | 'info' {
  if (outcome === 'IMPORTED') {
    return 'success'
  }
  return outcome === 'DUPLICATE' ? 'info' : 'danger'
}

function formatSize(bytes: number): string {
  if (bytes < 1024) {
    return `${bytes} B`
  }
  if (bytes < 1024 * 1024) {
    return `${(bytes / 1024).toFixed(1)} KB`
  }
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`
}
</script>

<template>
  <div class="knowledge">
    <div class="header">
      <span class="title">私有知识库</span>
      <div class="switch">
        <span class="switch-label">{{ enabled ? '回答前会检索知识库' : '已关闭，不检索知识库' }}</span>
        <el-switch :model-value="enabled" @change="onToggle" />
      </div>
    </div>

    <el-alert v-if="error" type="error" :title="error" :closable="false" show-icon />

    <div class="actions">
      <el-button type="primary" :loading="importing" @click="pickFiles">导入文件</el-button>
      <input
        ref="fileInput"
        class="file-input"
        type="file"
        multiple
        accept=".txt,.md,.markdown,.pdf,.docx"
        @change="onFiles"
      />
      <span class="hint">支持 txt、Markdown、PDF、Word；导入在后台执行，可以继续用其它页面。</span>
    </div>

    <el-progress
      v-if="job && !job.finished"
      :percentage="job.total === 0 ? 0 : Math.round((job.processed / job.total) * 100)"
      :status="'warning'"
    />
    <div v-if="job" class="job">
      <div class="job-current">
        {{ job.finished ? '导入结束' : `正在处理：${job.current ?? '准备中'}` }}（{{ job.processed }}/{{
          job.total
        }}）
      </div>
      <div v-for="result in job.results" :key="result.fileName" class="job-result">
        <el-tag size="small" :type="outcomeTagType(result.outcome)">
          {{ outcomeLabel(result.outcome) }}
        </el-tag>
        <span class="job-file">{{ result.fileName }}</span>
        <span class="job-message">{{ result.message }}</span>
      </div>
    </div>

    <el-descriptions v-if="status" :column="4" border size="small" class="status">
      <el-descriptions-item label="文档">{{ status.documents }}</el-descriptions-item>
      <el-descriptions-item label="切块">{{ status.chunks }}</el-descriptions-item>
      <el-descriptions-item label="已载入索引">{{ status.indexedChunks }}</el-descriptions-item>
      <el-descriptions-item label="向量维度">
        {{ status.dimension > 0 ? status.dimension : '—' }}
      </el-descriptions-item>
    </el-descriptions>
    <el-alert
      v-if="status && status.chunksWithoutEmbedding > 0"
      type="warning"
      :closable="false"
      show-icon
      :title="`有 ${status.chunksWithoutEmbedding} 个旧切块还没有向量，删除对应文档后重新导入即可补上`"
    />

    <el-table v-loading="loading" :data="documents" size="small" class="documents">
      <el-table-column prop="title" label="标题" min-width="160" />
      <el-table-column prop="format" label="格式" width="100" />
      <el-table-column prop="chunkCount" label="切块数" width="90" />
      <el-table-column label="大小" width="100">
        <template #default="{ row }">{{ formatSize(row.sizeBytes) }}</template>
      </el-table-column>
      <el-table-column prop="createdAt" label="导入时间" width="220" />
      <el-table-column width="90">
        <template #default="{ row }">
          <el-button size="small" text type="danger" @click="onDelete(row)">删除</el-button>
        </template>
      </el-table-column>
      <template #empty>
        <el-empty description="还没有文档，点「导入文件」开始" :image-size="60" />
      </template>
    </el-table>
  </div>
</template>

<style scoped>
.knowledge {
  display: flex;
  flex-direction: column;
  gap: 12px;
  background: #ffffff;
  border: 1px solid #e4e7ed;
  border-radius: 4px;
  padding: 16px;
}

.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.title {
  font-size: 16px;
  font-weight: 600;
}

.switch {
  display: flex;
  align-items: center;
  gap: 8px;
}

.switch-label {
  color: #909399;
  font-size: 13px;
}

.actions {
  display: flex;
  align-items: center;
  gap: 12px;
}

.file-input {
  display: none;
}

.hint {
  color: #909399;
  font-size: 12px;
}

.job {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 8px;
  background: #f7f8fa;
  border-radius: 4px;
}

.job-current {
  font-weight: 600;
}

.job-result {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
}

.job-file {
  font-weight: 600;
}

.job-message {
  color: #909399;
}

.status {
  margin-top: 4px;
}
</style>
