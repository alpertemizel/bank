# Mock Banka

TestHub'ın demo ve doğrulama hedefi olan sahte bir banka API'si. Hesaplar, bakiyeler, para transferi
(oluştur → onayla → işleniyor → tamamlandı) ve OAuth2 client credentials sunar. **Tüm veriler sentetiktir**
ve bellekte durur; uygulama yeniden başlayınca ya da `POST /admin/reset` ile başlangıca döner.

Neden var: httpbin gibi genel servisler durum tutmaz, bu yüzden "son bakiye = ilk bakiye − tutar − masraf"
gibi bir iş doğrulaması, Poll, temizlik adımı ya da regresyon onlarla gösterilemez.

## Çalıştırma

Proje kök klasöründen (Maven wrapper kökte):

```powershell
.\mvnw -f mock-bank\pom.xml spring-boot:run     # http://localhost:8090
.\mvnw -f mock-bank\pom.xml test                # testler (Docker gerekmez)
```

IntelliJ'de: `mock-bank/pom.xml` → sağ tık → **Add as Maven Project**, sonra `MockBankApplication`'ı çalıştır.

## TestHub'a bağlama

1. TestHub'ı `mock-bank` profiliyle başlat (yalnızca bu profil localhost'a istek iznini açar):
   IntelliJ Run configuration → *Active profiles*: `mock-bank`, ya da
   `.\mvnw spring-boot:run "-Dspring-boot.run.profiles=mock-bank"`
2. Yeni proje → **API tanımı**: `mock-bank/src/main/resources/static/openapi.json` dosyasını yükle
   (çalışırken `http://localhost:8090/openapi.json` adresinden de indirilebilir).
3. **Ortam**: temel adres `http://localhost:8090`, kimlik bilgisi **OAuth2 client credentials**:
   - Token adresi: `http://localhost:8090/oauth/token`
   - Client ID: `testhub` · Client secret: `testhub-secret` (sentetik, yalnızca yerel demo)
   - Scope boş bırakılabilir (`accounts transfers` verilir)

## Hazır demo (tek komut)

Yukarıdaki adımları ve bir senaryoyu TestHub'ın REST API'si üzerinden kurup bir kez çalıştırır
(`demo/setup-demo.mjs`, Node 18+). Mock Banka ve TestHub (`mock-bank` profiliyle) açık olmalı:

```powershell
node mock-bank\demo\setup-demo.mjs             # kurar ve çalıştırır (sistem yöneticisi girişi sorar)
node mock-bank\demo\setup-demo.mjs --replace   # demo kayıtları varsa önce siler
# Farklı adresler: --testhub http://localhost:8080 --mockbank http://localhost:8090
```

Kurulanlar:

- **API "Mock Banka (demo)"**: OpenAPI tanımı, `LOCAL` ortamı, OAuth2 kimlik bilgisi ve 7 test
  (Hesap listesi, Bakiye, Transfer oluştur/onayla/durumu, Son bakiye, Transfer geri al).
- **Veri seti "Transfer kuralları (demo)"**: mimari belgedeki 6 satır (geçerli, en düşük tutar, sıfır, negatif,
  yetersiz bakiye, geçersiz para birimi). Kolonlar: `aciklama`, `tutar`, `paraBirimi`, `beklenenHttp`, `beklenenHata`.
- **Senaryo "Para transferi (demo)"**: bakiye → oluştur → onayla → durumu `SUCCESS` olana kadar sorgula → son bakiye
  formülle (`önceki − tutar − masraf`); temizlikte transfer geri alınır. Hatalı satırlarda yalnızca 422 ve hata kodu
  doğrulanır, sonraki adımlar `{{data.beklenenHttp}} == 201` koşulu yüzünden atlanır.

Beklenen sonuç: **6/6 satır geçti**. Script demo zaten kuruluysa `--replace` olmadan dokunmaz; Mock Banka'yı
sıfırlar (`/admin/reset`).

## Hesaplar (başlangıç)

