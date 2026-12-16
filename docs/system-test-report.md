# M4 — Ortak sistem testleri

## M3 yerel çalışma kanıtları (16 Aralık 2026)

Kullanıcının bilgisayarındaki Docker Compose çalıştırmasında beş backend imajı derlendi ve 11 container healthy oldu. 8080 portunu kullanan Oracle XE Listener geçici durduruldu; belge ve Compose'daki 8080 portu korundu. Yerel ortam scripti ilk çalıştırmada eksik değişken yazdığı için düzeltildi ve 17 değişken ile Compose config doğrulandı.

Tarayıcıda gerçek modda Auth, Station, Reservation, Charging ve Billing ekranları çalıştı. Reservation #1 süresi dolunca EXPIRED göründü. Reservation #2 point 105 için 17:40–18:10 aralığında CONFIRMED oldu; oturum #1 ACTIVE oldu, durduruldu, fatura #1 UNPAID ve ardından PAID olarak gösterildi. Enerji 1,45 kWh, fiyat 11 TRY/kWh, fatura 15,95 TRY; hesap uyuşuyor. Fiziksel şarj ve ödeme simüle, servisler ve veritabanları gerçek. Bu sonuçlar kullanıcı tarafından sağlanan terminal çıktıları ve ekran görüntülerine dayanır.

## M4 tekrar edilebilir yerel kabul testleri

Repository kökünde çalışan 11 container ve Python 3 gerekir. Testler yeni sentetik kullanıcı, rezervasyon, şarj ve ödeme kayıtları oluşturur. Ayrı entegrasyon volume'larını kullanır; silme işlemi yapmaz. Test süresince başka bir kullanıcı aynı yerel sistemi kullanmamalıdır.

```powershell
py -3 scripts/system_integration_test.py
py -3 scripts/system_integration_test.py --broker-outage
```

İlk senaryo Gateway üzerinden JWT, kullanıcı sahipliği, dahili yolların engellenmesi, çakışma, idempotent rezervasyon/şarj, uçtan uca fatura ve ödeme ile olay/ödeme kayıtlarını kontrol eder. İkinci senaryo aynı akış sırasında yalnızca entegrasyon RabbitMQ container'ını geçici durdurur, tamamlanmış şarj için PENDING outbox ve henüz oluşmamış faturayı doğrular, broker'ı yeniden başlatır ve aynı olayın tüketilip tek ödemenin kaydedilmesini kontrol eder. Hata durumunda broker yeniden başlatılır. Zorla terminal kapatılırsa elle `docker compose --env-file .env.integration start rabbitmq` çalıştırın.

## Sonuçlar

| Kontrol | Durum |
|---|---|
| M3 canlı arayüz akışı | Başarılı (kullanıcı ekran görüntüleri) |
| M4 otomatik normal senaryo | Başarılı — rezervasyon #3, oturum #2, fatura #2: 3,85 TRY, PAID; 409, 403, idempotency, tek ödeme, eşleşen event ID |
| M4 RabbitMQ kesinti/kurtarma | Başarılı — rezervasyon #4, oturum #3; broker kapalıyken COMPLETED ve PENDING outbox, fatura 404; yeniden başlatma sonrası fatura #3: 4,20 TRY, PAID, eşleşen event ID |
| Birleşik backend ve frontend regresyonu | Başarılı (ayrı yeniden çalıştırmalar dahil): 87/87 test, build başarılı, npm audit 0 güvenlik açığı |
| Ortak CI | İlk çalışma #3: backend Maven dağıtım indirme hatası nedeniyle başlamadı; frontend 15/15, build ve audit başarılı. Düzeltme sonrası #4 (57cbf28) ve M6 #5 (e418a70) başarılı. Son CI regresyonu 89/89. |

M4 sonuçlarına yalnızca gerçek çalıştırma çıktıları işlenecektir. Önceki bireysel test raporları geçmiş kanıt olarak korunur.

