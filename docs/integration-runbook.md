# Watway — M3 yerel entegrasyon rehberi

Bu belgede ortak backend ortamının ilk çalıştırması yer alır. Var olan bağımsız test ve geliştirme veritabanları silinmez, eski container'ların volume'ları kullanılmaz. Bütün çalışma `integration/watway` branch'inde yapılır. Öğretim elemanının proje kapsamı korunur: dört iş mikroservisi, Gateway/Auth, REST, RabbitMQ, JWT, bağımsız PostgreSQL ve ortak Docker Compose.

## 1. Ön koşullar

Windows PowerShell 5.1, Git for Windows, Docker Desktop (Linux container modu), Node.js ve npm. Git çalışma dizini repository kökü olmalıdır. Docker çalışıyor olmalıdır.

```powershell
git branch --show-current
# Beklenen: integration/watway
docker ps --format '{{.Names}} {{.Ports}}'
```

8080–8084 ve frontend için 5173 portları boş olmalıdır. Eski `reservation-service-local` çalışıyorsa yalnızca o container'ı gerektiğinde `docker stop reservation-service-local` ile durdurun. Mevcut `reservation-postgres` 5432 portunda çalışmaya devam edebilir: ortak PostgreSQL sunucuları host'a port yayınlamaz. Başka bir projeye ait container veya volume'ları silmeyin.

## 2. Yerel anahtarlar ve sırlar

Aşağıdaki komut yalnızca entegrasyon kullanımına özel RSA anahtar çifti ve ayrı rastgele veritabanı/broker/servis parolaları oluşturur. Dosyalar Git dışında tutulur. Mevcut `.env.integration` varsa tekrar oluşturmayın; aksi halde eski volume'ların parolalarıyla uyuşmazlık doğabilir.

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\init-integration.ps1
git check-ignore .env.integration local-keys/integration/private.pem
docker compose --env-file .env.integration config --quiet
```

`config --quiet` sırrı ekrana dökmeden yapılandırmayı doğrular. `.env.integration` veya private key içeriğini paylaşmayın. Gateway özel anahtarı ve public key'i; diğer servisler yalnızca public key'i salt okunur bağlar. Servis anahtarları tarayıcıya verilmez.

## 3. Backend'i başlatma

```powershell
docker compose --env-file .env.integration up -d --build
docker compose --env-file .env.integration ps
```

İlk image derlemesi Maven ve Docker indirmelerine ihtiyaç duyar. Beş uygulama, beş bağımsız PostgreSQL ve RabbitMQ olmak üzere 11 container beklenir. Proje adı `watway-integration`, veri volume'ları bu projeye aittir. Tüm uygulamalar sağlıklı oluncaya kadar bekleyin. Başarısızlıkta ilgili servisin logunu inceleyin; secret içeriklerini paylaşmayın.

```powershell
docker compose --env-file .env.integration logs --tail 100 api-gateway
```

| Bileşen | Host adresi (yerel) |
|---|---|
| Gateway/Auth | http://localhost:8080/actuator/health |
| Station | http://localhost:8081/actuator/health |
| Reservation | http://localhost:8082/actuator/health |
| Charging | http://localhost:8083/actuator/health/readiness |
| Billing | http://localhost:8084/actuator/health/readiness |

```powershell
Invoke-RestMethod http://localhost:8080/actuator/health
Invoke-RestMethod http://localhost:8080/api/stations
```

İkinci çağrı Gateway'den Station'a gerçek yönlendirmeyi sınar. Tüm health endpoint'lerinin UP olması yalnızca başlangıç kontrolüdür. Kullanıcı akışı ayrıca doğrulanmalıdır. Swagger, mevcut servislerde doğrudan servis portundan açılır; dahili servis API'leri Gateway'den ulaşılamaz. Örneğin Reservation `http://localhost:8082/swagger-ui/index.html`.

## 4. Gerçek frontend

Ayrı PowerShell oturumunda repository kökünden:

```powershell
cd frontend
$env:VITE_API_MODE = 'real'
$env:VITE_ENABLE_API_MOCKS = 'false'
$env:VITE_API_BASE_URL = 'http://localhost:8080'
npm.cmd ci
npm.cmd run dev
```

Bu oturumdaki değişkenler mevcut `.env.local` mock ayarlarını geçersiz kılar. Vite'ın predev MSW kurulum adımı worker dosyasını hazırlayabilir; `real` modda istekler MSW ile işlenmez. http://localhost:5173 üzerinden yeni bir test hesabıyla giriş yapın. Tarayıcıda Station listesini, müsaitliği, rezervasyon, şarj, faturanın asenkron oluşması ve simüle ödemeyi deneyin. Test sonucu ve hata varsa gerçek HTTP durumunu kaydedin. Gateway, dış istemciden gelen `X-Service-Key` başlığını siler ve servisler arası uçları engeller.

## 5. Güvenli durdurma

Frontend terminalinde Ctrl+C. Repository kökünde:

```powershell
docker compose --env-file .env.integration down
```

Named volume'lar korunur. `down -v`, `prune` veya başka Docker projelerini silen komutlar bu akışın parçası değildir.

## Doğrulama sınırları

16 Aralık 2026'da yerel Docker build ve health kontrolleri, JWT/REST iş akışı, RabbitMQ üzerinden fatura ve ödeme; ayrıca normal ve broker kesintili sistem testleri doğrulandı. Ayrıntılar [sistem test raporunda](system-test-report.md). Bu rehberin kendisi çalıştırma talimatıdır. CI/dağıtım durumu [dağıtım rehberinde](deployment.md) belirtilir.

Windows'ta 8080 portu OracleXETNSListener tarafından kullanılıyorsa ve Oracle o anda gerekli değilse, yönetici PowerShell'de `Stop-Service -Name OracleXETNSListener` ile geçici durdurulabilir. Önce port sahibi doğrulanmalıdır. Servisin başlangıç türü değiştirilmez. Watway'i durdurduktan sonra gerekirse `Start-Service -Name OracleXETNSListener` ile geri başlatın. Regresyon için npm ci çalıştırmadan önce açık Vite terminalini durdurun.
