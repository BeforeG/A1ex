# A1ex 前端

这是 Vue 3 + TypeScript + Vite 工程，构建产物由 Maven 打进 `agent-app` 的 jar。

**先读 [docs/FRONTEND.md](../docs/FRONTEND.md)**：目录说明、请求链路、怎么改一处文字、与 Java 概念的对照。

常用命令：

```bash
npm install       # 首次安装依赖
npm run dev       # 开发服务器 http://127.0.0.1:5173（/api 转发到 8080）
npm run build     # 生产构建，产物在 dist/
npm run lint      # ESLint
npm run test:unit # Vitest
npm run type-check
```
