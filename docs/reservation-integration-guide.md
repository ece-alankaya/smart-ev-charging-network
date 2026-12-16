# Reservation Service entegrasyon rehberi

> Bu belge bireysel geliştirme ve sözleşme geçmişini korur; önceki aşamaların durum ifadeleri tarihsel niteliktedir. Ortak entegrasyonun güncel çalıştırma ve test sonuçları için [entegrasyon rehberi](integration-runbook.md), [sistem test raporu](system-test-report.md) ve [System Design Document](system-design-document.md) esas alınır.

Bu rehber, Can ve Sude’nin mevcut Reservation Service ile karşılıklı sözleşme testlerini hazırlaması içindir. Gateway, Station, Charging ve Billing gerçek servisleriyle uçtan uca entegrasyon henüz yapılmadı. [Reservation README](../reservation-service/README.md) endpoint durum kodlarını ve yerel çalıştırmayı, [frontend rehberi](../frontend/frontend-integration-guide.md) tarayıcı route eşlemelerini içerir.

## Servis adresleri ve ağ

| Servis | Host üzerinde yerel port | Ortak Docker ağında örnek adres | Durum |
|---|---:|---|---|
| Gateway/Auth | 8080 | `http://api-gateway:8080` | El kitabındaki plan |
| Station | 8081 | `http://station-service:8081` | El kitabındaki plan |
| Reservation | 8082 | `http://reservation-service:8082` | Uygulanan varsayılan; ağ adı container adı veya alias ile eşleşmeli |
| Charging | 8083 | `http://charging-service:8083` | El kitabındaki plan |
| Billing | 8084 | `http://billing-service:8084` | El kitabındaki plan |

Aynı kullanıcı tanımlı Docker ağında servis adlarıyla bağlantı kur. Yerel Reservation container adı `reservation-service-local` ise bu adı veya ona verilmiş ağ alias’ını kullan. DB için PostgreSQL container adını ve container portu 5432’yi JDBC URL’sinde kullan. Container içindeki localhost başka servislere gitmez. Bu rehberde ortak Compose tanımlanmıyor.

## Kimlik ve anahtar koordinasyonu

- Gateway RS256 JWT üretir. Reservation varsayılan **issuer `comp301-gateway`**, **audience `comp301-api`** bekler. JWT, sayısal pozitif `sub`, `USER` veya `ADMIN` rolü, `iat` ve `exp` taşımalıdır. Azami token ömrü bir saat, zaman toleransı 60 saniyedir. Güvenli çalışma ortamında RSA private key Gateway’de kalır; Reservation’a salt okunur public key bağlanır.
- Can, yalnızca beş kullanıcı ucunu Gateway’den yayınlar. `/validate`, `/start`, `/complete` ve `/internal/**` dışarı açılmaz. Kullanıcıdan gelen servis anahtarı başlığı Gateway’de kaldırılmalı, `Authorization` ve `X-Request-Id` sözleşmeye uygun aktarılmalı.
- Can ve Ece, Reservation → Station anahtarını ayrı koordine eder. Reservation `RESERVATION_TO_STATION_KEY` değerini yalnızca Station yönündeki `X-Service-Key` başlığına yazar.
- Sude ve Ece, Charging → Reservation için ayrı anahtar kullanır. Reservation `CHARGING_TO_RESERVATION_KEY` değerini dahili uçlarda doğrular. Anahtarlar browser’a, loglara veya Git’e konmamalıdır.

## Station bağlantısı · Can

`GET /internal/charging-points/{id}` uç noktasında `X-Service-Key` beklenir. Başarılı `PointDto` alanları `id`, `stationId`, `connectorType`, `powerKw`, `status`, `available`, `pricePerKwh` ve `currency`. Konnektör değerleri `TYPE_2`, `CCS`, `CHADEMO`. Durum değerleri `AVAILABLE` ve `OUT_OF_SERVICE`. `available` teknik durumun karşılığıdır. Zaman aralığı uygunluğu Reservation tarafından hesaplanır.

