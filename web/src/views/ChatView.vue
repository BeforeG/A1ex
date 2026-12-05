<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'

import type { ApprovalPayload, ChatImageInput } from '@/api/chat'
import { fetchCapabilities } from '@/api/client'
import SourceList from '@/components/SourceList.vue'
import { useChatStore } from '@/stores/chat'
import { renderMarkdown } from '@/utils/markdown'

const chat = useChatStore()
const draft = ref('')

/** 待发送的图片：带上本地预览地址，发出去之后清空。 */
interface PendingImage extends ChatImageInput {
  previewUrl: string
}

const pendingImages = ref<PendingImage[]>([])
const supportsImages = ref(true)
const imageInput = ref<HTMLInputElement | null>(null)
const MAX_IMAGES = 4
const MAX_BYTES = 4 * 1024 * 1024
const ALLOWED_IMAGE_TYPES = ['image/png', 'image/jpeg', 'image/webp']

const canSend = computed(
  () => (draft.value.trim().length > 0 || pendingImages.value.length > 0) && !chat.streaming,
)

const approval = computed(() => chat.pendingApproval)
const approvalVisible = computed(() => chat.pendingApproval !== null)
const planVisible = computed(() => chat.pendingPlan !== null)
const diffLines = computed(() => {
  const detail = chat.pendingApproval?.preview?.detail ?? ''
  return detail ? detail.split('\n') : []
})

onMounted(async () => {
  try {
    supportsImages.value = (await fetchCapabilities()).images
  } catch {
    supportsImages.value = false
  }
  await chat.loadConversations()
  if (chat.conversations.length > 0) {
    await chat.select(chat.conversations[0]!.id)
  }
})

watch(
  () => chat.error,
  () => undefined,
)

/** 把 File 读成 base64，再放进待发送列表。 */
function addImageFile(file: File): void {
  if (!supportsImages.value) {
    return
  }
  if (pendingImages.value.length >= MAX_IMAGES) {
    chat.error = `一条消息最多附 ${MAX_IMAGES} 张图片`
    return
  }
  if (!ALLOWED_IMAGE_TYPES.includes(file.type)) {
    chat.error = '只支持 PNG / JPEG / WebP 图片'
    return
  }
  if (file.size > MAX_BYTES) {
    chat.error = '单张图片不能超过 4 MB'
    return
  }
  const reader = new FileReader()
  reader.onload = () => {
    const result = String(reader.result ?? '')
    const data = result.substring(result.indexOf(',') + 1)
    pendingImages.value = [
      ...pendingImages.value,
      { mimeType: file.type, data, previewUrl: result },
    ]
  }
  reader.readAsDataURL(file)
}

function onPickImages(event: Event): void {
  const input = event.target as HTMLInputElement
  for (const file of Array.from(input.files ?? [])) {
    addImageFile(file)
  }
  input.value = ''
}

function onPaste(event: ClipboardEvent): void {
  const items = event.clipboardData?.items ?? []
  for (const item of Array.from(items)) {
    if (item.type.startsWith('image/')) {
      const file = item.getAsFile()
      if (file) {
        event.preventDefault()
        addImageFile(file)
      }
    }
  }
}

function removeImage(index: number): void {
  pendingImages.value = pendingImages.value.filter((_, position) => position !== index)
}

async function onSend(): Promise<void> {
  if (!canSend.value) {
    return
  }
  const content = draft.value
  const images = pendingImages.value.map((image) => ({
    mimeType: image.mimeType,
    data: image.data,
  }))
  draft.value = ''
  pendingImages.value = []
  await chat.send(content, images)
}

async function onNew(): Promise<void> {
  await chat.create()
}

async function onDelete(id: string): Promise<void> {
  await chat.remove(id)
}

async function onDecide(approved: boolean): Promise<void> {
  await chat.approve(approved)
}

async function onDecidePlan(approved: boolean): Promise<void> {
  await chat.decidePlan(approved)
}

function planStepLabel(status: string): string {
  switch (status) {
    case 'done':
      return '已完成'
    case 'failed':
      return '失败'
    default:
      return '执行中'
  }
}

function planStepTagType(status: string): 'success' | 'warning' | 'danger' | 'info' {
  if (status === 'done') {
    return 'success'
  }
  return status === 'failed' ? 'danger' : 'info'
}

function riskLabel(risk: ApprovalPayload['risk']): string {
  if (risk === 'DELETE') {
    return '删除文件'
  }
  return risk === 'WRITE' ? '写入文件（会改动内容）' : '只读'
}

