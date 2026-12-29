import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import tailwindcss from '@tailwindcss/vite'

export default defineConfig({
  plugins: [vue(), tailwindcss()],
  server: {
    port: 5173,
    proxy: {
      // AI 服务（FastAPI，默认 8000）：/api/ai/* 直接分流，对应 Nginx 的 /api/ai/ 分流规则
      '/api/ai': {
        target: 'http://127.0.0.1:8000',
        changeOrigin: true
      },
      // 后端 kymath 默认端口（可用 SERVER_PORT 覆盖）
      '/api': {
        target: 'http://127.0.0.1:8081',
        changeOrigin: true
      },
      // AI 服务导出的笔记文件（/files/notes/*）
      '/files': {
        target: 'http://127.0.0.1:8000',
        changeOrigin: true
      }
    }
  }
})