Nokta yoksa 404, geçici erişilemezlikte Reservation 503 verir. Teknik bakım, availability sonucunda `POINT_UNAVAILABLE` nedeni ve oluşturmada 409 üretir. Can ve Ece, nokta 101 üzerinden fiyat, güç ve para birimini karşılaştırmalı. Geçerli/hatalı anahtar, 404, bakım, timeout ve geçici 503’ten toparlanma senaryolarını gerçek Station ile yürütmeli.

### 16 Aralık 2026 sözleşme kontrolü

Can'ın son arşivinde istasyon 1 Levent Hotel, 2 Moda Park & Charge, 3 Ataşehir Shopping Mall; frontend mock verisi artık beş noktanın ID, konnektör, güç, fiyat, para birimi, teknik durumu, konumu ve `imageKey` alanlarıyla eşleşiyor. `PointDto` ve dahili Station yolu Reservation ile uyumlu; Reservation kaynak değişikliği gerekmedi.

Can'ın sağladığı son Gateway arşivinde `spring.cloud.gateway.mvc.routes` anahtarı hâlâ görülüyor. Spring Cloud Gateway Server Web MVC 5.0 yapılandırmasında belgelenen anahtar `spring.cloud.gateway.server.webmvc.routes` olduğundan Can bunu düzeltmeli veya gerçek route testinde eski anahtarın çalıştığını doğrulamalı ([resmî yapılandırma listesi](https://docs.spring.io/spring-cloud-gateway/reference/5.0/configprops.html)). Ayrıca `/api/reservations/**` geniş eşlemesi nedeniyle `validate/start/complete` yollarını Gateway'de açıkça engelleme ve kullanıcıdan gelen `X-Service-Key` başlığını kaldırma kontrolü açık. Reservation'ın kendi JWT ve servis anahtarı koruması devam ediyor. Bu branch diğer servisleri değiştirmiyor.

## Charging bağlantısı · Sude

| Çağrı | Girdi | Davranış |
|---|---|---|
| GET `/api/reservations/{id}/validate` | Servis anahtarı ve kullanıcı JWT’si | Sahiplik, zaman penceresi ve aktif kullanım kontrolü. Salt okunur `ChargeGrantDto`. |
| PATCH `/api/reservations/{id}/start` | Servis anahtarı, kullanıcı JWT’si ve `ReservationSessionRequest` | `CONFIRMED` → `IN_USE`. Aynı oturumun aktif tekrarında ilk başlangıç zamanı korunur. Farklı oturum `SESSION_MISMATCH`, iptal edilmiş başlatma çifti `START_ABORTED`. |
| PATCH `/api/reservations/{id}/complete` | Servis anahtarı ve `ReservationSessionRequest` | Eşleşen oturum `IN_USE` → `COMPLETED`. Aynı tamamlanmış oturumun tekrarı 200. |
| PATCH `/internal/reservations/{id}/start-resolution` | Servis anahtarı ve `ReservationSessionRequest` | Oturumla eşleşiyorsa `CLAIMED` ve grant. Aksi halde `ABORTED`, null grant ve aynı çiftin ileride başlatılmasını engelleyen kalıcı kayıt. |

Timeout sonrası aynı `chargingSessionId` ile ilerle. Belirsiz start için çözümleme ucunu kullan. Kayıp complete yanıtında aynı oturumla tekrar et. Gerçek servisler hazır olduğunda önce start, önce resolution, yarış, yanlış oturum, sahiplik, erken/geç pencere, süresi bitmiş aktif şarj engeli, 503 ve tekrar senaryolarını çalıştır.

## DTO ve hata gövdeleri

Tarih alanları UTC ISO 8601, ID alanları pozitif tam sayı, fiyat ve güç ondalık JSON sayılarıdır.

