<script setup lang="ts">
import { RouterLink, RouterView, useRoute } from 'vue-router'

const route = useRoute()

const isActive = (name: string) => route.name === name
</script>

<template>
  <el-container class="layout">
    <el-header class="layout-header">
      <span class="logo">A1ex</span>
      <span class="subtitle">本地个人智能体</span>
      <nav class="nav">
        <RouterLink :class="{ active: isActive('home') }" to="/">首页</RouterLink>
        <RouterLink :class="{ active: isActive('chat') }" to="/chat">对话</RouterLink>
        <RouterLink :class="{ active: isActive('knowledge') }" to="/knowledge">知识库</RouterLink>
        <RouterLink :class="{ active: isActive('settings') }" to="/settings">设置</RouterLink>
      </nav>
    </el-header>
    <el-main>
      <RouterView />
    </el-main>
  </el-container>
</template>

<style scoped>
.layout {
  min-height: 100vh;
}

.layout-header {
  display: flex;
  align-items: center;
  gap: 12px;
  background-color: #ffffff;
  border-bottom: 1px solid #e4e7ed;
}

.logo {
  font-size: 20px;
  font-weight: 600;
}

.subtitle {
  color: #909399;
  font-size: 13px;
}

.nav {
  display: flex;
  gap: 16px;
  margin-left: auto;
}

.nav a {
  color: #606266;
  text-decoration: none;
  font-size: 14px;
  padding: 4px 2px;
  border-bottom: 2px solid transparent;
}

.nav a.active {
  color: #409eff;
  border-bottom-color: #409eff;
}
</style>
