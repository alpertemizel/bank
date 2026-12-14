type Props = {
  enabled: boolean
  // Yok sayılan alanlar, her satıra bir tane. Metin olarak tutuyoruz: diziye her tuşta çevirseydik boş satır
  // silinir, Enter'a basıp yeni satıra geçmek mümkün olmazdı. Diziye kaydederken çevrilir (ignorePathsFromText).
  ignoreText: string
  onEnabledChange: (enabled: boolean) => void
  onIgnoreTextChange: (text: string) => void
}

/** Textarea metnini backend'e gidecek listeye çevirir: satırları kırp, boşları at. */
export function ignorePathsFromText(text: string): string[] {
  return text
    .split('\n')
    .map((line) => line.trim())
    .filter((line) => line !== '')
}

// Test kaydederken regresyon ayarları: aç/kapa ve karşılaştırmada yok sayılacak alanlar.
export default function RegressionSettings({ enabled, ignoreText, onEnabledChange, onIgnoreTextChange }: Props) {
  return (
    <div>
      <h3 className="mb-2 text-sm font-semibold">Regresyon kontrolü</h3>
      <div className="form-check mb-2">
        <input
          id="regressionEnabled"
          type="checkbox"
          className="form-check-input"
          checked={enabled}
          onChange={(e) => onEnabledChange(e.target.checked)}
        />
        <label htmlFor="regressionEnabled" className="form-check-label">
          Yanıtı referans yanıtla karşılaştır
        </label>
      </div>
      <p className="mb-3 text-sm text-muted">
        Test bir ortamda ilk kez geçtiğinde yanıtı o ortamın referansı olur. Sonraki çalıştırmalarda eksik alan,
        değişen değer ya da durum kodu farkı testi düşürür; yeni eklenen alanlar yalnızca gösterilir.
      </p>
      {enabled && (
        <div className="form-field">
          <label htmlFor="regressionIgnore" className="form-label">
            Yok sayılacak alanlar (her satıra bir tane; her çalıştırmada değişen id, tarih gibi alanlar)
          </label>
          <textarea
            id="regressionIgnore"
            className="form-control font-mono text-sm"
            rows={3}
            value={ignoreText}
            onChange={(e) => onIgnoreTextChange(e.target.value)}
            placeholder={'$.id\n$.createdAt\n$.items[*].traceId'}
          />
        </div>
      )}
    </div>
  )
}
