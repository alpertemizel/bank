// Tüm API dosyalarının (projects.ts, environments.ts, ...) ortak kullandığı istek fonksiyonu.
// Her dosyada fetch + hata işleme kodunu tekrar yazmamak için burada bir kez tanımlı.

// Backend hata durumunda ProblemDetail döner: {"status":409,"detail":"Bu isimde bir proje zaten var: ..."}.
// Bu sınıf o "detail" mesajını taşır; ekran doğrudan kullanıcıya gösterebilir.
export class ApiError extends Error {
  readonly status: number

  constructor(status: number, message: string) {
    super(message)
    this.status = status
  }
}

// async/await: fetch sonucu hemen gelmez (ağ isteği). "await", sonuç gelene kadar bekler;
// "async" fonksiyon da sonucu bir Promise (ileride gelecek değer) olarak döner.
export async function request<T>(path: string, init?: RequestInit): Promise<T> {
  // Dosya yüklemede gövde FormData olur. O durumda Content-Type'ı tarayıcı kendisi yazar
  // ("multipart/form-data; boundary=..."); biz elle "application/json" yazarsak istek bozulur.
  const isFormData = init?.body instanceof FormData
  const response = await fetch(path, {
    ...init,
    headers: isFormData ? init?.headers : { 'Content-Type': 'application/json', ...init?.headers },
  })

  if (!response.ok) {
    // Hata gövdesi her zaman JSON olmayabilir (ör. backend kapalıysa proxy 502 döner).
    const problem = await response.json().catch(() => null)
    throw new ApiError(response.status, problem?.detail ?? `İstek başarısız oldu (HTTP ${response.status})`)
  }

  // 204 No Content (silme) yanıtında gövde yoktur.
  if (response.status === 204) {
    return undefined as T
  }
  return response.json() as Promise<T>
}

/** Yakalanan herhangi bir hatayı kullanıcıya gösterilecek metne çevirir. */
export function errorMessage(e: unknown): string {
  if (e instanceof ApiError) return e.message
  return 'Sunucuya ulaşılamadı. Backend çalışıyor mu?'
}
