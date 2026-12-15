import { useCallback, useEffect, useState } from 'react'
import { errorMessage } from '../api/client'
import { listEnvironments, type Environment } from '../api/environments'
import { listProjects, type Project } from '../api/projects'
import { listTestCases, type TestCase } from '../api/testCases'

// Senaryo, takım ve zamanlama ekranları birden çok projeyle çalışır: adım eklerken "hangi projenin hangi
// testi", çalıştırırken "her proje hangi ortamda" sorulur. Bu hook tüm projeleri, testlerini ve ortamlarını
// bir kerede yükler.
//
// Hook: "use" ile başlayan, içinde useState/useEffect kullanan sıradan bir fonksiyon. Aynı yükleme kodunu
// üç sayfada tekrar yazmak yerine her sayfa useWorkspace() çağırır.
export type Workspace = {
  projects: Project[]
  // Proje id'si → o projenin testleri / ortamları. Record: Java'daki Map<Long, List<...>> gibi.
  testsByProject: Record<number, TestCase[]>
  environmentsByProject: Record<number, Environment[]>
  loading: boolean
  error: string | null
}

export function useWorkspace(): Workspace & { reload: () => void } {
  const [state, setState] = useState<Workspace>({
    projects: [],
    testsByProject: {},
    environmentsByProject: {},
    loading: true,
    error: null,
  })
  const [reloadCount, setReloadCount] = useState(0)

  useEffect(() => {
    let ignore = false
    async function load() {
      try {
        const projects = await listProjects()
        // Her proje için testleri ve ortamları aynı anda iste. Bir bankada proje (mikroservis) sayısı
        // onlarla ölçülür; hepsini baştan yüklemek ekranı basit tutar.
        const perProject = await Promise.all(
          projects.map((p) => Promise.all([listTestCases(p.id), listEnvironments(p.id)])),
        )
        if (ignore) return
        setState({
          projects,
          testsByProject: Object.fromEntries(projects.map((p, i) => [p.id, perProject[i][0]])),
          environmentsByProject: Object.fromEntries(projects.map((p, i) => [p.id, perProject[i][1]])),
          loading: false,
          error: null,
        })
      } catch (e) {
        if (!ignore) setState((prev) => ({ ...prev, loading: false, error: errorMessage(e) }))
      }
    }
    void load()
    return () => {
      ignore = true
    }
  }, [reloadCount])

  // useCallback: her çizimde yeni bir fonksiyon üretmesin (bağımlı efektler boşuna tekrar çalışmasın).
  const reload = useCallback(() => setReloadCount((c) => c + 1), [])
  return { ...state, reload }
}
