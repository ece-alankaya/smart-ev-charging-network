# COMP301 Smart EV Charging Network

Watway, araç sürücülerinin bir şarj noktası bulmasını, zaman aralığı ayırmasını, şarj oturumunu izlemesini ve faturayı görüntülemesini amaçlayan dönem projesidir. Rezervasyon, ödemeler ve şarj senaryoları kurgusal örneklerle gösterilir.

## Mimari ve ekip

Üretim hedefinde React istemcisi dış API’lere Gateway üzerinden ulaşır. Reservation, teknik müsaitlik ve fiyat için Station’a HTTP ile başvurur. Charging, bir rezervasyonu kullanıma almak ve oturum sonunda kapatmak için Reservation’a dahili HTTP çağrıları yapar. Charging tamamlanma olayı RabbitMQ üzerinden Billing’e iletilir. Her servis kendi verisini yönetir.

| Sorumlu | Bileşen | Bu checkout’taki durum |
|---|---|---|
| Can | Gateway/Auth, Station, frontend Auth/Overview/Stations | Frontend senaryoları MSW ile çalışıyor. Gateway ve Station backend modülleri bu checkout’ta bulunmuyor. |
| Ece | Reservation Service ve Reservation frontend | Java servisi, PostgreSQL migration’ları, testler, Swagger ve Docker dosyaları mevcut. Frontend Gateway bağlantısı ekip entegrasyonunda doğrulanacak. |
| Sude | Charging, Billing, RabbitMQ ve ilgili frontend ekranları | Başlatma, durdurma, fatura bekleme ve simüle ödeme MSW ile çalışıyor. Charging/Billing backend modülleri ve RabbitMQ entegrasyonu bu checkout’ta bulunmuyor. |

## Teknolojiler ve klasörler

- Reservation Service, Java 21, Spring Boot 4.0.10, Maven Wrapper, Spring Data JPA, PostgreSQL 17, Flyway, Spring Security, Actuator ve Springdoc OpenAPI kullanır.
- Watway frontend, React, Vite, React Router, Fetch, MSW ve Vitest kullanır. RabbitMQ, hedef mimarideki Charging–Billing bağlantısıdır.
- [`reservation-service/`](reservation-service/README.md) servis kaynaklarını, migration’ları, testleri ve Docker dosyalarını içerir.
- [`frontend/`](frontend/README.md) arayüzü, mock handler’ları, testleri ve yerel istasyon görsellerini içerir.
- [Test raporu](docs/reservation-test-report.md) yerelde doğrulanan sonuçları, [Reservation entegrasyon rehberi](docs/reservation-integration-guide.md) servisler arası bağlantı planını içerir.

## Branch ve doğrulama durumu

Bu belge `feature/reservation-service` checkout’unu esas alır. El kitabında Can için `feature/station-service`, Sude için `feature/charging-billing` planlanır. 16 Aralık 2026'da sağlanan ekip ZIP dosyaları sözleşme düzeyinde karşılaştırıldı; bu checkout'a diğer servisler alınmadı. Birleşik çalışma için ekip kendi feature branch’lerini ve ortak entegrasyon hedefini koordine eder.

Önceki yerel doğrulamada **57/57 otomatik test** geçti (49 backend, 8 frontend). 16 Aralık 2026 tarihli güncel kaynak kopyasında frontend **15/15 test**, production build ve npm audit başarılı oldu; 49/49 backend testi de başarılı oldu. Genel toplam 64/64. Reservation imajı oluşturuldu, container healthy oldu ve Docker üzerinden Swagger kontrol edildi. Ortak Compose, gerçek servislerle uçtan uca entegrasyon ve RabbitMQ ile gerçek fatura üretimi açık. Logo ve ikonların son tasarımı ekipçe kararlaştırılacak.

Referanslar, hocanın *COMP301 Smart EV Charging Network Semester Project Description (Fall 2026)* yönergesi ve takımın *COMP301 Teknik El Kitabı*dır. Bu belgeler entegrasyon hedeflerini, güncel kaynak ise burada yer alan uygulanmış davranışı belirler.

## AI katkısı

OpenAI Codex, Reservation Service değişikliklerinin, regresyon testlerinin, Swagger ve Docker yapılandırmasının, frontend ve mock akışlarının, güvenlik yapılandırmasının ve dokümantasyonun hazırlanmasına destek verdi. Temsili istasyon görselleri OpenAI ImageGen ile oluşturuldu. Ekip değişiklikleri incelemekten, davranışı açıklayabilmekten ve teslimi doğrulamaktan sorumludur. Yerel test ve container sonuçları kullanıcı tarafından sağlanmıştır.
