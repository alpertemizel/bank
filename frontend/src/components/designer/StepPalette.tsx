import { ChevronDown, ChevronRight, Plus, Search, Timer, Variable } from 'lucide-react'
import { useState, type DragEvent } from 'react'
import type { TestCase } from '../../api/testCases'
import { methodBadgeClass } from '../methodBadge'
import type { Workspace } from '../useWorkspace'
import { DRAG_TYPE, type DragItem } from './model'
import { useSession } from '../../session/useSession'

// Tasarımcının sol paneli: eklenebilecek adımlar. Mimari belgedeki "API kaydından tuvale sürükle":
// her API'nin (projenin) kayıtlı testleri ve bekleme / değişken atama adımları.
//
// Sürükle-bırak (HTML5 drag and drop): draggable öğe sürüklenmeye başlayınca (onDragStart) taşıdığı veriyi
// dataTransfer'a yazar; bırakılan yer (FlowCanvas'taki aralıklar) onDrop'ta okur. Fareyle sürükleyemeyenler için
// her satırda "+" düğmesi de var: adımı ana akışın sonuna ekler.
export default function StepPalette({ workspace, onAdd }: {
  workspace: Workspace
  onAdd: (item: DragItem) => void
}) {
  const { can } = useSession()
  // Yalnızca düzenleme yetkisi olan API'ler: başka bir API'nin testini eklemeyi backend de reddeder.
  const projects = workspace.projects.filter((p) => can('EDIT', p.id))
  const [query, setQuery] = useState('')
  // Kapalı projeler; varsayılan hepsi açık.
  const [closed, setClosed] = useState<Set<number>>(new Set())

  const q = query.trim().toLocaleLowerCase('tr')
  const matches = (tc: TestCase) =>
    q === '' || tc.name.toLocaleLowerCase('tr').includes(q) || tc.path.toLocaleLowerCase('tr').includes(q)

  function toggle(projectId: number) {
    setClosed((prev) => {
      const next = new Set(prev)
      if (next.has(projectId)) next.delete(projectId)
      else next.add(projectId)
      return next
    })
  }

  return (
    <div className="flex flex-col gap-3">
      <div>
        <h3 className="mb-2 text-sm font-semibold">Adım türleri</h3>
        <div className="flex flex-col gap-1">
          <PaletteItem item={{ kind: 'DELAY' }} onAdd={onAdd} label="Bekle" hint="Belirli bir süre bekler (en fazla 60 sn)">
            <Timer size={14} aria-hidden /> Bekle
          </PaletteItem>
          <PaletteItem item={{ kind: 'SET_VARIABLE' }} onAdd={onAdd} label="Değişken ata"
            hint="Formülle değer hesaplar: beklenenBakiye = önceki − tutar">
            <Variable size={14} aria-hidden /> Değişken ata
          </PaletteItem>
        </div>
      </div>

      <div>
        <h3 className="mb-2 text-sm font-semibold">API'ler ve testleri</h3>
        <div className="relative mb-2">
          <Search size={14} className="pointer-events-none absolute top-1/2 left-2 -translate-y-1/2 text-muted" aria-hidden />
          <input className="form-control form-control-sm ps-7" value={query} onChange={(e) => setQuery(e.target.value)}
            placeholder="Test ara" aria-label="Test ara" />
        </div>
        <div className="flex flex-col gap-2">
          {projects.map((project) => {
            const tests = (workspace.testsByProject[project.id] ?? []).filter(matches)
            if (tests.length === 0) return null
            const open = q !== '' || !closed.has(project.id)
            return (
              <div key={project.id}>
                <button type="button" className="flex w-full items-center gap-1 text-start text-sm font-semibold"
                  onClick={() => toggle(project.id)} aria-expanded={open}>
                  {open ? <ChevronDown size={14} aria-hidden /> : <ChevronRight size={14} aria-hidden />}
                  {project.name}
                  <span className="ms-auto text-xs font-normal text-muted">{tests.length}</span>
                </button>
                {open && (
                  <div className="mt-1 flex flex-col gap-1">
                    {tests.map((tc) => (
                      <PaletteItem key={tc.id} item={{ kind: 'test', testCaseId: tc.id }} onAdd={onAdd} label={tc.name}
                        hint={`${tc.method} ${tc.path}`}>
                        <span className={`badge font-mono text-[10px] ${methodBadgeClass(tc.method)}`}>{tc.method}</span>
                        <span className="truncate">{tc.name}</span>
                      </PaletteItem>
                    ))}
                  </div>
                )}
              </div>
            )
          })}
          {projects.every((p) => (workspace.testsByProject[p.id] ?? []).filter(matches).length === 0) && (
            <p className="mb-0 text-sm text-muted">
              {q === '' ? "Henüz test yok. Bir API'nin sayfasında test kaydedin." : 'Aramaya uyan test yok.'}
            </p>
          )}
        </div>
      </div>
    </div>
  )
}

function PaletteItem({ item, onAdd, label, hint, children }: {
  item: DragItem
  onAdd: (item: DragItem) => void
  label: string
  hint: string
  children: React.ReactNode
}) {
  function onDragStart(event: DragEvent) {
    event.dataTransfer.setData(DRAG_TYPE, JSON.stringify(item))
    // "copy": imleç "kopyala" işaretini gösterir; palet öğesi yerinde kalır.
    event.dataTransfer.effectAllowed = 'copy'
  }
  return (
    <div draggable onDragStart={onDragStart} title={`${hint}. Akışa sürükleyin ya da + ile sona ekleyin.`}
      className="group flex cursor-grab items-center gap-1.5 rounded-md border border-subtle bg-body px-2 py-1 text-sm hover:border-primary active:cursor-grabbing">
      {children}
      <button type="button" className="btn btn-icon btn-sm ms-auto shrink-0" onClick={() => onAdd(item)}
        aria-label={`${label}: akışın sonuna ekle`}>
        <Plus size={14} />
      </button>
    </div>
  )
}