| id | accountNumber | Sahip | Para birimi | Bakiye |
|---|---|---|---|---|
| ACC-1001 | 9990001001 | Test Müşteri Bir | KGS | 50 000.00 |
| ACC-1002 | 9990001002 | Test Müşteri Bir | USD | 1 000.00 |
| ACC-2001 | 9990002001 | Test Müşteri İki | KGS | 10 000.00 |

## Uç noktalar

| Metot | Yol | Açıklama |
|---|---|---|
| POST | `/oauth/token` | Token (Basic ya da form ile client kimliği) |
| GET | `/api/accounts` | Hesap listesi `{"accounts": [...]}` (bakiye içermez) |
| GET | `/api/accounts/{accountId}` | Hesap detayı |
| GET | `/api/accounts/{accountId}/balance` | `{"accountId", "currency", "balance"}` |
| POST | `/api/transfers` | Transfer oluştur → 201, `PENDING`. İsteğe bağlı `Idempotency-Key` başlığı |
| GET | `/api/transfers/{transactionId}` | Transfer durumu |
| POST | `/api/transfers/{transactionId}/confirm` | Onayla: para hareket eder, `PROCESSING`; 3 sn sonra `SUCCESS` |
| POST | `/api/transfers/{transactionId}/cancel` | `PENDING` → `CANCELLED`; `SUCCESS` → `REVERSED` (iade; temizlik adımı için) |
| POST | `/admin/reset` | Başlangıç haline dön (token'lar geçerli kalır) |
| GET/PUT | `/admin/mode` | Mod oku / değiştir: `{"mode": "SLOW", "delayMs": 5000}` |

`/api` altı Bearer token ister; `/oauth/token`, `/admin` ve `/openapi.json` istemez.

**Masraf:** tutarın %1'i, en az 10 KGS/RUB ya da 1 USD/EUR. Onayda gönderenden `amount + fee` düşer,
alıcıya `amount` geçer.

**Hata biçimi:** `{"errorCode": "INSUFFICIENT_FUNDS", "message": "..."}`

| HTTP | errorCode |
|---|---|
| 400 | `MISSING_FIELD`, `MALFORMED_REQUEST`, `INVALID_IDEMPOTENCY_KEY`, `INVALID_MODE`, `INVALID_DELAY` |
| 401 | `UNAUTHORIZED` |
| 404 | `ACCOUNT_NOT_FOUND`, `TRANSFER_NOT_FOUND` |
| 409 | `INVALID_TRANSFER_STATE`, `TRANSFER_IN_PROGRESS`, `REVERSAL_NOT_POSSIBLE` |
| 422 | `INVALID_AMOUNT`, `INVALID_CURRENCY`, `INSUFFICIENT_FUNDS`, `CURRENCY_MISMATCH`, `SAME_ACCOUNT`, `ACCOUNT_NOT_FOUND`, `IDEMPOTENCY_KEY_REUSED` |
| 503 | `SERVICE_UNAVAILABLE` (yalnızca FLAKY modu) |

## Modlar (TestHub özelliklerini göstermek için)

| Mod | Davranış | TestHub'da gösterdiği |
|---|---|---|
| `NORMAL` | Normal | — |
| `V2` | Hesap yanıtlarında `accountNumber` → `number`, `currency` → `{"code": "KGS"}` | Regresyon kontrolü farkı yakalar |
| `SLOW` | Transfer oluşturma/onaylama YAPILIR ama yanıt `delayMs` kadar gecikir (varsayılan 35 sn) | Zaman aşımı → **BELİRSİZ** sonuç |
| `FLAKY` | `/api` altındaki GET'lerin her ilki 503 + `Retry-After: 1` | Güvenli tekrar deneme |

SLOW'un varsayılan gecikmesi (35 sn) TestHub'ın varsayılan yanıt zaman aşımından (30 sn) uzundur.
Daha kısa bir demo için TestHub'ı `--testhub.outbound.response-timeout=3s` ile başlatıp `delayMs: 5000` verin.
