import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import { fileURLToPath, URL } from 'node:url'

// https://vitejs.dev/config/
export default defineConfig({
  plugins: [react()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  server: {
    port: 5173,
    // 开发期代理到本地后端（Spring Boot :8080），联调通道见 PRD 6.4。
    // VITE_PROXY_TARGET 可临时指向另起的实例（如 8099 临时后端），默认仍为 8080
    proxy: {
      '/api': {
        target: process.env.VITE_PROXY_TARGET ?? 'http://127.0.0.1:8080',
        changeOrigin: true,
      },
    },
  },
  build: {
    outDir: 'dist',
    // 静态资源部署在 Nginx 根目录（PRD 7.2），直接用相对 '/'
    sourcemap: false,
  },
})
