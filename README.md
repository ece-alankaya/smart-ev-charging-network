# COMP301 Smart EV Charging Network — Watway

Watway, elektrikli araç sürücülerinin şarj noktası bulmasını, rezervasyon oluşturmasını, şarj oturumunu başlatıp durdurmasını ve simüle ödeme yapmasını sağlayan dönem projesidir.

## Mimari ve ekip

React istemcisi gerçek modda Gateway üzerinden REST API'lerine erişir. Gateway kimlik doğrulamasını ve yönlendirmeyi sağlar. Reservation, Station üzerinden teknik müsaitliği ve tarifeyi doğrular. Charging, Reservation ile dahili HTTP üzerinden haberleşir. Charging oturumu tamamlandığında RabbitMQ üzerinden Billing'e olay gönderir. Her backend bileşeni ayrı PostgreSQL veritabanına sahiptir.

| Sorumlu | Bileşen | Klasör |
|---|---|---|
| Can | Gateway/Auth, Station, Auth/Overview/Stations frontend | `api-gateway/`, `station-service/` |
| Ece | Reservation, Reservation frontend ve ortak frontend altyapısı | `reservation-service/`, `frontend/` |
| Sude | Charging, Billing, RabbitMQ ve ilgili frontend ekranları | `charging-service/`, `billing-service/` |
| Ekip | Entegrasyon, sistem testleri, dağıtım ve teslim | `integration/watway` |

## Çalıştırma

Java 21, Spring Boot, Spring Security, Maven Wrapper, PostgreSQL, Flyway, RabbitMQ, React, Vite ve Docker Compose kullanılır. Gerçek yerel sistemi başlatmak için [ortak entegrasyon rehberini](docs/integration-runbook.md) takip edin. Mock frontend için [frontend README](frontend/README.md) kullanılabilir; mock başarıları gerçek servis entegrasyonu kanıtı değildir.

İlk kurulum (repository kökü, Docker açıkken):

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\init-integration.ps1
docker compose --env-file .env.integration config --quiet
docker compose --env-file .env.integration up -d --build
docker compose --env-file .env.integration ps
```

Mevcut .env.integration ve anahtarları yeniden üretmeyin. Ayrı terminalde:

```powershell
cd frontend
$env:VITE_API_MODE = 'real'
$env:VITE_ENABLE_API_MOCKS = 'false'
$env:VITE_API_BASE_URL = 'http://localhost:8080'
npm.cmd ci
npm.cmd run dev
```

Demo: http://localhost:5173; Gateway: http://localhost:8080/actuator/health. Ön koşullar: Git, Docker Desktop/Compose, Node/npm; yerel regresyon için Python 3 ve Java 21/Maven Wrapper. Ayrıntılı ortam değişkenleri ve durdurma: [çalıştırma rehberi](docs/integration-runbook.md).

## Belgelendirme ve durum

- [Reservation Service README](reservation-service/README.md) ve [entegrasyon sözleşmeleri](docs/reservation-integration-guide.md)
- [Reservation ve frontend test geçmişi](docs/reservation-test-report.md): 16 Aralık 2026 tarihinde kullanıcının yerel çalıştırmasında 49 backend ve 15 frontend testi başarılı, toplam 64/64. Bu testler ortak Compose doğrulamasından öncedir.
- [Charging/Billing rehberi](docs/charging-billing.md) ve [test geçmişi](docs/charging-billing-test-report.md)
- `contracts/`: Charging/Billing OpenAPI ve olay sözleşmeleri.
- `compose.yaml`: ortak yerel backend çalıştırma tanımı; `compose.charging-billing.yaml`: mevcut bağımsız Charging/Billing test kurulumu.

M3 ve M4 yerel doğrulamaları 16 Aralık 2026 tarihinde `integration/watway` üzerinde tamamlandı. Üç bireysel feature branch ve `main` korunur. Ortak Compose ile gerçek kullanıcı akışı, normal uçtan uca test ve RabbitMQ kesinti/kurtarma testi başarılıdır. Beş backend modülünde 72/72 ve ayrı frontend doğrulamalarında 15/15 test başarıyla tamamlandı. Production frontend build başarılı, npm audit o çalıştırmada 0 güvenlik açığı raporladı.

- [Ortak sistem test raporu](docs/system-test-report.md): Son CI #5 (e418a70) regresyonu: 89/89 test; önceki 87/87 yerel regresyon ve iki gerçek uçtan uca senaryo ayrı kanıtlardır.
- [CI ve dağıtım rehberi](docs/deployment.md): ortak GitHub Actions workflow, tekrarlanabilir yerel dağıtım, ücretsiz kaynak koşulları ve demo erişimi. İlk GitHub Actions #3 çalışmasındaki Maven indirme hatası düzeltildi; #4 (commit 57cbf28) ve iki yeni Station birim testini de içeren [#5 (commit e418a70)](https://github.com/ece-alankaya/smart-ev-charging-network/actions/runs/49867911343) başarıyla tamamlandı. Barındırılan bir public demo URL'si yoktur.

Yerel testler için repository kökünde `py -3 scripts/run_regression.py` kullanılır (önce çalışan Vite sunucusunu durdurun). Canlı Compose ortamı için `py -3 scripts/system_integration_test.py` ve `py -3 scripts/system_integration_test.py --broker-outage` komutları kullanılır. Ayrıntılar test raporundadır. M6 için [System Design Document](docs/system-design-document.md), [final demo rehberi ve teslim kontrol listesi](docs/final-demo-guide.md) ve [Gateway/Auth OpenAPI sözleşmesi](contracts/openapi/gateway-auth.json) hazırlandı. Station Service'e iki odaklı JUnit/Mockito birim testi eklendi; 16 Aralık 2026 CI #5 sonucunda Station 7/7, toplam 74 backend ve 15 frontend testi başarılı (89/89). Ekip incelemesi, final sunumu ve teslim tamamlanmalıdır.

Referanslar: hocanın *COMP301 Smart EV Charging Network Semester Project Description (Fall 2026)* ve takımın *COMP301 Teknik El Kitabı*.

## Bilinen sınırlar

Şarj ve ödeme simüle edilir; istasyon kataloğu seed veridir. Yerel Docker Compose doğrulanmıştır; hosted public demo, fiziksel cihaz entegrasyonu, gerçek ödeme, üretim yükü ve güvenlik değerlendirmesi doğrulanmamıştır. Ücretli kaynak oluşturulmamıştır.

## AI katkısı

OpenAI araçları, Google Gemini Reservation, ortak frontend, testler, Docker, Swagger, entegrasyon yapılandırması ve dokümantasyon hazırlığında kullanıldı. Temsili şarj istasyonu görselleri ImageGen ile oluşturuldu. Ekip kodu incelemekten, davranışını açıklayabilmekten ve gerçek sonuçları doğrulamaktan sorumludur.
