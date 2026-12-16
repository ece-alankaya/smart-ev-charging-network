# Watway — M6 final demo ve teslim rehberi
COMP301 Software Architecture · Fall 2026

Bu rehber prova ve teslim hazırlığı içindir. M5'teki doğrulanmış ortamı kullanır; gerçek ödeme veya şarj yapmaz. Sunum dosyası ve ekip provası bu belgeyle otomatik olarak tamamlanmış sayılmaz.

## 1. Demo öncesi

- GitHub'da `integration/watway` branch'ının güncel commit'ini ve en son **Watway CI** sonucunu kontrol edin. #4 / 57cbf28 ve #5 / e418a70 başarılıdır (son CI 89/89); teslim edilecek en güncel commit için de yeşil sonucu kontrol edin.
- Her ekip üyesi kendi servislerinin kodunu, çağrı sözleşmelerini ve testlerini açıp açıklayabilmeli.
- Docker çalışıyor olsun; 8080–8084 ve 5173 portlarını kontrol edin. Başka projelerin container/volume'larını silmeyin.
- İlk kurulum için [integration-runbook](integration-runbook.md), mevcut ortam için aşağıdaki komutlar. Mevcut .env.integration ve RSA anahtarlarını koruyun, içeriklerini sunmayın.

Repository kökünde:

```powershell
git branch --show-current
git status --short --branch
docker compose --env-file .env.integration config --quiet
docker compose --env-file .env.integration up -d --build
docker compose --env-file .env.integration ps
Invoke-RestMethod http://localhost:8080/actuator/health
```

11 container ve sağlıklı servisler beklenir. Ayrı PowerShell'de:

```powershell
cd frontend
$env:VITE_API_MODE = 'real'
$env:VITE_ENABLE_API_MOCKS = 'false'
$env:VITE_API_BASE_URL = 'http://localhost:8080'
npm.cmd ci
npm.cmd run dev
```

Tarayıcı: http://localhost:5173. Vite zaten çalışıyorsa tekrar npm ci yapmayın; önce ilgili Vite terminalini Ctrl+C ile kapatın. Regresyon testini canlı demo öncesinde, Vite kapalıyken çalıştırın.

## 2. Canlı demo sırası

| Adım | Ekran/eylem | Beklenen ve anlatılacak nokta |
|---|---|---|
| 1 | Register, Login ve Overview | Yeni demo hesabı; Gateway Auth JWT üretir, kullanıcı kendi kaynaklarını görür. |
| 2 | Stations: listeyi, filtreyi ve nokta detayını göster | Station Service veritabanından katalog; connector ve teknik müsaitlik. |
| 3 | Uygun bir point için birkaç dakika ileride başlayan 30 dakikalık slot ayır | Reservation Station'a REST ile sorar; geçerli zaman aralığı CONFIRMED olur. Başlangıç saati gelmeden Start charging görünmeyebilir. |
| 4 | Saat gelince Reservations → rezervasyon detayı → Start charging → Start session | Charging Reservation'ı doğrular/claim eder; Reservation IN_USE, Charging ACTIVE. |
| 5 | Bir süre sonra Stop charging | COMPLETED; enerji ölçümü simüle edilir, kalıcı outbox event oluşturulur. |
| 6 | Billing'de fatura | RabbitMQ üzerinden Billing faturayı oluşturur; UNPAID, energy × rate. Gerekirse oluşmasını bekleyin. |
| 7 | Simulate payment | PAID ve Payment successful; gerçek para çekilmez. |
| 8 | Reservations, Charging, Billing history | Tamamlanan akışların ve ayrı veri sahipliğinin gösterilmesi. |

Örnek doğrulanmış geçmiş: rezervasyon #2, oturum #1, 1.450 kWh × 11.00 TRY/kWh = 15.95 TRY, bill #1 PAID. Yeni demoda ID, süre, enerji ve tutar farklı olabilir; eski değerleri beklenen sabit sonuç gibi sunmayın.

## 3. Mimari ve test kanıtları

Mimari çizim ve iletişim akışı: [System Design Document](system-design-document.md). Gerçek local API sözleşmesi için ör. http://localhost:8082/swagger-ui/index.html.

Aşağıdaki sorgular sadece okuma yapar, yeni demo kaydını çıktıda bulun:

```powershell
docker compose --env-file .env.integration exec -T reservation-db psql -U watway_reservation -d reservation_db -c "SELECT id,status,charging_session_id FROM reservations ORDER BY id;"
docker compose --env-file .env.integration exec -T charging-db psql -U watway_charging -d charging_db -c "SELECT id,reservation_id,status,energy_kwh FROM charging_sessions ORDER BY id;"
docker compose --env-file .env.integration exec -T billing-db psql -U watway_billing -d billing_db -c "SELECT id,session_id,amount,status FROM bills ORDER BY id;"
```

