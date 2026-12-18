import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { BrowserRouter } from 'react-router'
// Yazı tipi npm paketinden geliyor (Google Fonts'tan değil): uygulama internete çıkmadan çalışsın.
import '@fontsource-variable/figtree'
import './index.css'
import App from './App.tsx'
import SessionGate from './session/SessionGate.tsx'

// BrowserRouter: tarayıcının adres çubuğunu dinler ve içindeki <Routes>'a "şu an hangi adresteyiz" bilgisini verir.
// Uygulamanın en dışına bir kez konur; Link, useParams gibi her şey onun içinde çalışır.
createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <BrowserRouter>
      {/* Giriş yapılmadan hiçbir sayfa çizilmez. */}
      <SessionGate>
        <App />
      </SessionGate>
    </BrowserRouter>
  </StrictMode>,
)
