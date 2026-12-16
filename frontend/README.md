# Watway frontend

Tek React uygulaması, Vite geliştirme sunucusu ve React Router kullanır. Ortak API istemcisi Gateway’e yönelir. Feature modülleri `src/features/`, mock senaryoları `src/mocks/`, ortak tasarım ve gezinme `src/components/` ve `src/styles/` altındadır.

## PowerShell 5.1 kurulumu

Node.js 22.22 veya üzeri gerekiyor. Güncel paketler `package.json` ile `package-lock.json` içinde sabitlenmiştir. Bu checkout React ve React DOM 19.2.7, React Router DOM 7.18.7, Vite 7.3.8, MSW 2.12.7 ve Vitest 4.1.12 kullanır.

```powershell
Set-Location .\frontend
npm.cmd ci
if (-not (Test-Path .env.local)) { Copy-Item .env.example .env.local }
npm.cmd run dev
```

Vite adresi `http://localhost:5173`. `predev` adımı yerel MSW worker dosyasını üretir. Mevcut `.env.local` dosyasını düzenledikten sonra Vite’ı yeniden başlat.

## Modlar

| Ayar | Mock demo | Gerçek API |
|---|---|---|
| `VITE_API_MODE` | `mock` | `real` |
| `VITE_ENABLE_API_MOCKS` | `true` | `false` |
| `VITE_API_BASE_URL` | Varsayılan `http://localhost:8080` yerel demo için uygun | Erişilebilir Gateway adresi |
| `VITE_MOCK_SCENARIO` | İsteğe bağlı `station-503` veya `station-timeout` | Kullanılmaz |

Mock modu yalnızca geliştirmede açılır. MSW, browser worker ile Gateway isteklerini yakalar. Kayıtlar ve oturum bellektedir ve sayfa yenilenince temizlenir. Production build gerçek Gateway kullanır. `VITE_*` değişkenleri istemciye görünür, bu alana anahtar veya parola koyma.

## Kullanım

1. **Register / Login.** Mock modunda sentetik e-posta ve 8–72 UTF-8 baytlık deneme parolasıyla kayıt ol, ardından giriş yap. Logout oturumu temizler.
2. **Overview ve Stations.** Rezervasyonları, şarj oturumlarını ve faturaları özetle. Konum, konnektör ve minimum güçle istasyonları filtrele. Ayrıntıda teknik durumu ve şarj noktalarını gör.
3. **Reservations.** Nokta seç, yerel tarih ve saat gir, aralığı kontrol et ve rezervasyon oluştur. Geçmiş ve ayrıntıdan iptal edebilirsin. Teknik kullanılabilirlik ile zaman aralığı müsaitliği ayrı kontrollerdir.
4. **Charging.** Rezervasyon penceresi açıldığında başlat, oturum durumunu izle ve durdur.
   Bekleyen işlemlerde otomatik durum kontrolü en fazla 15 takip okuması yapar (varsayılan aralık 2 saniye; daha uzun Retry-After dikkate alınır). Duraklatılmış kontroller elle yeniden başlatılabilir.
5. **Billing.** Şarj tamamlandıktan sonra fatura hazır olana kadar bekle. Sonucu görüntüle ve simüle ödeme yap.

Bearer JWT bellekte tutulur. Yenileme, logout ve mevcut token ile alınan 401 oturumu temizler. 403 erişim hatası gösterir. Kullanıcı istekleri gerçek modda Gateway’e gider. Frontend dahili servis anahtarı taşımaz.

Stations kartlarındaki yerel JPEG ve WebP görseller yapay zekâyla üretilmiş kurgusal istasyon temsilleridir. [Görsel kaynakları](src/assets/stations/SOURCES.md). Logo ve ikonların son görünümü grup kararıyla belirlenecek.

## Test ve build

```powershell
node --test tests/transport.node.js
npm.cmd test
npm.cmd run build
npm.cmd audit
```

Production çıktı dizini `dist/`. 16 Aralık 2026 tarihli kaynak kopyasında Node 5/5, Vitest 10/10, build ve npm audit (0 açık) başarılı oldu. Gerçek servislerle uçtan uca çalışma henüz doğrulanmadı. [Güncel test raporu](../docs/reservation-test-report.md).

[Mevcut frontend entegrasyon rehberi](frontend-integration-guide.md) route eşlemeleri ve ekip görevleri için korunmuştur. Güncel sürümler için manifest ve bu README, sonuçlar için güncel test raporu esas alınır.
