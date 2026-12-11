# Demir TestHub

Bankanın iç API'leri (PayHub, Titan, Fabric, İnternet/Mobil Bankacılık) için merkezi API test ve regresyon platformu.
Yalnızca DEV/TEST/UAT ortamlarına erişir; production'a asla bağlanmaz.

Geliştirici yazılıma yeni başlayan bir mühendis. Kod yazarken her yeni kavramı kısaca açıkla. Yanıtlar Türkçe.

## Teknoloji

- Java 25, Spring Boot 4.2 (Boot 4 modüler starter'ları: `spring-boot-starter-webmvc`, `spring-boot-starter-flyway` vb.;
  eski Boot 3 örneklerindeki starter adları birebir geçerli değil)
- PostgreSQL 17, şema Flyway ile yönetilir
- Testler: JUnit 5 + Testcontainers (gerçek PostgreSQL)
- Frontend: React 19 + TypeScript + Vite 8, `frontend/` klasöründe. Vite dev sunucusu (5173) `/api` isteklerini
  backend'e (8080) proxy'ler; bu yüzden CORS ayarı yok. Backend çağrıları `frontend/src/api/` altında toplanır.
- Lombok yok; getter/setter elle (IntelliJ ile üretilir)

## Komutlar

```powershell
.\mvnw test              # tüm testler (Docker açık olmalı)
.\mvnw spring-boot:run   # uygulamayı çalıştır; compose.yaml ile PostgreSQL'i kendisi açar

cd frontend
npm install              # ilk seferde / package.json değişince
npm run dev              # http://localhost:5173 (backend açık olmalı)
npm run build            # tip kontrolü + üretim derlemesi
```

## Kod düzeni

- **Paketleme özelliğe göre** (package-by-feature), katmana göre değil:
  `com.demir.testhub.project` → `Project`, `ProjectRepository`, `ProjectService`, `ProjectController`, DTO'lar.
  Her yeni kavram (environment, apispec, testcase, run...) kendi paketine gider.
- Katmanlar: Controller → Service → Repository → Entity. Controller repository'ye doğrudan erişmez.
- Entity'ler API'den dışarı açılmaz; giriş/çıkış için DTO kullanılır (Java `record`).
- Bağımlılıklar constructor injection ile alınır (`@Autowired` alan enjeksiyonu yok).
- `id` ve `createdAt` gibi değişmemesi gereken alanlara setter yazılmaz.
- REST yolları `/api/...` altında; alt kaynaklar iç içe: `/api/projects/{projectId}/environments`.

## Veritabanı

- `ddl-auto: validate`: tabloları Hibernate değil Flyway oluşturur. Entity tabloyla uyuşmazsa uygulama açılmaz.
- Migration dosyaları `src/main/resources/db/migration/V<n>__aciklama.sql`.
- **Çalışmış bir migration dosyası asla değiştirilmez**; her değişiklik yeni bir `V<n+1>` dosyasıdır.

## Güvenlik kuralları (şartnameden)

Şifreler/token'lar şifreli saklanır, loglarda ve yanıtlarda maskelenir (token, şifre, PAN, CVV).
Hedef URL'ler allowlist ile sınırlı (SSRF koruması). Sadece sentetik test verisi kullanılır.

## Ortam notları

- IntelliJ 2025.3.1, wrapper'ın Maven 3.10.2'sini yükleyemiyor; IntelliJ'de Maven home = **Bundled**.
  Terminal `mvnw` (wrapper) kullanır.
- `pom.xml` her değiştiğinde kullanıcıya IntelliJ'de Maven reload yapmasını hatırlat.