function stepLabel(status: string): string {
  switch (status) {
    case 'waiting':
      return '等待确认'
    case 'done':
      return '已完成'
    case 'error':
      return '失败'
    case 'rejected':
      return '已拒绝'
    default:
      return '执行中'
  }
}

function stepTagType(status: string): 'success' | 'warning' | 'danger' | 'info' {
  switch (status) {
    case 'done':
      return 'success'
    case 'waiting':
      return 'warning'
    case 'error':
    case 'rejected':
      return 'danger'
    default:
      return 'info'
  }
}

function diffClass(line: string): string {
  if (line.startsWith('+')) {
    return 'diff-add'
  }
  if (line.startsWith('-')) {
    return 'diff-remove'
  }
  return 'diff-context'
}

/** 只展示用户与助手消息，工具结果不直接显示。 */
const visibleMessages = computed(() =>
  chat.messages.filter((message) => message.role === 'USER' || message.role === 'ASSISTANT'),
)

/** 最后一条助手消息：来源引用挂在这条消息下面，历史消息重新加载后仍能看到。 */
const lastAssistantId = computed(() => {
  for (let index = visibleMessages.value.length - 1; index >= 0; index--) {
    if (visibleMessages.value[index]!.role === 'ASSISTANT') {
      return visibleMessages.value[index]!.id
    }
  }
  return null
})

/** 计划执行进度百分比，没有进度数据时为 0。 */
const planPercentage = computed(() => {
  const progress = chat.planProgress
  if (!progress || progress.total === 0) {
    return 0
  }
  return Math.round((progress.done / progress.total) * 100)
})
</script>

