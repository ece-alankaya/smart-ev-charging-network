# Charging ve Billing

> Bu belge bireysel geliştirme ve sözleşme geçmişini korur; önceki aşamaların durum ifadeleri tarihsel niteliktedir. Ortak entegrasyonun güncel çalıştırma ve test sonuçları için [entegrasyon rehberi](integration-runbook.md), [sistem test raporu](system-test-report.md) ve [System Design Document](system-design-document.md) esas alınır.

Her servis Java 21, Spring Boot ve kendi PostgreSQL veritabanıyla çalışır. Charging portu 8083, Billing portu 8084. Servisler JWT'yi Gateway'in RSA public key'iyle doğrular. Bir kullanıcı diğer kullanıcının oturumunu veya faturasını sorguladığında 403 alır.

| Yöntem | Yol | Başarı |
|---|---|---|
| POST | /api/charging-sessions/start | 201 ACTIVE veya 202 STARTING |
| PATCH | /api/charging-sessions/{id}/stop | 200 COMPLETED veya 202 STOPPING |
| GET | /api/charging-sessions/me | 200 |
| GET | /api/charging-sessions/{id} | 200 |
| GET | /api/bills/me | 200 |
| GET | /api/bills/{id} | 200 |
| GET | /api/bills/by-session/{sessionId} | 200, fatura bekleniyorsa 404 |
| POST | /api/bills/{id}/pay | 200 PAID |

Yazma çağrılarında UUID biçimli `Idempotency-Key` gerekir. Start gövdesi `{"reservationId":201}`. Stop ve pay için gövde gerekmez. 202 yanıtta Location ve Retry-After verilir. Aynı anahtarı başka bir kaynakla kullanmak 409 döndürür. Geçici hata veya kayıp cevap sonrası aynı anahtarı kullan.

API dosyaları [Charging](../contracts/openapi/charging-service.json) ve [Billing](../contracts/openapi/billing-service.json).

Bu API ve event şemaları sürümlü sözleşmelerdir. DTO, endpoint veya event alanlarında değişiklik yapmadan önce Reservation/Gateway tüketicileriyle koordine et; OpenAPI veya JSON Schema'yı aynı değişiklikte güncelle. Geriye uyumsuz event değişikliği yeni bir event sürümü ve routing key gerektirir.

## Akış

Charging, Reservation'ın doğrulama ve başlatma uçlarına JWT ile servis anahtarını birlikte gönderir. İlk başlatma öncesi STARTING kaydı kalıcıdır. Yanıt belirsiz kalırsa worker aynı oturumla dahili start-resolution çağrısı yapar. CLAIMED oturumu aktifleştirir, ABORTED denemeyi başarısız olarak kaydeder. Worker kullanıcı token'ı saklamaz.

Stop sırasında süre ve enerji bir kez ölçülür. Enerji, güç × saniye ÷ 3600 ile üç ondalığa yuvarlanır. Reservation aynı oturumun tamamlanmasını onaylayınca Charging, COMPLETED durumunu ve outbox olayını aynı transaction'da yazar.

Outbox, kalıcı mesajı `ev.charging.events` exchange'ine `charging.session.completed.v1` routing key'iyle yollar. Broker onayı ve başarılı yönlendirme alındığında yayın tamamlanır. Broker kesintisi veya kayıp onay aynı olay kimliğiyle yeniden denenir. Billing, `billing.charging-completed.v1` üzerinden olayı tüketir. Aynı olay veya aynı oturum için eşdeğer olay tek fatura verir. Olay geçersiz ya da çelişkiliyse `billing.charging-completed.dlq` kuyruğuna gider. DB erişim hatasında üç denemeden sonra mesaj hata kuyruğuna gider. ACK, DB commit'inden sonra gönderilir.

Fatura tutarı enerji × birim fiyat ile iki ondalığa yuvarlanır. Ödemede fatura kilitlenir. İlk ödeme zamanı ve tek ödeme kaydı korunur.

Olayın [JSON şeması](../contracts/events/charging-session-completed.v1.schema.json) ve [örneği](../contracts/examples/charging-session-completed.v1.json) sürüm 1 sözleşmesini gösterir.

Yayın denemeleri başarısız olan event 10. denemeden sonra `PARKED` olur ve otomatik tarayıcı bu durumu almaz. Önce Charging loglarında event kimliğini bul, broker/erişim hatasını gider ve aynı event'in Billing'de zaten işlenip işlenmediğini kontrol et. Sonra Charging veritabanında hedef satırı doğrula ve yalnızca o event'i tekrar sıraya al:

