# M5 — Containerization, CI ve dağıtım

## 1. Ortak yerel dağıtım

Hocanın proje belgesi §7.1, §7.2, §7.3, §10 (M5) ve §14 esas alınmıştır. Dört bağımsız iş servisi ve Gateway/Auth için Dockerfile'lar; beş PostgreSQL ve RabbitMQ için ortak `compose.yaml` vardır. React istemcisi yerel Vite üzerinden API Gateway'e erişir. Tüm backend portları yalnızca loopback üzerinde yayınlanır; veritabanları ile RabbitMQ Docker ağı içinde erişilir.

[Entegrasyon rehberi](integration-runbook.md) gerekli araçları, RSA anahtar üretimini, ortam değişkenlerini, başlatma ve güvenli durdurmayı açıklamaktadır. Git çalışma dizini repository köküdür. İlk kurulumda, mevcut ortam dosyasını koruyarak:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\init-integration.ps1
docker compose --env-file .env.integration config --quiet
docker compose --env-file .env.integration up -d --build
docker compose --env-file .env.integration ps
```

İmajlar Dockerfile'lardan yerel olarak derlenir; herhangi bir container registry'ye yayınlanmaz. Compose verileri isimli volume'larda korur. Yeni ortamda ayrı PowerShell ekranında frontend başlatılır:

```powershell
cd frontend
$env:VITE_API_MODE = 'real'
$env:VITE_ENABLE_API_MOCKS = 'false'
$env:VITE_API_BASE_URL = 'http://localhost:8080'
npm.cmd ci
npm.cmd run dev
```

Demo: http://localhost:5173 (yalnızca çalıştırılan bilgisayarda); Gateway health: http://localhost:8080/actuator/health. Gerçek şarj ve gerçek ödeme kullanılmaz. Yeni bir demo kullanıcısı oluşturulabilir. Örnek kullanıcı akışı ve test kanıtları [sistem test raporundadır](system-test-report.md). Durdurmak için Vite terminalinde Ctrl+C ve repo kökünde `docker compose --env-file .env.integration down`. Veri silen `down -v` kullanılmaz.

## 2. GitHub Actions

`.github/workflows/charging-billing.yml` dosyası entegrasyon branch'ında ekip çapında **Watway CI** workflow'una genişletilmiştir; Sude'nin orijinal feature branch'ı değiştirilmez. Push ile integration/watway ve main, bu branch'ları hedefleyen pull request'lerde çalışır. Standart ubuntu-24.04 runner, Java 21, Node 26.14.0, Docker, runner üzerinde kurulu Maven ve Python kullanılır. Java 21 proje hedefi, Node sürümü yerel doğrulamada kullanılan sürümdür.

Workflow ortak `scripts/run_regression.py --system-maven` çalıştırarak beş backend'in bağımsız PostgreSQL test veritabanlarıyla Maven clean verify adımını ve frontend kurulum, transport, Vitest, production build, audit adımlarını yürütür. Geçici veritabanı ve RSA test anahtarları sadece runner'da üretilir. Gerçek entegrasyon parolaları gerekli değildir. GitHub workflow izinleri yalnızca contents: read; registry push veya cloud deploy adımı yoktur. CI hataları işin başarısız olmasıyla görünür. Yerel gerçek RabbitMQ ve uçtan uca testler ayrı çalıştırılmıştır; bu CI job'ı onların yerine geçmez.

Doğrulama: integration/watway branch'ına gönderimden sonra GitHub Actions ekranında Watway CI, commit SHA ve adım sonuçları incelenmelidir. İlk çalıştırmada (#3, commit 25291ff) beş backend için Maven Wrapper ZIP indirme hatası alındı; backend testleri başlamadı. PostgreSQL hazırlığı ile frontend 15/15, build ve audit başarılıydı. CI, önceden kurulu Maven kullanımına geçirildi; yerel varsayılan Maven Wrapper değişmedi. Düzeltilmiş workflow #4 (commit 57cbf28, 16 Aralık 2026) başarılıdır: workflow yaklaşık 2 dakika 7 saniye, regression job yaklaşık 2 dakika 3 saniye sürmüş, tüm job adımları yeşildir. Kullanıcının paylaştığı CI ekranı ve logu bu sonucu doğrular. [M6 CI #5 (e418a70)](https://github.com/ece-alankaya/smart-ev-charging-network/actions/runs/49867911343) 16 Aralık 2026'da 2 dakika 12 saniyede başarıyla tamamlandı: Station 7/7, beş backend modülü toplam 74/74, frontend toplam 15/15, toplam 89/89. Production build ve audit adımları da başarılıdır. Çalıştırmadan önce repository görünürlüğü ve hesap kullanım koşulları kontrol edilir. Standart hosted runner public repository'de ücretsizdir; private repository'de dahil kullanım aşılırsa ücret oluşabilir. Hesapta ücretli aşım riski varsa çalıştırmayın. Sırf CI için repo görünürlüğü değiştirilmez. Concurrency ve 40 dakikalık job timeout gereksiz tekrar kullanımını sınırlar; bunlar fatura garantisi değildir.

## 3. Ücretsiz kaynaklar ve sınırlar

| Kaynak / sağlayıcı | Kullanım | Sınır / erişim |
|---|---|---|
| GitHub | Takım kod deposu, GitHub Actions | Standart public hosted runner ücretsiz; private için hesap planı ve dahil kullanım kontrol edilmeli. CI #4 ve #5 başarılı (public repository). |
| Yerel Docker Desktop / Docker Compose | 5 uygulama, 5 PostgreSQL, 1 RabbitMQ | Yerel makinenin RAM/disk/CPU kapasitesi ve uygun Docker kullanım koşulları; cihaz açıkken kullanılabilir. |
| Yerel Node.js/Vite | React erişimi | Port 5173; bilgisayar açıkken erişilebilir. |
| Azure Container Apps (incelenen seçenek, kullanılmadı) | Olası hosted Spring Boot dağıtımı | Consumption ücretsiz aylık abonelik kotası sınırsız değildir; aşım, ilişkili altyapı, veritabanı ve diğer kaynaklar ücretli olabilir. Öğrenci hesabına uygun tamamen ücretsiz kurulum doğrulanmadı. |
| Hosted PostgreSQL, RabbitMQ, registry ve frontend | Kullanılmadı | Bu bileşenler için uygun tamamen ücretsiz plan ve hesap koşulları ayrıca doğrulanmadan kaynak açılmaz. |

Azure veya başka bir sağlayıcıda ücretli kaynak oluşturulmadı. Ücretsiz tam sistem hosting uygunluğu henüz doğrulanmadığından, hocanın §7.3 ve M5'teki yerel fallback yolu uygulanmıştır. Public hosted demo URL'si yoktur. Yerel demo adresleri yukarıdadır. Ücretsiz hosted seçenek seçilirse uygunluk, kota, sleep/idle, storage, hesap gereksinimi ve maliyet riski önceden doğrulanmalıdır; hosting seçimi ve erişim URL'leri bu belgeye ancak gerçek kurulumdan sonra eklenir.

Resmi referanslar (16 Aralık 2026 kontrolü):
- GitHub Actions maliyet ve kullanım: https://docs.github.com/en/actions/concepts/billing-and-usage
- Azure Container Apps maliyet: https://learn.microsoft.com/azure/container-apps/billing
- Azure ücretsiz hizmetler ve uygunluk: https://azure.microsoft.com/en-us/pricing/free-services/

## 4. Durum ve sınırlar

- Yerel Compose: doğrulandı; beş uygulama, beş veritabanı ve RabbitMQ çalıştı.
- Gerçek frontend, uçtan uca akış ve broker kurtarma: doğrulandı.
- Ortak yerel regresyon: 87/87 (backend ve ayrı frontend çalıştırmaları).
- GitHub Actions: #3 Maven indirme hatasıyla başarısız; düzeltme sonrası #4 başarılı (57cbf28); M6 #5 (e418a70) başarılı, 89/89 otomatik test.
- Hosted deployment: henüz yok; doğrulanmış yerel dağıtım mevcut.

- Ubuntu 24.04 runner araç envanteri: https://github.com/actions/runner-images/blob/main/images/ubuntu/Ubuntu2404-Readme.md
