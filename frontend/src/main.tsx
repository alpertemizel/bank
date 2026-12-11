import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { BrowserRouter } from 'react-router'
import './index.css'
import App from './App.tsx'

// BrowserRouter: tarayıcının adres çubuğunu dinler ve içindeki <Routes>'a "şu an hangi adresteyiz" bilgisini verir.
// Uygulamanın en dışına bir kez konur; Link, useParams gibi her şey onun içinde çalışır.
createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <BrowserRouter>
      <App />
    </BrowserRouter>
  </StrictMode>,
)
