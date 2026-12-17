// Formül yazarken canlı sözdizimi denetimi: backend'deki POST /api/expressions/check.
// Formül yalnızca ayrıştırılır; hesaplanmaz, kaydedilmez. Geçersiz formül de 200 döner (valid: false).
import { request } from './client'

export type FormulaCheck = {
  valid: boolean
  // "12. karakterde: eşitlik için == yazın"; geçerliyse null
  message: string | null
  // Hatanın yeri, 0'dan sayılır; geçerliyse ya da belli bir yeri yoksa null
  position: number | null
}

// signal: kullanıcı yazmaya devam edince eski istek iptal edilir (AbortController), geç gelen eski cevap
// yeni formülün uyarısını ezmesin.
export function checkFormula(formula: string, signal?: AbortSignal): Promise<FormulaCheck> {
  return request<FormulaCheck>('/api/expressions/check', {
    method: 'POST',
    body: JSON.stringify({ formula }),
    signal,
  })
}
