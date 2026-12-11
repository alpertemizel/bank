import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// https://vite.dev/config/
export default defineConfig({
  // tailwindcss(): src altındaki dosyalarda geçen sınıf adlarını (ör. "flex gap-4") tarar ve
  // yalnızca kullanılanların CSS'ini üretir. Bu yüzden derlenen CSS küçük kalır.
  plugins: [react(), tailwindcss()],
  server: {
    port: 5173,
    // Proxy: tarayıcı /api/... isteğini Vite'a (5173) gönderir, Vite onu Spring Boot'a (8080) iletir.
    // Tarayıcı açısından istek aynı adrese gittiği için CORS ayarı gerekmez.
    // BACKEND_URL ortam değişkeni verilirse oraya yönlendirir (ör. ikinci bir backend 8081'de çalışırken).
    proxy: {
      '/api': process.env.BACKEND_URL ?? 'http://localhost:8080',
    },
  },
})
