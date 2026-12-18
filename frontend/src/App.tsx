import { Link, Route, Routes } from 'react-router'
import Layout from './layout/Layout'
import AccountPage from './pages/AccountPage'
import AuditPage from './pages/AuditPage'
import DashboardPage from './pages/DashboardPage'
import DatasetsPage from './pages/DatasetsPage'
import ProjectDetailPage from './pages/ProjectDetailPage'
import ProjectsPage from './pages/ProjectsPage'
import RunHistoryPage from './pages/RunHistoryPage'
import ScenarioDesignerPage from './pages/ScenarioDesignerPage'
import ScenariosPage from './pages/ScenariosPage'
import SchedulesPage from './pages/SchedulesPage'
import TestSuitesPage from './pages/TestSuitesPage'
import UsersPage from './pages/UsersPage'

// <Routes> içindeki <Route>'lar "hangi adreste hangi sayfa?" tablosudur.
// Backend'deki @GetMapping("/{id}") ile aynı fikir: ":projectId" adresteki değişken parçadır.
// ":tab?" sondaki "?" yüzünden isteğe bağlı: /projects/3 ve /projects/3/explorer aynı sayfayı açar.
//
// İç içe route (nested route): dıştaki <Route element={<Layout />}> her sayfayı menü + üst çubukla sarar.
// İçteki sayfalar Layout'taki <Outlet /> yerine çizilir.
export default function App() {
  return (
    <Routes>
      <Route element={<Layout />}>
        <Route path="/" element={<ProjectsPage />} />
        <Route path="/projects/:projectId/:tab?" element={<ProjectDetailPage />} />
        {/* Test senaryoları menüsü: projeden bağımsız, birden çok projeyi birleştiren ekranlar. */}
        <Route path="/scenarios" element={<ScenariosPage />} />
        {/* Senaryo tasarımcısı: /scenarios/yeni (yeni senaryo) ve /scenarios/12 (düzenleme). */}
        <Route path="/scenarios/:scenarioId" element={<ScenarioDesignerPage />} />
        <Route path="/datasets" element={<DatasetsPage />} />
        <Route path="/test-suites" element={<TestSuitesPage />} />
        <Route path="/schedules" element={<SchedulesPage />} />
        <Route path="/runs" element={<RunHistoryPage />} />
        <Route path="/audit" element={<AuditPage />} />
        <Route path="/users" element={<UsersPage />} />
        <Route path="/account" element={<AccountPage />} />
        <Route path="/dashboard" element={<DashboardPage />} />
        {/* "*": yukarıdakilerin hiçbirine uymayan her adres. */}
        <Route
          path="*"
          element={
            <p>
              Sayfa bulunamadı. <Link to="/" className="link link-primary">API'lere dön</Link>
            </p>
          }
        />
      </Route>
    </Routes>
  )
}
