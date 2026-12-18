# TestHub'ı CI'dan çalıştırma

CI (sürekli entegrasyon): kod her değiştiğinde derleme ve testlerin otomatik çalışması. Buradaki betik, bir GitLab
(ya da Jenkins) işinden TestHub'daki test setini veya senaryoyu başlatır, bitmesini bekler ve sonucu CI'a bildirir.

```powershell
node ci\testhub-run.mjs --suite "Regresyon" --env DEV --junit testhub-report.xml
```

Önce bir erişim anahtarı gerekir: TestHub'da **Hesabım → CI erişim anahtarları**. Anahtarı `TESTHUB_TOKEN` ortam
değişkeninde verin (GitLab: Settings → CI/CD → Variables, "Masked" ve "Protected" işaretli).

Çıkış kodu CI işinin sonucunu belirler: `0` geçti, `1` testler kaldı, `2` çalıştırılamadı (yanlış ad, TestHub kapalı,
süre doldu, iptal). Seçeneklerin tamamı [testhub-run.mjs](testhub-run.mjs) dosyasının başında.

GitLab için örnek iş: [gitlab-ci.example.yml](gitlab-ci.example.yml). `reports: junit` sayesinde kalan testler merge
request sayfasında görünür.

## Betiğin kullandığı API

| İstek | Ne yapar |
|---|---|
| `POST /api/test-suites/{id}/run?async=true&trigger=CI` | Test setini başlatır: `202 {"runId": 42}` |
| `POST /api/scenarios/{id}/run?async=true&trigger=CI` | Senaryoyu başlatır |
| `GET /api/runs/42` | `summary.status` `RUNNING` olduğu sürece sürüyor |
| `GET /api/runs/42/junit` | JUnit XML raporu (sürerken 409) |
| `POST /api/runs/42/cancel` | İptal |
| `POST /api/runs/42/rerun?onlyFailed=true` | Yalnızca kalan testleri yeniden çalıştırır (test seti) |

## JUnit raporunda ne var

- Test setinde her test, senaryoda her ana adım bir `testcase`; veri setli senaryoda her satır ayrı bir `testsuite`.
- Doğrulaması kalan test `failure`; isteği gönderilemeyen ya da sonucu BELİRSİZ olan `error`; koşulu sağlanmayan adım
  `skipped`.
- Temizlik adımları sonucu değiştirmediği için listede yok; tamamlanamazlarsa uyarısı `system-out`'ta.
- İptal edilen ya da süre sınırına takılan çalıştırmada, çalışan testler geçmiş olsa bile rapora bir `error` eklenir.
- İstek/yanıt gövdeleri rapora yazılmaz. Doğrulamalardaki değerler geçmişteki gibi maskelidir.

## Güvenlik

- Sır içeren değişkeni `--var` ile vermeyin, komut satırı loglarda görünür. GitLab'da "masked" bir değişken tanımlayın:
  `TESTHUB_VAR_accessToken` → `{{accessToken}}`.
- Betik `Authorization: Bearer <anahtar>` gönderir. Anahtar, sahibinin görebildiği API'leri görür ve çalıştırır; hiçbir
  tanımı, ortamı ya da kullanıcıyı değiştiremez. CI için yalnızca gereken API'lerde **Editör** olan ayrı bir kullanıcı
  açın: kişi ayrılınca pipeline durmasın, denetim kaydında da ayrı görünsün (`ci-bot · gitlab`).
- Anahtar en fazla 1 yıl geçerlidir; sızdığından şüphelenirseniz aynı sayfadan silin, hemen geçersiz olur.
- Anahtar her istekte gider: TestHub'a runner'dan HTTPS ile erişin.
