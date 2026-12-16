# Charging ve Billing test raporu

> Bu belge bireysel geliştirme ve sözleşme geçmişini korur; önceki aşamaların durum ifadeleri tarihsel niteliktedir. Ortak entegrasyonun güncel çalıştırma ve test sonuçları için [entegrasyon rehberi](integration-runbook.md), [sistem test raporu](system-test-report.md) ve [System Design Document](system-design-document.md) esas alınır.

Java 21 hedefiyle iki Maven paketi başarılı. Java 21 doğrulamasında Charging tarafında 9, Billing tarafında 5 test geçti. PostgreSQL 17.12 doğrulaması yerel JDK 27 çalışma zamanı ve Java 21 derleme hedefiyle yapıldı: Charging tarafında 9, Billing tarafında 5 test geçti; iki Flyway migration'ı başarıyla uygulandı.

| Kontrol | Sonuç |
|---|---|
| Enerji ve ücret hesabı, UUID giriş biçimi | Geçti |
| Reservation REST yolları, servis anahtarı, JWT iletimi ve hata kodu | Yerel HTTP test sunucusuyla geçti |
| Charging HTTP 201, kimliksiz 401 ve yabancı kullanıcı 403 | Spring Boot ve gerçek PostgreSQL ile geçti |
| İki eşzamanlı başlatma ve kayıp start yanıtında CLAIMED / ABORTED | Gerçek PostgreSQL ve Reservation taklidiyle geçti |
| Reservation tamamlamasında 503, ardından recovery, sabit ölçüm ve tek outbox kaydı | Gerçek PostgreSQL ve Reservation taklidiyle geçti |
| Broker bağlantı hatasında PENDING, onay sonrası PUBLISHED ve sabit event ID | Gerçek PostgreSQL ve RabbitTemplate taklidiyle geçti |
| Eşdeğer mesaj tekrarları, çelişkili mesajlar, iki eşzamanlı ödeme ve faturada sahiplik | Gerçek PostgreSQL ile geçti |
| Geçersiz mesaj reject, geçici DB hatasında üç deneme ve commit sonrasında ACK | RabbitMQ Channel taklidiyle geçti |
| Ekip React arayüzü | 4 API taşıma testi ve 4 Vitest testi geçti. Vite üretim derlemesi başarılı. |

PostgreSQL testlerini etkinleştirmek için `RUN_POSTGRES_TESTS=true`, `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `RABBITMQ_USERNAME` ve `RABBITMQ_PASSWORD` verip ilgili modülde `mvn test` çalıştır. `DB_URL` iki modül için ayrı, temiz test veritabanlarına işaret etmeli. Bu testler broker bağlantısını devre dışı bırakır veya taklit eder.

## Canlı Docker Compose testi

Canlı Gateway → Station → Reservation → Charging → RabbitMQ → Billing akışı başarılı. Gateway üzerinden test kullanıcısı kaydedildi ve giriş yapıldı. Station nokta 101 için rezervasyon 2 oluşturuldu. Charging, oturum 2'yi tamamladı ve Reservation durumunu COMPLETED olarak bıraktı. RabbitMQ, Charging'in yayınladığı olayı Billing'e iletti. Billing, 0,14 TRY tutarında fatura 2'yi oluşturdu. İki eşzamanlı ödeme isteği ve sonraki tekrar aynı PAID yanıtını döndürdü. PostgreSQL'de tek ödeme satırı doğrulandı.

Charging outbox tablosundaki PUBLISHED olay kimliği ile Billing'in işlediği olay kimliği aynıydı. Ana kuyrukta bir aktif tüketici, sıfır bekleyen ve sıfır onaysız mesaj vardı. Hata kuyruğu boştu.

Canlı testte Charging'in Spring Boot RestClient bağımlılığı tamamlandı ve Charging, eksik bağımlılık eklendikten sonra yeniden doğrulandı. Ekip dallarındaki Station, Reservation ve Gateway ayrı bir test klasöründen derlendi. Gateway rotaları, kullanılan Spring Cloud sürümünün `spring.cloud.gateway.server.webmvc.routes` ayarına geçici test yapılandırmasıyla taşındı. Ortak Gateway dağıtımında ekip aynı düzeltmeyi uygulamalı. React arayüzü ayrı derleme ve otomatik testlerle doğrulandı. Canlı akış HTTP API'leri üzerinden çalıştırıldı.

## Görev kontrolü

Charging ve Billing bağımsız Spring Boot uygulamaları. PostgreSQL şemaları, JWT korumalı REST uçları, Reservation doğrulaması, RabbitMQ yayınlama/tüketme, ödeme simülasyonu ve iki servisin Docker imajları bu dalda bulunuyor. OpenAPI sözleşmeleri `contracts/openapi/` altında. GitHub Actions iş akışı iki modülün Maven ve PostgreSQL testlerini çalıştırıyor.

Charging ve Billing React ekranları ekibin Reservation dalında mevcut. Aynı API yollarını kullandıkları doğrulandı. Ortak Compose, Gateway rotalarının ekip dalına taşınması, arayüzün canlı ortamda tarayıcıdan provası, ortak CI ve sunum ekibin birleştirme adımında tamamlanacak.

## Canlı arıza testi

RabbitMQ kapalıyken şarjı durdurma işlemi HTTP 200 verdi, oturum COMPLETED durumuna geçti ve outbox kaydı PENDING kaldı. Bu sırada fatura sorgusu HTTP 404 verdi. RabbitMQ yeniden başladığında aynı olay PUBLISHED durumuna geçti ve Billing tek fatura oluşturdu.

Geçerli olay broker üzerinden ikinci kez gönderildiğinde fatura ve işlenen olay satırı sayısı bir kaldı. Geçersiz mesaj `billing.charging-completed.dlq` kuyruğuna ulaştı.
