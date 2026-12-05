# Reservation Service

Rezervasyon servisi, bir şarj noktasının zaman aralığı uygunluğunu ve kullanıcıya ait rezervasyonun yaşam döngüsünü yönetir. Station’dan teknik durum, fiyat ve güç bilgisi alır. Charging’e salt okunur ön kontrol ve rezervasyon durum geçişleri sunar.

## Paketler ve veri

| Paket | Sorumluluk |
|---|---|
| `api`, `api.dto` | Kullanıcı ve dahili REST uçları, HTTP girdi ve çıktı sözleşmeleri |
| `application` | `ReservationService`, DTO eşlemesi ve expiration job |
| `domain` | `Reservation`, `IdempotencyRecord`, `PointReservationLock`, `AbortedStartAttempt` ve durumlar |
| `persistence` | Spring Data JPA sorguları, satır kilitleri, idempotency claim ve koşullu expiration |
| `client`, `client.dto` | Station RestClient ve Station yanıt modeli |
| `config`, `exception` | UTC Clock, JWT ve servis anahtarı, request ID, OpenAPI ve ortak hata eşlemesi |

PostgreSQL 17’de Flyway `V1__create_reservation_schema.sql` ile rezervasyon şemasını ve kısıtları, `V2__create_idempotency_table.sql` ile idempotency tablosunu kurar. Hibernate mevcut şemayı `ddl-auto: validate` ile doğrular. `Reservation` tarihleri, durum, fiyat, güç ve şarj oturumunu saklar. `PointReservationLock` nokta başına yazmaları sıraya koyar. `AbortedStartAttempt` belirsiz bir başlatmanın aynı oturumla daha sonra gerçekleşmesini engelleyen kaydı tutar.

## Zaman, oturum ve eşzamanlılık

- Yeni rezervasyon `CONFIRMED` başlar. Slot bitmeden `CANCELLED` olabilir, eşleşen şarj oturumuyla `IN_USE` olur ve aynı oturum tamamlanınca `COMPLETED` durumuna geçer. Slotu biten `CONFIRMED` kayıtlar `EXPIRED` olur. Slot bitse de `IN_USE` aktif kalır.
- Zaman aralığı `[startTime,endTime)`. Bitişik aralıklar çakışmaz. Başlangıç en fazla 14 gün ileride, aralık en fazla iki saat olabilir. Müsaitlik sırasıyla teknik bakım, aktif kullanım ve overlap kontrolü yapar.
- Station ön kontrolü yazma transaction’ından önce yapılır. Yazma sırasında nokta kilitlenir ve saat yeniden kontrol edilir. Durum geçişleri nokta kilidini rezervasyon satırından önce alır. PostgreSQL, GiST exclusion constraint ile aktif aralıkların çakışmasını ve kısmi unique indeks ile nokta başına birden fazla `IN_USE` kaydını engeller.
- POST oluşturma, kullanıcı ve operasyon kapsamında UUID `Idempotency-Key` ister. Tamamlanmış aynı istek ilk başarılı `201` yanıtını tekrarlar. Aynı anahtar farklı gövdeyle `409 IDEMPOTENCY_KEY_REUSED` alır. İş kuralı çatışmaları saklanır, geçici başarısızlık yeniden denenebilir. Atomik claim ve DB kilidi ikinci rezervasyon yazımını önler.
- Expiration job varsayılan olarak 30 saniyede bir, en fazla 100 `CONFIRMED` kaydı koşullu olarak günceller. `FOR UPDATE SKIP LOCKED` kilitli satırları bir sonraki tura bırakır.
- Station istemcisi 500 ms bağlantı, 2 saniye okuma süresi kullanır. Bağlantı/okuma hatası veya 502/503/504 için 200 ms arayla en fazla bir GET tekrarı yapar. Station 404’ü Reservation 404 olarak, geçici erişilemezliği 503 olarak döndürür. [Charging ve Station sözleşmeleri](../docs/reservation-integration-guide.md).

## REST uçları

| Yöntem ve yol | Yetki | Başarı | Başlıca hata |
|---|---|---|---|
| GET `/api/reservations/availability` | JWT | 200 | 400, 401, 404, 503 |
| POST `/api/reservations` | JWT + Idempotency-Key | 201 + Location | 400, 401, 404, 409, 415, 503 |
| GET `/api/reservations/me` | JWT | 200 | 401, 503 |
| GET `/api/reservations/{id}` | JWT + sahiplik | 200 | 400, 401, 403, 404, 503 |
| PATCH `/api/reservations/{id}/cancel` | JWT + sahiplik | 200 | 400, 401, 403, 404, 409, 503 |
| GET `/api/reservations/{id}/validate` | JWT + X-Service-Key + sahiplik | 200 | 400, 401, 403, 404, 409, 503 |
| PATCH `/api/reservations/{id}/start` | JWT + X-Service-Key + sahiplik | 200 | 400, 401, 403, 404, 409, 415, 503 |
| PATCH `/api/reservations/{id}/complete` | X-Service-Key | 200 | 400, 401, 404, 409, 415, 503 |
| PATCH `/internal/reservations/{id}/start-resolution` | X-Service-Key | 200 | 400, 401, 404, 415, 503 |

