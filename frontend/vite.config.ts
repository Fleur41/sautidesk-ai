import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

export default defineConfig({
  plugins: [react(), tailwindcss()],
  // The backend's security policy refuses fonts written into the stylesheet, so keep them as files.
  build: { assetsInlineLimit: 0 },
  server: { port: 5173, strictPort: true },
  test: { environment: 'jsdom', env: { VITE_API_URL: 'http://api.test' } },
})