Ayrı prova sırasında çalışan Compose ortamında:

```powershell
py -3 scripts/system_integration_test.py
py -3 scripts/system_integration_test.py --broker-outage
```

Bu testler yeni sentetik kayıtlar üretir; ikinci komut yalnız entegrasyon RabbitMQ'yu geçici durdurur. Canlı kullanıcı demo akışıyla eşzamanlı çalıştırmayın. Kesinti sırasında Charging tamamlanmış, outbox PENDING, fatura henüz yok; restart sonrası bir fatura, bir ödeme, aynı event ID. Zorla kapatılırsa `docker compose --env-file .env.integration start rabbitmq`.

Regresyon: Vite durunca repo kökünde `py -3 scripts/run_regression.py`. 16 Aralık: 72 backend + 15 frontend = 87/87 yerel test; local test senaryoları, build ve audit ayrıca başarılı. CI run #3 Maven ZIP indirme sorunu nedeniyle başarısız olmuş, #4 runner'ın Maven'ı ile başarılı olmuştur. M6 CI #5 (e418a70): 74 backend + 15 frontend = 89/89, failures/errors/skips backend tarafında 0. CI job, frontend build ve audit başarılı. [CI kanıtı](https://github.com/ece-alankaya/smart-ev-charging-network/actions/runs/49867911343). Ayrıntılar: [test raporu](system-test-report.md).

## 4. Önerilen final sunum akışı (8 slayt)

| Slayt | İçerik | Önerilen anlatıcı |
|---|---|---|
| 1 | Watway, problem, gereksinimler ve ekip | Can |
| 2 | React → Gateway → dört iş servisi; ayrı DB'ler | Can |
| 3 | JWT, Station discovery ve REST sözleşmeleri | Can |
| 4 | Reservation: time slot, overlap, PostgreSQL kilit/constraint ve idempotency | Ece |
| 5 | Charging lifecycle, REST validate/start/complete ve outbox | Sude |
| 6 | RabbitMQ, Billing, at-least-once, deduplication ve ödeme simülasyonu | Sude |
| 7 | Live demo, test matrisi, broker recovery, CI | Ekip: sırayla kendi ekranları |
| 8 | Docker Compose, local fallback, trade-offs, kısıtlar ve AI disclosure | Ekip |

Süreyi ve konuşmacı paylaşımını ekip/hoca talimatına göre kesinleştirin; bu yalnızca öneridir. Gerçek slayt dosyasını hazırlayın ve ortak prova yapın. Hocaya muhtemel sorular: Neden her servis ayrı DB? Neden REST ve RabbitMQ aynı sistemde? Aynı rezervasyon iki kez nasıl engelleniyor? RabbitMQ erişilemezse nasıl toparlanıyor? Kullanıcı başka birinin faturasını görebilir mi? Neden local fallback? Her ekip üyesi cevapları kaynak koduyla ilişkilendirebilmeli.

## 5. Final teslim kontrol listesi

- [x] Dört iş mikroservisi + Gateway/Auth + React kaynakları integration branch'ında birleştirildi.
- [x] Ortak local Docker Compose çalıştırması, canlı kullanıcı akışı, DB doğrulaması.
- [x] Normal E2E ve RabbitMQ outage/recovery, M5 öncesi 87/87 local regression.
- [x] M5 CI #4 başarılı ve ücretsiz kaynak/local fallback belgeli.
- [x] System Design Document, final demo guide, static Gateway auth OpenAPI ve yeni Station unit testleri commit/push edildi (e418a70).
- [ ] Ekip M6 belgelerini ve ek testleri birlikte inceleyip açıklayabilmeli.
- [x] M6 CI #5 başarılı, Station 7/7 ve regresyon 89/89; sonuçlar test raporuna işlendi.
- [ ] README'deki çalıştırma/test/limit bilgilerini ve AI disclosure'ı tüm ekip gözden geçirsin.
- [ ] Ekip katkılarını GitHub anlamlı commit'ler ve gerçek issue/project board kayıtlarıyla doğrulayın; gerçeğe aykırı geçmiş iş kaydı oluşturmayın.
- [ ] Sırların ve yerel anahtarların Git dışında olduğunu kontrol edin; örnek dosyaları gerçek parola ile doldurmayın.
- [ ] Ekip onayıyla integration branch için main hedefli PR, son CI ve gerekiyorsa merge; bireysel feature branch'ları koruyun.
- [ ] Final sunum dosyası, ekip provası, final teslim biçimi ve teslim kanalı hocanın güncel talimatına göre tamamlanmalı.

Demo bitince Vite Ctrl+C; repo kökünde `docker compose --env-file .env.integration down`. Volume'ları silmeyin. Oracle listener demo için durdurulduysa ve gerekiyorsa demo bittikten sonra tekrar başlatın.
