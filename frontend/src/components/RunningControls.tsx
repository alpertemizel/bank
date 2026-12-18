import { Loader2, Square } from 'lucide-react'

// Satırda süren çalıştırma (Faz 6a): "Çalışıyor… 3/7 adım" ve "İptal" düğmesi.
// İptal hemen durdurmaz: sürmekte olan istek biter, kalan adımlar çalıştırılmaz. Bu yüzden basıldıktan sonra düğme
// "İptal ediliyor…" olarak kapanır ve çalıştırma kendisi bitene kadar öyle kalır.
export default function RunningControls({ text, cancelRequested, onCancel }: {
  text: string
  cancelRequested: boolean
  onCancel: () => void
}) {
  return (
    // Alt alta (metin üstte, düğme altta): satırdaki Düzenle/Sil düğmeleriyle yan yana dar ekranda taşmasın.
    <span className="inline-flex flex-col items-end align-middle">
      {/* role="status": ekran okuyucu metin değişince (3/7 → 4/7) okur. */}
      <span className="inline-flex items-center gap-1.5 text-sm text-primary" role="status">
        <Loader2 size={14} className="animate-spin" aria-hidden /> {text}
      </span>
      <button
        type="button"
        className="btn btn-text-danger btn-sm inline-flex items-center gap-1"
        onClick={onCancel}
        disabled={cancelRequested}
        title="Sürmekte olan istek biter, kalan adımlar çalıştırılmaz; temizlik adımları yine çalışır"
      >
        <Square size={12} aria-hidden /> İptal
      </button>
    </span>
  )
}
