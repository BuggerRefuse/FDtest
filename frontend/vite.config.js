import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

const apiTarget = process.env.VITE_API_TARGET || 'http://localhost:8088'

export default defineConfig({
  plugins: [vue()],
  build: {
    outDir: '../web-backend/src/main/resources/static',
    emptyOutDir: true
  },
  server: {
    port: 5173,
    proxy: {
      '/api': {
        target: apiTarget,
        changeOrigin: true
      },
      '/algo': {
        target: apiTarget,
        changeOrigin: true
      }
    }
  },
  preview: {
    port: 4173,
    proxy: {
      '/api': {
        target: apiTarget,
        changeOrigin: true
      },
      '/algo': {
        target: apiTarget,
        changeOrigin: true
      }
    }
  }
})