<template>
  <div class="chat">
    <aside class="sidebar">
      <el-button class="new-button" type="primary" @click="onNew">新建对话</el-button>
      <el-scrollbar class="list">
        <div
          v-for="conversation in chat.conversations"
          :key="conversation.id"
          class="conversation"
          :class="{ active: conversation.id === chat.currentId }"
          @click="chat.select(conversation.id)"
        >
          <span class="title">{{ conversation.title }}</span>
          <el-button size="small" text type="danger" @click.stop="onDelete(conversation.id)">
            删除
          </el-button>
        </div>
        <el-empty v-if="chat.conversations.length === 0" description="还没有对话" :image-size="60" />
      </el-scrollbar>
    </aside>

    <section class="main">
      <el-alert v-if="chat.error" type="error" :title="chat.error" :closable="false" show-icon />
      <el-alert
        v-if="chat.suspendedPlan"
        class="resume-banner"
        type="warning"
        :closable="false"
        show-icon
      >
        <div class="resume-row">
          <span>上次的计划没有执行完：{{ chat.suspendedPlan.goal }}</span>
          <el-button size="small" type="primary" :loading="chat.streaming" @click="chat.resume()">
            继续执行
          </el-button>
        </div>
      </el-alert>

      <el-scrollbar ref="scroller" class="messages">
        <div v-for="message in visibleMessages" :key="message.id" class="message" :class="message.role">
          <div class="role">{{ message.role === 'USER' ? '我' : 'A1ex' }}</div>
          <el-collapse v-if="message.thinking" class="thinking">
            <el-collapse-item title="思考过程" :name="message.id">
              <pre class="thinking-text">{{ message.thinking }}</pre>
            </el-collapse-item>
          </el-collapse>
          <!-- 渲染前已经过 DOMPurify 清洗（见 utils/markdown.ts） -->
          <div class="markdown" v-html="renderMarkdown(message.content)"></div>
          <div v-if="chat.messageImages[message.id]" class="message-images">
            <img
              v-for="image in chat.messageImages[message.id]"
              :key="image.id"
              :src="`/api/message-images/${image.id}`"
              alt="消息图片"
            />
          </div>
          <SourceList
            v-if="
              message.role === 'ASSISTANT' &&
              message.id === lastAssistantId &&
              chat.sources.length > 0
            "
            :snippets="chat.sources"
          />
          <div
            v-else-if="
              message.role === 'ASSISTANT' &&
              message.id === lastAssistantId &&
              chat.sourcesReceived
            "
            class="knowledge-empty"
          >
            知识库中没有找到相关内容
          </div>
          <el-tag v-if="message.status === 'partial'" size="small" type="warning">已中断</el-tag>
        </div>

        <div v-if="chat.streaming" class="message assistant">
          <div class="role">A1ex</div>
          <div v-if="chat.planSteps.length > 0" class="tool-steps">
            <div v-for="step in chat.planSteps" :key="step.index" class="tool-step">
              <div class="tool-head">
                <el-tag size="small" :type="planStepTagType(step.status)">
                  {{ planStepLabel(step.status) }}
                </el-tag>
                <span class="tool-name">第 {{ step.index }} 步</span>
                <span class="tool-args">{{ step.title }}</span>
              </div>
            </div>
          </div>
          <el-progress
            v-if="chat.planProgress"
            class="plan-progress"
            :percentage="planPercentage"
            :format="() => `${chat.planProgress!.done}/${chat.planProgress!.total}`"
          />
          <div v-if="chat.toolSteps.length > 0" class="tool-steps">
            <div v-for="step in chat.toolSteps" :key="step.id" class="tool-step">
              <div class="tool-head">
                <el-tag size="small" :type="stepTagType(step.status)">
                  {{ stepLabel(step.status) }}
                </el-tag>
                <span class="tool-name">{{ step.name }}</span>
                <span class="tool-args">{{ step.arguments }}</span>
              </div>
              <pre v-if="step.result" class="tool-result">{{ step.result }}</pre>
            </div>
          </div>
          <el-collapse v-if="chat.streamingThinking" class="thinking">
            <el-collapse-item title="思考过程" name="streaming">
              <pre class="thinking-text">{{ chat.streamingThinking }}</pre>
            </el-collapse-item>
          </el-collapse>
          <SourceList v-if="chat.sources.length > 0" :snippets="chat.sources" />
          <div v-else-if="chat.sourcesReceived" class="knowledge-empty">
            知识库中没有找到相关内容
          </div>
          <div class="markdown" v-html="renderMarkdown(chat.streamingContent)"></div>
          <el-tag v-if="chat.stopped" size="small" type="warning">已停止</el-tag>
        </div>
      </el-scrollbar>

      <div class="composer">
        <div v-if="pendingImages.length > 0" class="pending-images">
          <div v-for="(image, index) in pendingImages" :key="index" class="pending-image">
            <img :src="image.previewUrl" alt="待发送图片" />
            <el-button size="small" text type="danger" @click="removeImage(index)">移除</el-button>
          </div>
        </div>
        <el-input
          v-model="draft"
          type="textarea"
          :rows="3"
          resize="none"
          placeholder="说点什么…（Enter 发送，Shift+Enter 换行，可粘贴图片）"
          @keydown.enter.exact.prevent="onSend"
          @paste="onPaste"
        />
        <div class="composer-actions">
          <el-button
            size="small"
            :disabled="!supportsImages || chat.streaming"
            :title="supportsImages ? '添加图片' : '当前模型不支持图片输入'"
            @click="imageInput?.click()"
          >
            图片
          </el-button>
          <input
            ref="imageInput"
            class="image-input"
            type="file"
            accept="image/png,image/jpeg,image/webp"
            multiple
            @change="onPickImages"
          />
          <el-checkbox v-model="chat.planMode" :disabled="chat.streaming">计划模式</el-checkbox>
          <el-button v-if="chat.streaming" type="warning" @click="chat.stop()">停止生成</el-button>
          <el-button type="primary" :disabled="!canSend" @click="onSend">发送</el-button>
        </div>
      </div>
    </section>

    <el-dialog
      :model-value="planVisible"
      title="确认计划"
      width="640px"
      :close-on-click-modal="false"
      :close-on-press-escape="false"
      :show-close="false"
    >
      <template v-if="chat.pendingPlan">
        <p class="approval-summary">目标：{{ chat.pendingPlan.goal }}</p>
        <ol class="plan-steps">
          <li v-for="(step, index) in chat.pendingPlan.steps" :key="index">{{ step }}</li>
        </ol>
        <p class="plan-hint">确认后会按顺序逐步执行，过程中可以随时停止。</p>
      </template>
      <template #footer>
        <el-button @click="onDecidePlan(false)">取消</el-button>
        <el-button type="primary" @click="onDecidePlan(true)">开始执行</el-button>
      </template>
    </el-dialog>

    <el-dialog
      :model-value="approvalVisible"
      title="需要你确认"
      width="640px"
      :close-on-click-modal="false"
      :close-on-press-escape="false"
      :show-close="false"
    >
      <template v-if="approval">
        <p class="approval-summary">
          {{ approval.preview?.summary ?? `模型想调用工具：${approval.tool}` }}
        </p>
        <el-descriptions :column="1" border>
          <el-descriptions-item label="工具">{{ approval.tool }}</el-descriptions-item>
          <el-descriptions-item v-if="approval.preview?.target" label="目标文件">
            {{ approval.preview.target }}
          </el-descriptions-item>
          <el-descriptions-item label="操作类型">
            {{ riskLabel(approval.risk) }}
          </el-descriptions-item>
        </el-descriptions>
        <div v-if="diffLines.length > 0" class="diff">
          <div v-for="(line, index) in diffLines" :key="index" :class="diffClass(line)">
            {{ line || ' ' }}
          </div>
        </div>
        <p v-else-if="approval.preview?.detail" class="diff-fallback">
          {{ approval.preview.detail }}
        </p>
      </template>
      <template #footer>
        <el-button @click="onDecide(false)">拒绝</el-button>
        <el-button type="primary" @click="onDecide(true)">允许</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.chat {
  display: flex;
  gap: 16px;
  height: calc(100vh - 120px);
}

