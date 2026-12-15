import type { ProjectRef } from '../api/projects'
import type { EnvironmentMap } from '../api/scenarios'
import type { Workspace } from './useWorkspace'

type Props = {
  // Senaryonun/takımın içerdiği projeler.
  projects: ProjectRef[]
  workspace: Workspace
  value: EnvironmentMap
  onChange: (next: EnvironmentMap) => void
  idPrefix: string
}

// Her proje için seçilen ortamı, seçim yoksa projenin ilk ortamını verir. Ortamı olmayan proje varsa null:
// o senaryo/takım çalıştırılamaz.
export function resolveEnvironments(projects: ProjectRef[], workspace: Workspace, value: EnvironmentMap): EnvironmentMap | null {
  const result: EnvironmentMap = {}
  for (const project of projects) {
    const environments = workspace.environmentsByProject[project.id] ?? []
    const chosen = environments.find((env) => env.id === value[project.id]) ?? environments[0]
    if (chosen === undefined) return null
    result[project.id] = chosen.id
  }
  return result
}

// Proje başına bir ortam seçimi. Mikroservisler farklı ortamlarda olabilir: Auth DEV'de, PayHub TEST'te.
export default function EnvironmentMapPicker({ projects, workspace, value, onChange, idPrefix }: Props) {
  const resolved = resolveEnvironments(projects, workspace, value) ?? {}
  return (
    <div className="flex flex-wrap gap-4">
      {projects.map((project) => {
        const environments = workspace.environmentsByProject[project.id] ?? []
        const id = `${idPrefix}-${project.id}`
        return (
          <div key={project.id} className="form-field w-44">
            <label htmlFor={id} className="form-label">{project.name}</label>
            {environments.length === 0 ? (
              <p id={id} className="mb-0 text-sm text-danger">Ortam yok</p>
            ) : (
              <select
                id={id}
                className="form-select form-select-sm"
                value={resolved[project.id] ?? ''}
                // {...value, [k]: v}: nesneyi kopyalayıp tek anahtarı değiştirir (state'i yerinde değiştirmeyiz).
                onChange={(e) => onChange({ ...value, [project.id]: Number(e.target.value) })}
              >
                {environments.map((env) => (
                  <option key={env.id} value={env.id}>{env.name}</option>
                ))}
              </select>
            )}
          </div>
        )
      })}
    </div>
  )
}
