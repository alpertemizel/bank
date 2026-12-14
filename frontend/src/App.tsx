import { Link, Route, Routes } from 'react-router'
import Layout from './layout/Layout'
import AuditPage from './pages/AuditPage'
import DashboardPage from './pages/DashboardPage'
import ProjectDetailPage from './pages/ProjectDetailPage'
import ProjectsPage from './pages/ProjectsPage'

// <Routes> içindeki <Route>'lar "hangi adreste hangi sayfa?" tablosudur.
// Backend'deki @GetMapping("/{id}") ile aynı fikir: ":projectId" adresteki değişken parçadır.
//
// İç içe route (nested route): dıştaki <Route element={<Layout />}> her sayfayı menü + üst çubukla sarar.
// İçteki sayfalar Layout'taki <Outlet /> yerine çizilir.
export default function App() {
  return (
    <Routes>
      <Route element={<Layout />}>
        <Route path="/" element={<ProjectsPage />} />
        <Route path="/projects/:projectId" element={<ProjectDetailPage />} />
        <Route path="/audit" element={<AuditPage />} />
        <Route path="/dashboard" element={<DashboardPage />} />
        {/* "*": yukarıdakilerin hiçbirine uymayan her adres. */}
        <Route
          path="*"
          element={
            <p>
              Sayfa bulunamadı. <Link to="/" className="link link-primary">Projelere dön</Link>
            </p>
          }
        />
      </Route>
    </Routes>
  )
}
