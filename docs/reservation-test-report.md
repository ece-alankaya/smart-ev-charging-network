# Reservation Service ve Watway test raporu

> Bu belge bireysel geliştirme ve sözleşme geçmişini korur; önceki aşamaların durum ifadeleri tarihsel niteliktedir. Ortak entegrasyonun güncel çalıştırma ve test sonuçları için [entegrasyon rehberi](integration-runbook.md), [sistem test raporu](system-test-report.md) ve [System Design Document](system-design-document.md) esas alınır.

Java 21.0.11, Spring Boot 4.0.10, Springdoc 3.0.3 ve PostgreSQL 17.12 ile yerel doğrulama. Backend paketi ayrı reservation_test_db üzerinde çalıştırıldı.

## Entegrasyon öncesi son kaynak kopyası · 16 Aralık 2026

Can'ın güncel Station arşivindeki seed, DTO ve Gateway kaynakları ile Sude'nin güncel Charging/Billing arşivi karşılaştırıldı. Sadece Reservation branch'inin frontend ve belgeleri güncellendi. Reservation Java kaynakları, migration'lar, backend testleri ve bağımlılık kilit dosyası değişmedi.

| Kontrol | Bu turdaki sonuç |
|---|---|
| Node transport/fixture testleri | 5/5 |
| Vitest/RTL/MSW | 10/10 |
| Frontend toplam | 15/15; backend ile genel toplam 64/64 |
| Production build | Başarılı (React Router'ın mevcut `use client` uyarıları devam ediyor) |
| npm audit | 0 vulnerability |
| Backend Maven Wrapper | 49/49 - BUILD SUCCESS, 29.681 saniye |
| PostgreSQL / Docker | Yerel reservation_test_db üzerinde 49 test başarılı |
| Gerçek servisler / tarayıcı | Yeni sürümün gerçek sistem akışı ve görsel tarayıcı önizlemesi henüz doğrulanmadı |

## Son yerel doğrulama (önceki sürüm)

Aşağıdaki sonuçlar **kullanıcı tarafından sağlanan yerel doğrulama sonuçlarıdır**. Dokümantasyon oturumunda testler, build, audit ve container kontrolleri yeniden çalıştırılmadı.

| Kontrol | Bildirilen yerel sonuç |
|---|---|
| Backend son regresyon | **6 Aralık 2026, 01:09** (Europe/Istanbul), toplam **47.888 saniye** |
| Reservation Service Maven Wrapper | **49 test**, 0 failures, 0 errors, 0 skipped |
| Frontend Node transport / Vitest | **4/4** ve **4/4** |
| Toplam otomatik test | **57/57** |
| Frontend production build | Başarılı |
| Son npm audit | **0 vulnerabilities** |
| Tarayıcı mock akışları | Başarılı. Rezervasyon iptali ve overlap kontrolü ayrıca geçti |
| Mobil Stations | **390 px** görünüm başarılı |
| Docker image build | Başarılı, **90.5 saniye**, image ID `8809a489ddcd` |
| Container başlangıcı | **17.438 saniye** |
| Docker Healthcheck / Actuator | `healthy` / `UP` |
| Docker üzerinden Swagger | **9 endpoint**, **7 DTO şeması** doğrulandı |
| JWT public key mount | `RW=false` |
| Runtime kullanıcı | UID/GID **10001** |
| Image ortam değişkenleri | Uygulama secret’ı görülmedi |
| Git ignore kontrolleri | Başarılı |

Gerçek Gateway, Station, Charging ve Billing servisleriyle uçtan uca entegrasyon **henüz yapılmadı**. Mock tarayıcı akışı ve Reservation’ın ayrı PostgreSQL üzerindeki entegrasyon testleri farklı doğrulama kapsamlarıdır. Code coverage ölçülmedi.

## Önceki Work çalıştırmaları

| Çalıştırma | Sonuç |
|---|---|
| Aşama 18 öncesi Work | 32 test, 16 başarılı, 16 ortam hatası |
| Aşama 18 Work | 49 test, 24 başarılı, 25 ortam hatası |
| Aşama 18 hedefli Work | 24/24 başarılı |
| 20. aşama öncesi Work | 24 backend ve 8 frontend testi geçti. Sekiz WireMock testi loopback engeline takıldı. 17 PostgreSQL testi başlatılmadı. Frontend build ve tarayıcı mock akışı geçti. |
| Work Docker ve npm audit | Docker motoru/Buildx ve npm registry erişimi engellendi. Yukarıdaki daha yeni yerel sonuçlar kullanıcıdan geldi. |

Work erişim engelleri ürün regresyonu olarak sayılmadı. Son yerel sonuçlar bu tarihçeden ayrı tutulur.

## Test sınıfları

| Sınıf | Tür ve amaç | Son yerel test | Önceki Work çalıştırmasında geçti | Önceki Work ortam engeli |
|---|---|---:|---:|---:|
| `StationClientTest` | WireMock HTTP. DTO, servis başlığı, teknik bakım, 404, timeout, retry ve 403’te retry yapılmaması | 8 | 0 | 8 |
| `ReservationJwtTest` | Yerel RSA ile gerçek JWT decoder. İmza, issuer, audience, kimlik, rol ve zaman politikası | 5 | 5 | 0 |
| `StationRequestIdTest` | Soketsiz giden Station isteğine korelasyon kimliği eklenmesi | 1 | 1 | 0 |
| `ReservationApplicationIntegrationTest` | PostgreSQL ve gerçek uygulama katmanı. Station Mockito ile taklit edilir | 9 | 0 | 9 |
| `ReservationExpirationJobTest` | Mockito. Job çağrısının sabit saati ve 100 kayıtlık sınırı servise iletmesi | 1 | 1 | 0 |
| `ReservationHttpContractTest` | MockMvc. Controller ve güvenlik zinciri gerçek, servis ve JWT decoder taklit | 8 | 8 | 0 |
| `ReservationOpenApiTest` | MockMvc. Swagger UI, OpenAPI JSON/YAML, 9 operasyon ve anonim erişim sınırı | 3 | 3 | 0 |
| `ReservationPostgresQualityTest` | PostgreSQL ile MockMvc ve gerçek servis/repository. Station ve JWT decoder taklit | 7 | 0 | 7 |
| `ReservationRulesTest` | Mockito ve sabit Clock ile iş kuralları | 6 | 6 | 0 |
| `ReservationServiceApplicationTests` | Gerçek PostgreSQL gerektiren context ve Flyway açılış testi | 1 | 0 | 1 |

## Gereksinim ve test eşleştirmesi

**Mevcut** etiketi aşama 18 öncesinde yerelde yeşil 32 testten birini, **yeni** etiketi bu yamayla eklenen testi gösterir. Kullanıcının bildirdiği yerel çalıştırmada tablodaki tüm sınıflar geçti. Sınıf bazındaki ortam engelleri önceki Work çalıştırmasına aittir.

| Gereksinim | Mevcut kanıt | Aşama 18 ek kanıtı |
|---|---|---|
| Oluşturma, listeleme, iptal ve 201 Location | Uygulama entegrasyonunda `replaysOriginalResponseAfterCancellation`. MockMvc’de `echoesRequestIdAndGeneratesOneOnUnauthenticatedResponse` liste dönüşünü kontrol eder | `createsListsAndCancelsOnlyForTheOwner` **yeni**. 201, fiyat/istasyon, eşit oluşturma zamanında azalan ID sırası, yabancı ADMIN için 403 ve iptal tekrarında 200 |
| Tarih, saat ve aralık doğrulaması | `includesExactBoundariesAndRejectsAnExcess`, `expiredConfirmedAndPersistedExpiredReturnSameConflict` | `rejectsPastStartAndNonIncreasingIntervalsBeforeStationLookup`, `rejectsSlotThatPassesWhileStationIsBeingChecked`, `rejectsMalformedAvailabilityTimeBeforeCallingApplication` **yeni ve geçti** |
| Müsaitlik: bakım, aktif kullanım ve overlap sırası | Station DTO başarı testi, aynı noktada çakışan oluşturma testi | `checksAvailabilityReasonsInContractOrder` **yeni ve geçti**. `decodesMaintenanceWithoutRetrying` **yeni**, yerel WireMock çalıştırmasında geçti |
| Çakışma, bitişik slotlar ve eşzamanlı POST | `serializesOverlappingCreatesAndAcceptsAdjacentSlot` PostgreSQL’de uygulama sonucu doğrular. Testin 201/409 değerleri HTTP üzerinden gözlenmiş status değerleri değildir | `postgresRejectsOverlappingActiveWindowsByName` **yeni**. Uygulama kontrolünü geçmeden doğrudan DB exclusion constraint’i ve SQLSTATE `23P01` yerel PostgreSQL çalıştırmasında doğrulandı |
| Idempotency başarılı tekrar, farklı içerik, kalıcı ret, geçici hata ve eşzamanlı tekrar | `replaysOriginalResponseAfterCancellation`, `replaysDeterministicOverlapAfterTheSlotIsReleased`, `concurrentRequestsWithSameKeyReturnSameReservation`, `temporaryStationFailureDoesNotConsumeKey` | `constraintFailureRollsBackTheIdempotencyClaimAndReservation` **yeni**. Named CHECK ihlalinden sonra anahtar, rezervasyon ve nokta kilidi satırlarının yokluğu ayrı transaction’dan kontrol edilir |
| Durum geçişleri ve yarışlar | `startAndCancelAllowOnlyOneTransition`, `concurrentStartAndResolutionAgreeOnTheOutcome`, `startAndResolutionKeepTheirFirstOutcome`. Ardışık senaryo önce ABORTED, sonra başka oturum için CLAIMED davranışını doğrular. Paralel senaryo iki çağrının sonucunun tutarlı olmasını kontrol eder | `endedInUseSlotStillBlocksNewReservationAndAnotherChargingStart` ve `postgresRejectsTwoInUseRowsEvenForAdjacentWindows` **yeni**. İkincisi kısmi unique indeks ve SQLSTATE `23505` kontrolü |
| Expiration job ve PostgreSQL batch | `expirationPersistsStatusInBoundedBatches`, sabit saate dayalı `expiredConfirmedAndPersistedExpiredReturnSameConflict` | `delegatesOneBoundedBatchAtTheInjectedTime` **geçti**. `jobProcessesOneHundredDueRowsPerRunAndKeepsInUseRows` **yeni**. 101 kayıt iki çağrıya bölünür, `IN_USE` ve gelecekteki kayıt korunur, sürüm ve zaman damgası doğrulanır. Job deterministik olarak elle tetiklenir, Spring’in 30 saniyelik gerçek zamanlayıcısı ölçülmez |
| Charging validate, start, complete ve start-resolution | `requiresBothCredentialsForValidate`, `serviceOnlyEndpointsAcceptNoBearerAndRejectDuplicateKeys`, `startAndResolutionKeepTheirFirstOutcome`, `concurrentStartAndResolutionAgreeOnTheOutcome` | `validateDoesNotClaimTheReservationAndRejectsEarlyOrBusyStarts` **geçti**. `validatesStartsCompletesAndResolvesTheSameChargingSession` **yeni**. Başlangıç sınırı, hatalı servis anahtarı, yanlış oturum ve eşleşen oturumun gerçek servis/persistence yoluyla HTTP yanıtı |
| Kullanıcı JWT’si ve sahiplik | `acceptsValidLocallySignedToken`, `rejectsWrongIssuerAudienceIdentityAndRole`, `rejectsExpiredFutureIssuedAndOverlongTokens`, `productionRequiresPublicKey` ve `expiredConfirmedAndPersistedExpiredReturnSameConflict` içindeki yabancı kullanıcı kontrolü | `rejectsATokenSignedByADifferentRsaKey` **geçti**. `createsListsAndCancelsOnlyForTheOwner` yabancı ADMIN için ayrıntı ve iptal reddini HTTP üzerinden doğrular |
| X-Service-Key ve request ID | `requiresBothCredentialsForValidate`, `serviceOnlyEndpointsAcceptNoBearerAndRejectDuplicateKeys`, `shouldSendServiceKeyHeader`, `forwardsTheRequestIdToStation` | Şarj HTTP yaşam döngüsü yanlış anahtarın 403 verdiğini de kontrol eder. `doesNotRetryWhenStationRejectsTheServiceCredential` **yeni** |
| Station 200, 404, timeout ve bounded retry | `shouldReturnChargingPointSuccessfully`, `shouldThrowNotFoundWhenChargingPointDoesNotExist`, `shouldRetryWhenStationServiceIsUnavailable`, `shouldReturnPointAfterSuccessfulRetry`, `shouldThrowDependencyUnavailableWhenStationTimesOut` | Bakım cevabı ve kalıcı servis kimliği reddinde tek deneme için iki WireMock testi |
| Ortak HTTP hata gövdesi | `returnsMethodAndMediaErrorsUsingCommonContract`, `rejectsUnknownJsonPropertiesAndMalformedKeys`, `mapsTemporaryDatabaseLockFailureTo503`, `echoesRequestIdAndGeneratesOneOnUnauthenticatedResponse` | Bozuk tarih için 400 ve servis katmanından gelen kaynak yok hatasının status, code, path ve request ID ile 404 dönmesi **geçti** |
| Swagger/OpenAPI ve korumalı yollar | `servesSwaggerUiAndItsOpenApiConfiguration`, `describesAllOperationsAndTheirCredentialRequirements`, `anonymousDocumentationAccessDoesNotOpenBusinessEndpoints` | Mevcut üç test tekrar çalıştı ve **3/3 geçti**. Ek kopya test yazılmadı |
| Uygulama açılışı ve migration | `contextLoads`; eski PostgreSQL testleri | PostgreSQL kalite testleri de aynı Flyway migration’larıyla açılır. Son yerel çalıştırmada Flyway iki migration’ı doğruladı |
| Hocanın uçtan uca akış ve asenkron event şartı | Bu modülde sistem uçtan uca kanıtı yok | Takım entegrasyon listesinde takip edilir. RabbitMQ Charging → Billing akışı Reservation modül testinin parçası değildir |

## Yeniden çalıştırma

PowerShell komutları, ayrı DB seçimi ve gerekli ortam değişkenleri için [Reservation README](../reservation-service/README.md) ve [frontend README](../frontend/README.md) içindeki test bölümlerini kullan. Backend doğrulama ayrıntıları Maven Surefire çıktılarında, frontend sonuçları Node ve Vitest çıktısında bulunur.

Gerçek servisler hazır olduğunda uygulanacak kabul senaryoları [Reservation entegrasyon rehberinde](reservation-integration-guide.md) yer alır.
