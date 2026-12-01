<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'

import { useChatStore } from '@/stores/chat'
import { renderMarkdown } from '@/utils/markdown'

const chat = useChatStore()
const draft = ref('')

const canSend = computed(() => draft.value.trim().length > 0 && !chat.streaming)

onMounted(async () => {
  await chat.loadConversations()
  if (chat.conversations.length > 0) {
    await chat.select(chat.conversations[0]!.id)
  }
})

watch(
  () => chat.error,
  () => undefined,
)

async function onSend(): Promise<void> {
  if (!canSend.value) {
    return
  }
  const content = draft.value
  draft.value = ''
  await chat.send(content)
}

async function onNew(): Promise<void> {
  await chat.create()
}

async function onDelete(id: string): Promise<void> {
  await chat.remove(id)
}

/** 只展示用户与助手消息，工具结果不直接显示。 */
const visibleMessages = computed(() =>
  chat.messages.filter((message) => message.role === 'USER' || message.role === 'ASSISTANT'),
)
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
          <el-tag v-if="message.status === 'partial'" size="small" type="warning">已中断</el-tag>
        </div>

        <div v-if="chat.streaming" class="message assistant">
          <div class="role">A1ex</div>
          <el-collapse v-if="chat.streamingThinking" class="thinking">
            <el-collapse-item title="思考过程" name="streaming">
              <pre class="thinking-text">{{ chat.streamingThinking }}</pre>
            </el-collapse-item>
          </el-collapse>
          <div class="markdown" v-html="renderMarkdown(chat.streamingContent)"></div>
          <el-tag v-if="chat.stopped" size="small" type="warning">已停止</el-tag>
        </div>
      </el-scrollbar>

      <div class="composer">
        <el-input
          v-model="draft"
          type="textarea"
          :rows="3"
          resize="none"
          placeholder="说点什么…（Enter 发送，Shift+Enter 换行）"
          @keydown.enter.exact.prevent="onSend"
        />
        <div class="composer-actions">
          <el-button v-if="chat.streaming" type="warning" @click="chat.stop()">停止生成</el-button>
          <el-button type="primary" :disabled="!canSend" @click="onSend">发送</el-button>
        </div>
      </div>
    </section>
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
  justify-content: flex-end;
  gap: 8px;
}
</style>