Beklenmeyen sunucu hatası 500, geçici DB bağlantı ve kilit hataları 503 olarak eşlenir. Yanıtlar korelasyon için `X-Request-Id` taşır. Gateway yalnızca ilk beş kullanıcı ucunu dışarı sunmalıdır. JWT, sayısal kullanıcı kimliği ve roller, issuer/audience ve zaman claim’leri ile doğrulanır. Reservation yalnızca RSA public key okur. `complete` ve `start-resolution` servis anahtarıyla çalışan ayrı güvenlik zincirindedir.

- Swagger UI: `http://localhost:8082/swagger-ui.html`
- OpenAPI JSON: `http://localhost:8082/v3/api-docs`
- Actuator health: `http://localhost:8082/actuator/health`

## Yapılandırma ve yerel Java

Kaynak dosya `src/main/resources/application.yaml`. Şablon [`.env.example`](.env.example). Spring Boot `.env` dosyasını otomatik yüklemez.

| Değişken | Kullanım |
|---|---|
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | JDBC adresi ve DB kimliği. Uygulama URL varsayılanı geliştirme DB’si `reservation_db`. Şablon test DB’sini seçer. Parola gerekli. |
| `JWT_PUBLIC_KEY_FILE` | Normal güvenlikte gerekli RSA public key dosya yolu |
| `JWT_ISSUER`, `JWT_AUDIENCE` | Varsayılan `comp301-gateway` ve `comp301-api` |
| `CHARGING_TO_RESERVATION_KEY` | Normal güvenlikte gerekli, Charging → Reservation |
| `RESERVATION_TO_STATION_KEY`, `STATION_SERVICE_URL` | Station yetkilendirmesi ve adresi. Host varsayılanı `http://localhost:8081`. Eski `STATION_SERVICE_KEY` ve `STATION_BASE_URL` yalnızca yedek isimlerdir. |
| `SERVER_PORT`, `RESERVATION_OPENAPI_ENABLED` | Varsayılan `8082` ve `true`. Dokümantasyon için `false` kullanılabilir. |

Repository kökünden, Windows PowerShell 5.1 ile:

```powershell
Set-Location .\reservation-service
java -version
if (-not (Test-Path .env.local)) { Copy-Item .env.example .env.local }
# .env.local içindeki CHANGE_ME değerlerini çalıştırmadan önce yerelde doldur.
foreach ($line in Get-Content -LiteralPath .env.local) {
    if ($line -match '^\s*([A-Z][A-Z0-9_]*)=(.*)$') {
        [Environment]::SetEnvironmentVariable($Matches[1], $Matches[2], 'Process')
    }
}
.\mvnw.cmd spring-boot:run
```

## Docker

Repository kökünde build al. Dockerfile, Linux Maven Wrapper ile JAR üretir ve Java 21 runtime aşamasında UID/GID 10001 ile çalıştırır. Mevcut PostgreSQL container’ıyla ortak kullanıcı tanımlı Docker ağı kullan. Ağ ve PostgreSQL üyeliğini önce `docker network inspect` ile kontrol et. Mevcut container’ı yeniden oluşturma.

```powershell
docker build -t comp301/reservation-service:local .\reservation-service
# Örnek için mevcut ortak ağı ve gerçek olmayan yerel ayar dosyasının yolunu gir.
$network = Read-Host 'Ortak Docker agi'
$envFile = (Resolve-Path (Read-Host 'Docker env dosyasinin yolu')).Path
$publicKey = (Resolve-Path (Read-Host 'JWT public key yolu')).Path
docker run -d --name reservation-doc-check --network $network `
  --env-file "$envFile" `
  --env "JWT_PUBLIC_KEY_FILE=/run/keys/jwt-public.pem" `
  --mount "type=bind,source=$publicKey,target=/run/keys/jwt-public.pem,readonly" `
  -p "127.0.0.1:18082:8082" comp301/reservation-service:local
Invoke-RestMethod 'http://localhost:18082/actuator/health'
```

Bu örnek mevcut `reservation-service-local` adına ve host 8082 eşlemesine dokunmayan ayrı bir doğrulama başlatır. Ayrı bir test DB’si kullan ve iki süreç aynı test DB’sini kullanıyorsa eşzamanlı test çalıştırma. Docker env dosyasında `SERVER_PORT=8082`, JDBC host’u PostgreSQL container adı ve Station URL’si ortak ağdaki servis adı olmalı. Container içindeki localhost kendi container’ıdır. Private key bağlama. Env dosyasını Git dışında tut. Docker erişimi olan kullanıcılar container ortam değişkenlerini inceleyebilir.

## Testler

Geliştirme DB’sinden ayrı, Flyway ve `btree_gist` için gerekli yetkileri olan `reservation_test_db` kullan. Kimlik bilgilerini yukarıdaki gibi process ortamına yükle. Testten önce JDBC adresini açıkça test DB’sine ayarla.

```powershell
$env:DB_URL = 'jdbc:postgresql://localhost:5432/reservation_test_db'
.\mvnw.cmd test
.\mvnw.cmd '-Dtest=StationClientTest' test
.\mvnw.cmd '-Dtest=ReservationApplicationIntegrationTest,ReservationPostgresQualityTest,ReservationServiceApplicationTests' test
```

İlk satır hosttan çalıştırma içindir. Sonraki iki komut WireMock ve PostgreSQL gruplarını ayrı çalıştırır. [Test sonuçları ve senaryo eşleştirmesi](../docs/reservation-test-report.md).
