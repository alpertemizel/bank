import { MAX_RETRIES, isSafeMethod } from '../api/testCases'

type Props = {
  method: string
  value: number
  onChange: (value: number) => void
}

// 0, 1, 2, 3: seçenek listesi MAX_RETRIES'tan üretilir; sınır değişirse burası kendiliğinden uyar.
const OPTIONS = Array.from({ length: MAX_RETRIES + 1 }, (_, i) => i)

// Test kaydederken tekrar deneme ayarı. Veriyi değiştiren metodlarda (POST, PUT, PATCH, DELETE) kapalıdır ve nedenini
// söyler: o isteklerin tekrarı işlemi iki kez yaptırabilir.
export default function RetrySettings({ method, value, onChange }: Props) {
  const safe = isSafeMethod(method)

  return (
    <div>
      <h3 className="mb-2 text-sm font-semibold">Tekrar deneme</h3>
      <div className="form-field mb-2 w-full sm:w-72">
        <label htmlFor="retryAttempts" className="form-label">Geçici hata alınırsa</label>
        <select
          id="retryAttempts"
          className="form-select"
          // Güvenli olmayan metodda 0 gösterilir; kaydederken de 0 gider (bkz. ExplorerSection).
          value={safe ? value : 0}
          onChange={(e) => onChange(Number(e.target.value))}
          disabled={!safe}
          aria-describedby="retryHelp"
        >
          {OPTIONS.map((n) => (
            <option key={n} value={n}>
              {n === 0 ? 'Tekrar deneme' : `En fazla ${n} kez tekrar dene`}
            </option>
          ))}
        </select>
      </div>
      <p id="retryHelp" className="text-sm text-muted">
        {safe
          ? 'Bağlantı hatası, zaman aşımı ya da 429, 502, 503, 504 yanıtında istek yeniden gönderilir. Aradaki ' +
            'bekleme her seferinde ikiye katlanır (1, 2, 4 sn); sunucu Retry-After ile süre verirse ona uyulur.'
          : `${method} isteği tekrar denenmez: yeniden gönderilirse işlem iki kez yapılabilir (ör. çift ödeme). ` +
            'Yanıt gelmezse sonuç BELİRSİZ olur; işlemin yapılıp yapılmadığını ayrıca kontrol etmek gerekir.'}
      </p>
    </div>
  )
}
