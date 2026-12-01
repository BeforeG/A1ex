<script setup lang="ts"></script>

<template>
  <el-container class="layout">
    <el-header class="layout-header">
      <span class="logo">A1ex</span>
      <span class="subtitle">本地个人智能体</span>
    </el-header>
    <el-main>
      <router-view />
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
</style>
