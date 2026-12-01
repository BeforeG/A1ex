<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'

import {
  confirmMemory,
  deleteMemory,
  listMemories,
  rejectMemory,
  setMemoryEnabled,
  type MemoryItem,
} from '@/api/memory'

/** 记忆管理页：总开关 + 待确认 / 已确认 / 已拒绝三类列表。 */
const enabled = ref(true)
const items = ref<MemoryItem[]>([])
const loading = ref(false)
const error = ref<string | null>(null)
const activeTab = ref<'pending' | 'confirmed' | 'rejected'>('pending')

const pending = computed(() => items.value.filter((item) => item.status === 'pending'))
const confirmed = computed(() => items.value.filter((item) => item.status === 'confirmed'))
const rejected = computed(() => items.value.filter((item) => item.status === 'rejected'))

function describeError(cause: unknown): string {
  return cause instanceof Error ? cause.message : String(cause)
}

async function refresh(): Promise<void> {
  loading.value = true
  error.value = null
  try {
    const list = await listMemories()
    enabled.value = list.enabled
    items.value = list.memories
  } catch (cause) {
    error.value = describeError(cause)
  } finally {
    loading.value = false
  }
}

onMounted(refresh)

async function onToggle(value: boolean): Promise<void> {
  try {
    const result = await setMemoryEnabled(value)
    enabled.value = result.enabled
    ElMessage.success(result.enabled ? '长期记忆已开启' : '长期记忆已关闭，已有记忆保留')
  } catch (cause) {
    enabled.value = !value
    error.value = describeError(cause)
  }
}

async function onConfirm(item: MemoryItem): Promise<void> {
  try {
    await confirmMemory(item.id)
    await refresh()
    ElMessage.success('已确认，之后的回答会用上这条记忆')
  } catch (cause) {
    error.value = describeError(cause)
  }
}

async function onReject(item: MemoryItem): Promise<void> {
  try {
    await rejectMemory(item.id)
    await refresh()
    ElMessage.success('已拒绝')
  } catch (cause) {
    error.value = describeError(cause)
  }
}

async function onDelete(item: MemoryItem): Promise<void> {
  try {
    await ElMessageBox.confirm(`删除「${item.content}」？删除后画像里不再出现。`, '删除记忆', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  try {
    await deleteMemory(item.id)
    await refresh()
    ElMessage.success('已删除')
  } catch (cause) {
    error.value = describeError(cause)
  }
}

function kindLabel(kind: MemoryItem['kind']): string {
  if (kind === 'preference') {
    return '偏好'
  }
  return kind === 'fact' ? '事实' : '画像'
}
</script>

<template>
  <div class="memory">
    <div class="header">
      <span class="title">长期记忆</span>
      <div class="switch">
        <span class="switch-label">{{ enabled ? '会提取记忆并注入画像' : '已关闭，不提取也不注入' }}</span>
        <el-switch :model-value="enabled" @change="onToggle" />
      </div>
    </div>

    <el-alert v-if="error" type="error" :title="error" :closable="false" show-icon />
    <p class="hint">
      模型会从对话里提取偏好和事实，先放在「待确认」；你确认后才会进入之后的回答。含密钥、密码等敏感内容会自动丢弃。
    </p>

    <el-tabs v-model="activeTab">
      <el-tab-pane :label="`待确认（${pending.length}）`" name="pending">
        <div v-loading="loading">
          <el-empty
            v-if="pending.length === 0"
            description="没有待确认的记忆"
            :image-size="60"
          />
          <div v-for="item in pending" :key="item.id" class="row">
            <el-tag size="small" type="info">{{ kindLabel(item.kind) }}</el-tag>
            <span class="content">{{ item.content }}</span>
            <span class="actions">
              <el-button size="small" type="primary" @click="onConfirm(item)">确认</el-button>
              <el-button size="small" @click="onReject(item)">拒绝</el-button>
            </span>
          </div>
        </div>
      </el-tab-pane>

      <el-tab-pane :label="`已确认（${confirmed.length}）`" name="confirmed">
        <div v-loading="loading">
          <el-empty
            v-if="confirmed.length === 0"
            description="还没有确认过的记忆"
            :image-size="60"
          />
          <div v-for="item in confirmed" :key="item.id" class="row">
            <el-tag size="small" type="success">{{ kindLabel(item.kind) }}</el-tag>
            <span class="content">{{ item.content }}</span>
            <span class="actions">
              <el-button size="small" text type="danger" @click="onDelete(item)">删除</el-button>
            </span>
          </div>
        </div>
      </el-tab-pane>

      <el-tab-pane :label="`已拒绝（${rejected.length}）`" name="rejected">
        <div v-loading="loading">
          <el-empty
            v-if="rejected.length === 0"
            description="没有拒绝过的记忆"
            :image-size="60"
          />
          <div v-for="item in rejected" :key="item.id" class="row">
            <el-tag size="small" type="danger">{{ kindLabel(item.kind) }}</el-tag>
            <span class="content">{{ item.content }}</span>
            <span class="actions">
              <el-button size="small" text type="danger" @click="onDelete(item)">删除</el-button>
            </span>
          </div>
        </div>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<style scoped>
.memory {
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

.hint {
  margin: 0;
  color: #909399;
  font-size: 12px;
}

.row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 6px 0;
  border-bottom: 1px solid #f0f2f5;
}

.content {
  flex: 1;
}

.actions {
  display: flex;
  gap: 4px;
}
</style>