## M3 veritabanı doğrulaması

16 Aralık 2026 kullanıcı terminal çıktısında Reservation DB'de #1 EXPIRED, #2 COMPLETED ve charging_session_id=1; Charging DB'de oturum #1 reservation_id=2, COMPLETED ve 1.450 kWh; Billing DB'de fatura #1 session_id=1, 15.95 TRY ve PAID doğrulandı.

## Birleşik regresyon

```powershell
py -3 scripts/run_regression.py
```

Bunun için Docker, Python 3, Java (21 hedefi), Maven Wrapper ve Node/npm gerekir. Script benzersiz adlı, loopback 55432 portunu kullanan geçici PostgreSQL container'ında her backend modülü için ayrı test veritabanı oluşturur. Test bitince sadece kendi container'ını durdurur ve geçici test anahtarlarını kaldırır. Entegrasyon ve önceki kişisel veritabanlarına bağlanmaz. Beş Maven Wrapper test paketi, Node transport, Vitest, Vite build ve npm audit çalıştırılır. Sonuçlar ayrı ayrı raporlanır; herhangi bir test hatası veya skip başarısız olarak bildirilir. Port çakışmasında `--db-port 55433` gibi başka boş bir loopback portu seçilebilir. Test şifreleri ve anahtarlar ekrana basılmaz.

### 16 Aralık 2026 — gerçek regresyon sonuçları

| Modül / test paketi | Test | Başarılı | Hata / failure | Skip |
|---|---:|---:|---:|---:|
| API Gateway | 4 | 4 | 0 | 0 |
| Station Service | 5 | 5 | 0 | 0 |
| Reservation Service | 49 | 49 | 0 | 0 |
| Charging Service | 9 | 9 | 0 | 0 |
| Billing Service | 5 | 5 | 0 | 0 |
| Frontend transport (Node) | 5 | 5 | 0 | 0 |
| Frontend (Vitest) | 10 | 10 | 0 | 0 |
| Toplam | 87 | 87 | 0 | 0 |

Beş backend modülünde Maven BUILD SUCCESS alındı. Regression scriptinin ilk frontend adımı Windows'ta açık Vite/esbuild işlemlerinin kilitlediği dosyalar nedeniyle npm ci EPERM ile başarısız oldu. Bu kod/test hatası değildir; yalnızca ilgili Vite ve esbuild işlemleri kapatıldı. Ardından aynı kaynak ağacında npm ci, Node transport (5/5), Vitest (10/10), Vite production build ve npm audit ayrı ayrı başarıyla çalıştırıldı. Audit çalıştırıldığı anda 0 bilinen güvenlik açığı raporladı. Vite ve Node uyarıları build veya testleri engellemedi. **87/87**, bu backend ve frontend çalıştırmalarının toplamıdır; ilk script çalıştırmasının tamamı başarılı olarak gösterilmemektedir. İki gerçek uçtan uca senaryo yukarıda ayrıca raporlanmıştır.

Windows'ta regresyon öncesi Vite terminalini Ctrl+C ile durdurun; npm ci çalışırken proje dosyalarını kullanan başka Node işlemi kalmamalıdır. Gerekirse frontend klasöründe aşağıdaki kontrolleri ayrı çalıştırın:

```powershell
npm.cmd ci
node --test tests/transport.node.js
npm.cmd test
npm.cmd run build
npm.cmd audit
```

Sınırlar: testler örnek veri ve simüle şarj/ödeme kullanır; üretim yükü, fiziksel donanım ve gerçek ödeme test edilmemiştir. CI sonucu, hosted deployment ve gelecekteki bağımlılık güvenliği için yerel sonuçlar kanıt olarak sunulamaz.

### İlk GitHub Actions doğrulaması (#3, commit 25291ff)

