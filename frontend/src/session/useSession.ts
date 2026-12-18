import { createContext, useContext } from 'react'
import type { ProjectRole, Session, SessionUser } from '../api/auth'

// Backend'deki Permission ile aynı sıra: sonraki, öncekileri de kapsar (EDIT'i olanın RUN'ı ve VIEW'ı da var).
export type Permission = 'VIEW' | 'RUN' | 'EDIT' | 'MANAGE'

const order: Permission[] = ['VIEW', 'RUN', 'EDIT', 'MANAGE']
const highest: Record<ProjectRole, Permission> = { VIEWER: 'VIEW', EDITOR: 'EDIT', ADMIN: 'MANAGE' }

export type SessionValue = {
  user: SessionUser
  setSession: (session: Session) => void
  signOut: () => Promise<void>
}

// Context: bir değeri ara bileşenlerden tek tek prop geçirmeden alttaki her bileşene ulaştırır.
// Burada "kim giriş yaptı?" bilgisi; SessionGate doldurur, sayfalar useSession() ile okur.
export const SessionContext = createContext<SessionValue | null>(null)

// Giriş yapan kullanıcı ve yetki soruları. Bunlar yalnızca düğmeleri gizlemek içindir; asıl denetim her istekte
// backend'de yapılır. Düğmeyi tarayıcıdan geri açan biri sunucudan 403 alır.
export function useSession() {
  const session = useContext(SessionContext)
  if (session === null) throw new Error('useSession yalnızca SessionGate içinde kullanılabilir')
  const { user } = session

  function can(permission: Permission, projectId: number): boolean {
    const role = user.roles[projectId]
    return user.admin || (role !== undefined && order.indexOf(permission) <= order.indexOf(highest[role]))
  }

  return {
    ...session,
    can,
    // Birden çok API'ye dokunan şeyler (senaryo, set, zamanlama, çalıştırma) için HEPSİNDE yetki gerekir.
    canAll: (permission: Permission, projectIds: number[]) =>
      user.admin || (projectIds.length > 0 && projectIds.every((id) => can(permission, id))),
    // En az bir API'de yetkisi var mı? ("Yeni senaryo" düğmesi gibi)
    canAny: (permission: Permission) => user.admin || Object.keys(user.roles).some((id) => can(permission, Number(id))),
  }
}
