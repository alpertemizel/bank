// Test düzenleyicisinin altındaki "Değişkenler" rehberi: {{...}} ile neler yazılabilir.
// <details>/<summary>: tarayıcının kendi aç-kapa öğesi; state ya da JavaScript gerekmez.
const SCOPES: [string, string][] = [
  ['{{musteriNo}}', 'Çalıştırırken girilen, varsayılan ya da önceki adımın yanıttan çektiği değer'],
  ['{{data.amount}}', 'Senaryoya bağlı veri setinin o anki satırı'],
  ['{{env.currency}}', 'Seçilen ortamın değişkeni (Ortamlar → Değişkenler); DEV\'de bir değer, TEST\'te başka'],
  ['{{secret.testPassword}}', 'Ortamın gizli değişkeni: şifreli saklanır, sonuçlarda **** görünür'],
  ['{{steps.login.accessToken}}', 'Senaryoda "login" anahtarlı adımın yanıttan çektiği değer'],
  ['{{steps.login.httpStatus}}', 'Senaryoda "login" adımının yanıt durum kodu (her test adımında otomatik)'],
  ['{{run.id}}  {{run.iteration}}  {{run.startedAt}}', 'Çalıştırmanın numarası, veri setinde kaçıncı satır, başlangıç anı'],
  ['{{fn.uuid()}}  {{fn.timestamp()}}  {{fn.isoTimestamp()}}', 'Yeni UUID, epoch milisaniye, ISO tarih-saat'],
  ['{{fn.randomInt(1, 100)}}  {{fn.randomDigits(10)}}  {{fn.randomString(8)}}', 'Rastgele sayı, rakam dizisi, harf-rakam'],
  ['{{fn.date()}}  {{fn.date(-1)}}', 'Bugünün tarihi (YYYY-AA-GG biçiminde), gün farkıyla'],
]

export default function VariableGuide() {
  return (
    <details className="mb-4 text-sm">
      <summary className="cursor-pointer text-muted">Değişkenler: {'{{...}}'} ile neler yazılabilir?</summary>
      <table className="table table-sm mt-2 mb-2">
        <tbody>
          {SCOPES.map(([example, meaning]) => (
            <tr key={example}>
              <td className="ps-0 whitespace-nowrap"><code>{example}</code></td>
              <td className="text-muted">{meaning}</td>
            </tr>
          ))}
        </tbody>
      </table>
      <p className="mb-0 text-muted">
        JSON gövdede tırnak içinde tek başına yazılan değişken değerin kendi türüyle gider:{' '}
        <code>{'"amount": "{{data.amount}}"'}</code> → sütun Sayı ise <code>{'"amount": 1000'}</code>, Metin ise{' '}
        <code>{'"amount": "1000"'}</code>. Metnin içindeki değişken (<code>{'"note": "Ref {{fn.uuid()}}"'}</code>)
        metne eklenir.
      </p>
    </details>
  )
}
