import type { ProjectRef } from '../api/projects'
import type { EnvironmentMap } from '../api/scenarios'
import type { Workspace } from './useWorkspace'

type Props = {
  // Senaryonun/takımın içerdiği projeler.
  projects: ProjectRef[]
  workspace: Workspace
  // Bu satır için seçilenler (proje id → ortam id); seçilmemiş projede projenin ilk ortamı kullanılır.
  value: EnvironmentMap
  onChange: (next: EnvironmentMap) => void
}

// Senaryo ve takım listelerinde satır içi ortam seçimi: proje başına küçük bir seçim kutusu.
// Tek proje varsa kutuda yalnızca ortam adı, birden fazlaysa "Proje: ORTAM" yazar.
export default function RowEnvironmentSelect({ projects, workspace, value, onChange }: Props) {
  return (
    <div className="flex flex-col gap-1">
      {projects.map((project) => {
        const envs = workspace.environmentsByProject[project.id] ?? []
        if (envs.length === 0) {
          return <span key={project.id} className="text-sm text-danger">{project.name}: ortam yok</span>
        }
        return (
          <select
            key={project.id}
            className="form-select form-select-sm w-auto"
            aria-label={`${project.name} ortamı`}
            title={project.name}
            value={value[project.id] ?? envs[0].id}
            onChange={(e) => onChange({ ...value, [project.id]: Number(e.target.value) })}
          >
            {envs.map((env) => (
              <option key={env.id} value={env.id}>
                {projects.length > 1 ? `${project.name}: ` : ''}{env.name}
              </option>
            ))}
          </select>
        )
      })}
    </div>
  )
}