| DTO | Alanlar |
|---|---|
| `CreateReservationRequest` | `chargingPointId`, `startTime`, `endTime` |
| `AvailabilityDto` | `chargingPointId`, `startTime`, `endTime`, `available`, `reason` (uygunsa null; aksi durumda `POINT_UNAVAILABLE`, `POINT_IN_USE` veya `RESERVATION_OVERLAP`) |
| `ReservationDto` | `id`, `userId`, `stationId`, `chargingPointId`, `startTime`, `endTime`, `status`, `pricePerKwh`, `currency`, `createdAt`, `updatedAt` |
| `ReservationSessionRequest` | `chargingSessionId` |
| `ChargeGrantDto` | `reservationId`, `userId`, `stationId`, `chargingPointId`, `startTime`, `endTime`, `pricePerKwh`, `currency`, `powerKw`, `status`, `chargingSessionId` ve `chargingStartedAt` (son ikisi nullable) |
| `StartResolutionDto` | `outcome` (`CLAIMED` veya `ABORTED`), `grant` (`ChargeGrantDto`, `ABORTED` için null) |
| `ApiError` | `timestamp`, `status`, `error`, `code`, `message`, `path` |

400 `INVALID_REQUEST`, 401 `UNAUTHENTICATED`, 403 `FORBIDDEN`, 404 `NOT_FOUND`, 503 `DEPENDENCY_UNAVAILABLE`, 500 `INTERNAL_ERROR`. 409 için rota bağlamına göre `POINT_UNAVAILABLE`, `POINT_IN_USE`, `RESERVATION_OVERLAP`, `IDEMPOTENCY_KEY_REUSED`, `INVALID_RESERVATION_STATE`, `OUTSIDE_RESERVATION_WINDOW`, `SESSION_MISMATCH` veya `START_ABORTED`. HTTP status yanında `code` alanını, takibi için `X-Request-Id` kullan.

POST oluşturma yanıtı ve iş kuralı çatışması aynı kullanıcı, operasyon ve UUID kapsamındaki aynı istek için tekrar oynatılır. Farklı gövde için yeni anahtar oluştur. Geçici 503 veya yanıt kaybında aynı mantıksal isteğin anahtarını koru. İptal, start ve complete geçişlerinin tekrar davranışı kayıt durumu ve şarj oturumu ID’sine dayanır.

## El kitabı ile kaynak arasındaki notlar

- El kitabı bazı repository yöntemleri için `findForUpdate`, `existsOverlap` ve `existsInUse` isimlerini önerir. Kaynakta sırasıyla `findByIdForUpdate`, `countActiveConfirmedOverlaps` ve `existsByChargingPointIdAndStatus` kullanılır. Bu fark dahili Java yöntem adlarıyla sınırlıdır.
- El kitabı şarj ön kontrolü için durum ve pencere çatışması kodlarını listeler. Kaynak, bitiş anına ulaşmış `CONFIRMED` satırını mantıksal olarak `EXPIRED` sayar ve `INVALID_RESERVATION_STATE` döndürür. Erken başlangıç `OUTSIDE_RESERVATION_WINDOW` döndürür. Charging, bitiş sınırında hangi kodu göreceğini varsaymadan sözleşme testini çalıştırmalı.
- Aynı anahtarlı eşzamanlı istekler henüz DB claim aşamasına gelmediyse ikisi de Station ön kontrolüne gidebilir. Benzersiz claim ve nokta kilidi ikinci rezervasyonun yazılmasını engeller. Gerçek Station ile yarış ve retry testlerini koru.
- Springdoc, yerelde açıkken dahili uçları da belgeler. Bu görünürlük Gateway yayın listesi anlamına gelmez. Korunan yöntemleri ve path’leri Gateway smoke testinde ayrıca kontrol et.

Ekip kabulü için Can ile Station/Gateway doğrulaması, Sude ile şarj durum geçişleri ve ardından kullanıcı rezervasyonundan RabbitMQ üzerinden faturaya kadar tam sistem akışı çalıştırılmalı. [Güncel test raporu](reservation-test-report.md).
