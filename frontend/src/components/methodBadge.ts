// HTTP method'a göre rozet rengi: endpoint listesi ve API Explorer ortak kullanır.
//
// Sınıf adlarını burada TAM yazıyoruz ("badge-subtle-" + renk gibi parça parça birleştirmiyoruz):
// Tailwind kodu düz metin olarak tarar ve yalnızca tam geçen sınıfları üretir.
const methodColors: Record<string, string> = {
  GET: 'badge-subtle-success',
  POST: 'badge-subtle-primary',
  PUT: 'badge-subtle-warning',
  PATCH: 'badge-subtle-info',
  DELETE: 'badge-subtle-danger',
}

export function methodBadgeClass(method: string): string {
  return methodColors[method] ?? 'badge-subtle-neutral'
}
