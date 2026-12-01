<script setup lang="ts">
import { computed, ref, watch } from 'vue'

import { listDirectories, type DirectoryEntry } from '@/api/client'

/**
 * 目录选择弹窗。
 *
 * 网页拿不到本地绝对路径，所以目录浏览由后端提供（`/api/settings/directories`），
 * 也允许在最上面的输入框里直接手填路径。
 */
const visible = defineModel<boolean>({ required: true })
const props = defineProps<{ title: string; initialPath?: string }>()
const emit = defineEmits<{ picked: [path: string] }>()

const currentPath = ref<string>('')
const entries = ref<DirectoryEntry[]>([])
const parent = ref<string | null>(null)
const manualPath = ref('')
const loading = ref(false)
const error = ref<string | null>(null)

const breadcrumb = computed(() => currentPath.value)

async function load(path?: string): Promise<void> {
  loading.value = true
  error.value = null
  try {
    const listing = await listDirectories(path)
    currentPath.value = listing.path
    entries.value = listing.directories
    parent.value = listing.parent
    manualPath.value = listing.path
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : String(cause)
  } finally {
    loading.value = false
  }
}

watch(visible, (open) => {
  if (open) {
    void load(props.initialPath)
  }
})

function enter(entry: DirectoryEntry): void {
  void load(entry.path)
}

function chooseHere(): void {
  emit('picked', currentPath.value)
  visible.value = false
}
</script>

<template>
  <el-dialog v-model="visible" :title="title" width="640px">
    <div class="picker-bar">
      <el-input v-model="manualPath" placeholder="直接填路径，例如 D:\A1ex 数据" />
      <el-button :loading="loading" @click="load(manualPath)">转到</el-button>
    </div>

    <div class="picker-current">
      <el-button v-if="parent" size="small" text @click="load(parent)">↑ 上一级</el-button>
      <span class="path">{{ breadcrumb }}</span>
    </div>

    <el-alert v-if="error" type="error" :title="error" :closable="false" />

    <el-scrollbar height="280px">
      <el-empty v-if="!loading && entries.length === 0" description="这个目录下没有子目录" />
      <ul class="dir-list">
        <li v-for="entry in entries" :key="entry.path" @click="enter(entry)">
          {{ entry.name }}
        </li>
      </ul>
    </el-scrollbar>

    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" @click="chooseHere">选这个目录</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.picker-bar {
  display: flex;
  gap: 8px;
  margin-bottom: 12px;
}

.picker-current {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
  color: #606266;
  font-size: 13px;
}

.path {
  word-break: break-all;
}

.dir-list {
  list-style: none;
  margin: 0;
  padding: 0;
}

.dir-list li {
  padding: 6px 8px;
  border-radius: 4px;
  cursor: pointer;
}

.dir-list li:hover {
  background-color: #f5f7fa;
}
</style>
