import { fileURLToPath, URL } from 'node:url'

import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

// 构建产物交给 Spring Boot 的 static 目录；开发时把 /api 转发到本地后端。
export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  server: {
    port: 5173,
    proxy: {
      // /auth 也要转发：本地访问控制会先要求用启动令牌换会话 Cookie
      '/api': {
        target: 'http://127.0.0.1:8080',
        changeOrigin: true,
      },
      '/auth': {
        target: 'http://127.0.0.1:8080',
        changeOrigin: true,
      },
    },
  },
  build: {
    // Element Plus 整包引入，单个 chunk 超过 500 kB 属正常；本地应用不做按需拆包
    chunkSizeWarningLimit: 1500,
  },
})
