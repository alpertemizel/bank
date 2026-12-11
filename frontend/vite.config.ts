import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// https://vite.dev/config/
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    // Proxy: tarayıcı /api/... isteğini Vite'a (5173) gönderir, Vite onu Spring Boot'a (8080) iletir.
    // Tarayıcı açısından istek aynı adrese gittiği için CORS ayarı gerekmez.
    proxy: {
      '/api': 'http://localhost:8080',
    },
  },
})
