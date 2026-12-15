import type { NameValue } from '../api/explorer'
import KeyValueEditor from './KeyValueEditor'

type Props = {
  rows: NameValue[]
  onChange: (rows: NameValue[]) => void
  // Kayıtlı halin dışarıdan istediği değişkenler (yeni kayıtta henüz bilinmez, boş liste).
  inputVariables: string[]
}

// Senaryo ve takım formlarındaki "Varsayılan değişkenler" bölümü.
export default function DefaultVariablesEditor({ rows, onChange, inputVariables }: Props) {
  return (
    <div className="mb-4">
      <span className="form-label">Varsayılan değişkenler</span>
      <p className="mb-2 text-sm text-muted">
        Çalıştırırken girilmezse bu değerler kullanılır. Token ve şifre gibi sırlar buraya yazılamaz: onları bir
        testte yanıttan çekin ya da çalıştırırken girin.
        {inputVariables.length > 0 && (
          <>
            {' '}Dışarıdan istenen değişkenler:{' '}
            {inputVariables.map((n, i) => (
              <span key={n}>{i > 0 && ', '}<code>{n}</code></span>
            ))}.
          </>
        )}
      </p>
      <KeyValueEditor rows={rows} onChange={onChange} namePlaceholder="ad" valuePlaceholder="varsayılan değer" />
    </div>
  )
}