.sidebar {
  width: 220px;
  display: flex;
  flex-direction: column;
  gap: 8px;
  background: #ffffff;
  border: 1px solid #e4e7ed;
  border-radius: 4px;
  padding: 8px;
}

.new-button {
  width: 100%;
}

.list {
  flex: 1;
}

.conversation {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 4px;
  padding: 6px 8px;
  border-radius: 4px;
  cursor: pointer;
}

.conversation:hover {
  background: #f5f7fa;
}

.conversation.active {
  background: #ecf5ff;
}

.title {
  font-size: 13px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.main {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.messages {
  flex: 1;
  background: #ffffff;
  border: 1px solid #e4e7ed;
  border-radius: 4px;
  padding: 12px;
}

.message {
  margin-bottom: 16px;
}

.role {
  font-size: 12px;
  color: #909399;
  margin-bottom: 4px;
}

.message.user .markdown {
  background: #ecf5ff;
  border-radius: 4px;
  padding: 8px;
}

.thinking {
  margin-bottom: 6px;
}

.plan-steps {
  margin: 8px 0;
  padding-left: 20px;
  line-height: 1.8;
}

.plan-hint {
  margin: 8px 0 0;
  color: #909399;
  font-size: 12px;
}

.resume-row {
  display: flex;
  align-items: center;
  gap: 12px;
}

.plan-progress {
  margin-bottom: 8px;
}

.knowledge-empty {
  margin-top: 6px;
  font-size: 12px;
  color: #909399;
}

.thinking-text {
  white-space: pre-wrap;
  font-size: 12px;
  color: #606266;
  margin: 0;
}

.markdown :deep(pre.hljs) {
  background: #f6f8fa;
  padding: 8px;
  border-radius: 4px;
  overflow-x: auto;
}

.composer {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.composer-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 8px;
}

.composer-actions .el-checkbox {
  margin-right: auto;
}

.tool-steps {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-bottom: 8px;
}

.tool-step {
  border: 1px solid #e4e7ed;
  border-radius: 4px;
  padding: 6px 8px;
  background: #fafafa;
}

.tool-head {
  display: flex;
  align-items: center;
  gap: 8px;
}

.tool-name {
  font-family: monospace;
  font-size: 12px;
  color: #303133;
}

.tool-args {
  font-size: 12px;
  color: #909399;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.tool-result {
  margin: 6px 0 0;
  max-height: 160px;
  overflow: auto;
  white-space: pre-wrap;
  font-size: 12px;
  color: #606266;
  background: #ffffff;
  border-radius: 4px;
  padding: 6px;
}

.approval-summary {
  margin: 0 0 12px;
  font-size: 14px;
  color: #303133;
}

.diff {
  margin-top: 12px;
  max-height: 320px;
  overflow: auto;
  font-family: monospace;
  font-size: 12px;
  line-height: 1.5;
  background: #f6f8fa;
  border: 1px solid #e4e7ed;
  border-radius: 4px;
  padding: 8px;
  white-space: pre-wrap;
}

.diff-add {
  background: #e6ffec;
  color: #1a7f37;
}

.diff-remove {
  background: #ffebe9;
  color: #cf222e;
}

.diff-context {
  color: #606266;
}

.diff-fallback {
  margin-top: 12px;
  color: #909399;
  font-size: 13px;
}
</style>
