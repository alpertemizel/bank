import { Link, Route, Routes } from 'react-router'
import ProjectDetailPage from './pages/ProjectDetailPage'
import ProjectsPage from './pages/ProjectsPage'

// Uygulamanın iskeleti: her sayfada görünen başlık + adrese göre değişen sayfa içeriği.
//
// <Routes> içindeki <Route>'lar "hangi adreste hangi sayfa?" tablosudur.
// Backend'deki @GetMapping("/{id}") ile aynı fikir: ":projectId" adresteki değişken parçadır.
export default function App() {
  return (
    <main>
      <h1>
        <Link to="/" className="brand">Demir TestHub</Link>
      </h1>

      <Routes>
        <Route path="/" element={<ProjectsPage />} />
        <Route path="/projects/:projectId" element={<ProjectDetailPage />} />
        {/* "*": yukarıdakilerin hiçbirine uymayan her adres. */}
        <Route path="*" element={<p>Sayfa bulunamadı. <Link to="/">Projelere dön</Link></p>} />
      </Routes>
    </main>
  )
}
