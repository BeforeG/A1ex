<script setup lang="ts">
import type { SourceSnippet } from '@/api/chat'

/** 回答下方展示用到的知识库资料：编号、标题、正文开头。 */
defineProps<{ snippets: SourceSnippet[] }>()
</script>

<template>
  <div class="sources">
    <div class="sources-title">参考资料</div>
    <div v-for="snippet in snippets" :key="snippet.index" class="source">
      <span class="source-index">[{{ snippet.index }}]</span>
      <span class="source-title">{{ snippet.title }}</span>
      <span class="source-preview">{{ snippet.preview }}</span>
    </div>
  </div>
</template>

<style scoped>
.sources {
  margin-top: 8px;
  padding: 8px 10px;
  background: #f7f8fa;
  border: 1px solid #e4e7ed;
  border-radius: 4px;
  font-size: 12px;
  color: #606266;
}

.sources-title {
  margin-bottom: 4px;
  font-weight: 600;
  color: #909399;
}

.source {
  display: flex;
  gap: 6px;
  padding: 2px 0;
  line-height: 1.5;
}

.source-index {
  color: #409eff;
  flex: none;
}

.source-title {
  font-weight: 600;
  flex: none;
  max-width: 40%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.source-preview {
  color: #909399;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>
