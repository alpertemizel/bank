import type { TestRunResponse } from '../api/testCases'

// Bir test sonucunun rozeti. BELİRSİZ kalan sayılsa da ayrı renkte: işlemin durumu bilinmiyor, kontrol gerekiyor.
export function resultBadge(result: TestRunResponse): { className: string; label: string } {
  if (result.passed) return { className: 'badge-subtle-success', label: 'GEÇTİ' }
  if (result.ambiguous) return { className: 'badge-subtle-warning', label: 'BELİRSİZ' }
  return { className: 'badge-subtle-danger', label: 'KALDI' }
}