```sql
SELECT event_id, session_id, status, attempt_count, payload
FROM outbox_events
WHERE event_id = '<event-uuid>'::uuid AND status = 'PARKED';

UPDATE outbox_events
SET status = 'PENDING', attempt_count = 0, next_attempt_at = now(),
    lease_token = NULL, lease_until = NULL
WHERE event_id = '<event-uuid>'::uuid
  AND status = 'PARKED' AND published_at IS NULL;
```

UPDATE bir satırı değiştirmediyse işlem yapılmamıştır. Payload ve event kimliğini değiştirme. Publisher `PENDING` kaydını normal polling döngüsünde yeniden dener; Billing aynı event kimliğine karşı idempotenttir.

## Yapılandırma

Compose için `.env.charging-billing.example` dosyasını depo dışında bir env dosyasına kopyala. `CHARGING_DB_USER/PASSWORD` ve `BILLING_DB_USER/PASSWORD` ayrı veritabanı kimlik bilgileridir. `RABBITMQ_USERNAME/PASSWORD` broker kimlik bilgileridir. `JWT_PUBLIC_KEY_PATH` konteynerin salt okunur bağlayacağı PEM public key dosyasını gösterir. `RESERVATION_SERVICE_URL` çalışan Reservation adresidir; `CHARGING_TO_RESERVATION_KEY`, Reservation servisinde tanımlı anahtarla aynı olmalıdır. Compose ağı içinde RabbitMQ adresi `rabbitmq` olur.

Servisleri doğrudan çalıştırırken `charging-service/.env.example` ve `billing-service/.env.example` içindeki `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `RABBITMQ_HOST`, `RABBITMQ_PORT`, `RABBITMQ_VHOST`, `RABBITMQ_USERNAME`, `RABBITMQ_PASSWORD` ve `JWT_PUBLIC_KEY_FILE` değerlerini ver. Charging için ayrıca `RESERVATION_SERVICE_URL` ve `CHARGING_TO_RESERVATION_KEY` gerekir. JWT issuer ve audience varsayılanları sırasıyla `comp301-gateway` ve `comp301-api` değerleridir.

## Yerel çalışma

`compose.charging-billing.yaml` iki servisi, iki veritabanını ve RabbitMQ'yu kurar. Gateway, Station, Reservation ve React takımın dallarındadır. Çalışan Reservation adresini ve Gateway public key dosyasını hazırla. Örnek değişkenleri `.env.charging-billing.example` dosyasından Git deposu dışında tutulan bir yerel env dosyasına al ve değerleri doldur. Host üzerinde çalıştırılan Reservation için örnek adres `http://host.docker.internal:8082`; servis anahtarı iki uçta aynı olmalıdır.

```sh
docker compose --env-file /path/to/local.env -f compose.charging-billing.yaml up --build
docker compose --env-file /path/to/local.env -f compose.charging-billing.yaml down
```

Doğrudan IntelliJ veya Maven'dan çalıştırırken her servisin `.env.example` dosyasındaki değerleri ortam değişkeni olarak ver. Swagger UI, her servisin portundaki `/swagger-ui/index.html` yolunda. Genel sağlık durumu `/actuator/health`, Docker sağlık kontrolü `/actuator/health/readiness` yolunda. Charging işlemleri broker kesintisinde açık kalır. Billing hazır sayılmak için PostgreSQL ve RabbitMQ bağlantısı ister.

## Doğrulama

Her modülde Windows için `mvnw.cmd test`, Linux/macOS için `./mvnw test` çalıştır. Bir PostgreSQL ve RabbitMQ ortamında uçtan uca denemek için Gateway'de test kullanıcısıyla oturum aç, mevcut zaman penceresinde geçerli bir rezervasyon oluştur ve aşağıdaki istemciyi çalıştır. İstemci rezervasyonu bir kez kullanır ve oluşan faturayı simüle eder.

```sh
# COMP301_TEST_JWT ve COMP301_TEST_RESERVATION_ID ortam değişkenlerini ayarla.
# Varsayılan adres Gateway http://localhost:8080.
python scripts/charging_billing_smoke.py
```

Ek senaryolar arasında start cevabını kaybettirme, stop sırasında Reservation kesintisi, RabbitMQ kapalıyken stop, olay tekrarları, geçersiz mesajın DLQ'ya taşınması ve başka kullanıcıyla sorgu bulunur. Park edilen bir işi tekrar kuyruğa almadan önce logdaki oturum veya olay kimliğini doğrula ve kesintinin nedenini gider. Aynı kayıt ve olay kimliğiyle ilerle.

Kod ve test hazırlığında ChatGPT Codex kullanıldı. Ekip, teslimden önce yapıyı ve çalıştırma sonuçlarını birlikte incelemelidir.