GitHub Actions run 49829770455, 16 Aralık 2026: Java 21 kurulumu, Docker PostgreSQL ve beş test veritabanı oluşturma başarılı. Beş Maven Wrapper çağrısında Maven 3.10.2 dağıtım ZIP'i wget ile indirilemedi; backend test sayısı sıfır ve job başarısızdır. Node transport 5/5, Vitest 10/10, frontend production build ve npm audit (0 güvenlik açığı) CI ortamında başarıyla tamamlandı. Bu yüzden bütün CI başarılı olarak raporlanamaz. GitHub runner'ın kurulu Maven'ı seçen `--system-maven` seçeneği eklendi; testlerin kapsamı, clean verify ve skip/failure kontrolleri korunmuştur. Windows için varsayılan Maven Wrapper akışı değişmemiştir. Yeni workflow sonucu ayrıca kaydedilecektir.

CI logu: https://github.com/ece-alankaya/smart-ev-charging-network/actions/runs/49829770455

### M5 GitHub Actions doğrulaması (#4, commit 57cbf28)

16 Aralık 2026: kullanıcı tarafından paylaşılan GitHub Actions ekran görüntülerinde Watway CI #4 ve Five backend modules and React regression job'ı başarılıdır. Workflow toplam 2m 7s; job 2m 3s; tüm modülleri build/test adımı 1m 32s. Önceden kurulu Maven doğrulaması ve regresyon adımı geçti. Paylaşılan log parçasında API Gateway 4/4 ve BUILD SUCCESS görüldü. Tüm CI job'ı başarılıdır; CI'daki ayrıntılı test sayıları paylaşılmadığından **87/87 sayısı önceki doğrulanmış yerel toplamı** ifade eder, ayrı CI toplamı iddia edilmemektedir.

### M6 ek Station unit testleri — doğrulandı

StationControllerUnitTest iki yeni JUnit 5/Mockito birim testi içerir: connector ve availability koşullarının aynı charging point üzerinde sağlanması, geçersiz filtrelerin repository erişiminden önce reddedilmesi. Spring veya DB başlatmadan controller filtreleme davranışını sınar. Mevcut beş Station entegrasyon testi korunur; üretim kodu değişmedi. 16 Aralık 2026'da GitHub Actions #5, Station Service için 7/7 test ile başarıyla tamamlandı; iki ek test de doğrulanmış oldu.

### M6 son CI regresyonu — 16 Aralık 2026

[Watway CI run #5 (e418a70)](https://github.com/ece-alankaya/smart-ev-charging-network/actions/runs/49867911343), integration/watway: başarıyla tamamlandı. Workflow 2m 12s, regression job 2m 8s. Kullanıcının sağladığı CI ekran görüntüleri ve REGRESSION SUMMARY çıktısı tüm adımların başarılı olduğunu gösterir.

| Modül / test paketi | Test | Başarılı |
|---|---:|---:|
| API Gateway | 4 | 4 |
| Station Service | 7 | 7 |
| Reservation Service | 49 | 49 |
| Charging Service | 9 | 9 |
| Billing Service | 5 | 5 |
| Frontend transport (Node) | 5 | 5 |
| Frontend (Vitest) | 10 | 10 |
| Toplam | 89 | 89 |

Backend toplamı 74; beş Maven modülünde failures=0, errors=0, skipped=0. Node transport adımı PASS (değişmeyen test dosyasında 5 test); Vitest CI özetinde 2/2 test dosyası ve 10/10 test. npm ci, Vite production build ve npm audit PASS. CI özeti `PASS: ALL MODULES AND FRONTEND` ile sonlandı. Önceki yerel çalıştırmada audit 0 açıklık bildirmiştir; sonraki audit için PASS durumu dışında ayrıntılı sayı iddia edilmez. 87/87 önceki yerel sonuç, 89/89 son CI sonucu; normal uçtan uca senaryo ve RabbitMQ kurtarma senaryosu ayrı yerel kabul testleridir, 89 test sayısına eklenmemiştir.
