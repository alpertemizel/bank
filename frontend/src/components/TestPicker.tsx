import { Plus } from 'lucide-react'
import { useState } from 'react'
import type { Workspace } from './useWorkspace'
import { useSession } from '../session/useSession'

type Props = {
  workspace: Workspace
  // Seçilen testi listeye ekler.
  onAdd: (testCaseIds: number[]) => void
  // Listede zaten olan ve tekrar eklenemeyecek testler (takımda bir test bir kez olur; senaryoda boş).
  exclude?: number[]
  // "Projenin tüm testleri" düğmesi gösterilsin mi (takımlar için).
  allowAddAll?: boolean
}

// İki adımlı seçim: önce proje (mikroservis), sonra o projenin testi. Farklı projelerden test eklemek için
// proje değiştirip tekrar "Ekle"ye basmak yeterli.
export default function TestPicker({ workspace, onAdd, exclude = [], allowAddAll = false }: Props) {
  const { can } = useSession()
  // Yalnızca düzenleme yetkisi olan API'ler: başka bir API'nin testini eklemeyi backend de reddeder.
  const projectsWithTests = workspace.projects.filter((p) => can('EDIT', p.id) && (workspace.testsByProject[p.id] ?? []).length > 0)
  const [projectId, setProjectId] = useState<number | null>(null)
  const [testCaseId, setTestCaseId] = useState<number | null>(null)

  // Seçim geçersizse (henüz seçilmedi ya da listeden çıktı) ilk uygun değeri kullan.
  const project = projectsWithTests.find((p) => p.id === projectId) ?? projectsWithTests[0] ?? null
  const available = project === null
    ? []
    : (workspace.testsByProject[project.id] ?? []).filter((tc) => !exclude.includes(tc.id))
  const test = available.find((tc) => tc.id === testCaseId) ?? available[0] ?? null

  if (projectsWithTests.length === 0) {
    return <p className="mb-0 text-sm text-muted">Henüz kayıtlı test yok. Testler API sayfasındaki "Testler" sekmesinde oluşturulur.</p>
  }

  return (
    <div className="flex flex-wrap items-center gap-2">
      <select
        className="form-select form-select-sm w-auto"
        value={project?.id ?? ''}
        onChange={(e) => {
          setProjectId(Number(e.target.value))
          setTestCaseId(null)
        }}
        aria-label="API"
      >
        {projectsWithTests.map((p) => (
          <option key={p.id} value={p.id}>{p.name}</option>
        ))}
      </select>
      <select
        className="form-select form-select-sm w-auto max-w-md"
        value={test?.id ?? ''}
        onChange={(e) => setTestCaseId(Number(e.target.value))}
        aria-label="Test"
        disabled={available.length === 0}
      >
        {available.length === 0 && <option value="">Bu API'nin tüm testleri eklendi</option>}
        {available.map((tc) => (
          <option key={tc.id} value={tc.id}>{tc.method} · {tc.name}</option>
        ))}
      </select>
      <button
        type="button"
        className="btn btn-outline-neutral btn-sm inline-flex items-center gap-1"
        onClick={() => test && onAdd([test.id])}
        disabled={test === null}
      >
        <Plus size={14} /> Ekle
      </button>
      {allowAddAll && available.length > 1 && (
        <button type="button" className="btn btn-text-primary btn-sm" onClick={() => onAdd(available.map((tc) => tc.id))}>
          API'nin kalan {available.length} testini ekle
        </button>
      )}
    </div>
  )
}
