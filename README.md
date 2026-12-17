# Kesintili (Preemptive) EDF Çizelgelemeli Tavuk Çiftliği Simülasyonu

Gerçek Zamanlı Programlama dersi proje ödevi.

Bir çiftlikte 10 tavuk ve aynı anda en fazla 3 tavuğun yiyebildiği bir yemlik var. Her tavuk ayrı bir **thread** olarak çalışır.
Yemlik bir **monitör** olarak yazıldı ve gerçek zamanlı bir işletim sistemindeki **zamanlayıcı (scheduler)** gibi davranır:

- Aç tavukları **EDF** (Earliest Deadline First) sırasıyla yemliğe alır.
- Yemlik doluyken daha acil bir tavuk gelirse, yemlikte deadline'ı en uzak olanı **kovar** (preemption).

Simülasyon 90 saniye sürer. Bu sürede Swing penceresi tavukları canlı gösterir. 90. saniyede doygunluk grafiği açılır.

## Gereksinimler

- Java 8 veya üzeri (JDK). Harici kütüphane yoktur, sadece standart Java kütüphanesi kullanılır.

## Derleme ve çalıştırma

Bu klasörün içindeyken:

```
javac -encoding UTF-8 *.java
java Main                     (orijinal veri seti, gerçek zamanlı: 90 sn sürer)
java Main degistirilmis       (Tavuk0 S=10, Tavuk2 S=11, Tavuk8 S=12)
java Main demo                (lab demosunda verilen yeni veri seti)
java Main demo kurtarma       (aynı veri seti, iyileştirme açık: son anda kurtarma)
java Main demo kurtarma-sinirsiz   (kurtarma, "en az 1 sn tokluk" sınırı olmadan; sadece karşılaştırma için)
java Main orijinal 100        (1 simülasyon saniyesi = 100 ms; 10 kat hızlı deneme)
```

IntelliJ IDEA'da çalıştırmak için `.java` dosyalarını bir projenin `src` klasörüne koy ve `Main`'i çalıştır.
Argümanlar *Run → Edit Configurations → Program arguments* alanına yazılır.

## Çıktılar

| Nerede | Ne |
|---|---|
| Ana pencere | 10 tavuk paneli. Her panelde durum (YİYOR / TOK / ACIKTI / ÖLÜ) metinle ve arka plan rengiyle gösterilir. Altında 3 progress bar var: yeme ilerlemesi, kalan tokluk, ölüme kalan süre. |
| Grafik penceresi (90. sn) | Zaman (0–90 sn) – doygunluk (−%100 ölüm … +%100 tam tok) grafiği, 10 renkli çizgi. Lejantta bir tavuğa tıklayınca o tavuğun çizgisi öne çıkar. |
| `grafik_<veriseti>.png` | Grafiğin PNG dosyası (programın çalıştığı klasöre kaydedilir). |
| `doygunluk_<veriseti>.csv` | Her tavuğun saniyelik doygunluk kaydı. |
| Konsol | Olay günlüğü (acıkma, oturma, doyma, kovulma, ölüm) ve 90. saniyedeki özet tablo. |

## Sınıflar

| Sınıf | Görevi |
|---|---|
| `Main` | Nesneleri oluşturur, thread'leri başlatır, 90 sn sonunda durdurur, özeti ve grafiği gösterir. |
| `Chicken` | Bir tavuk = bir thread (`extends Thread`). Döngüsü: aç → yer bekle → ye → tok kal → tekrar aç. |
| `FeederMonitor` | Yemlik (monitör + EDF zamanlayıcı). `ReentrantLock`, tavuk başına bir `Condition`, EDF sıralı `PriorityQueue`, kovma kuralı. |
| `ChickenState` | Tavuğun 4 durumu: TOK, ACIKTI, YİYOR, ÖLÜ. |
| `SimClock` | Ortak simülasyon saati. Simülasyon saniyesini gerçek zamana çevirir. |
| `Scenario` | Ödevdeki iki veri seti. |
| `ChickenSnapshot` | Bir tavuğun belirli bir andaki durumunun değişmez kopyası (arayüz ve kayıt için). Doygunluk formülü burada. |
| `SatietyRecorder` | Arka planda çalışan kayıtçı thread. Her saniye 10 tavuğun doygunluğunu kaydeder. |
| `FarmWindow` | Ana pencere. Her 100 ms'de bir yemlikten kopya alıp ekranı günceller (Swing Timer, EDT). |
| `ChickenPanel` | Tek bir tavuğun paneli. |
| `SatietyChart` | 90 saniyelik doygunluk grafiği ve PNG kaydı. |

## Belgede açık bırakılan noktalarda verilen kararlar

1. Başlangıçta (t=0) bütün tavuklar **aç** başlar.
2. Bir tavuğun mutlak deadline'ı acıktığı anda belirlenir (acıkma anı + S). Yemlikte yerken de bu değer, kovma karşılaştırmasında kullanılır.
3. Kovulan tavuk `T_yeni = T × yenen / C` saniye tok kalır (aşağı yuvarlanır). Tekrar acıkınca C süresinin tamamını baştan yer.
4. Aynı saniyedeki olaylar şu sırayla işlenir:
   1. yemeği biten tavuklar kalkar
   2. tokluğu biten tavuklar acıkır
   3. boş yerler EDF ile dağıtılır
   4. kovma kontrolü yapılır
   5. deadline'ı gelmiş ve hâlâ yer bulamamış tavuklar ölür

   Yani deadline anında yer açılırsa tavuk yaşar.
5. Doygunluk yüzdesi şöyle hesaplanır:
   - ACIKTI: −(geçen açlık / S) × 100
   - YİYOR: (yenen / C) × 100
   - TOK: (kalan tokluk / T) × 100
   - ÖLÜ: −100
6. Deadline'ları eşit olan tavuklar arasında numarası küçük olan önce girer.

## İyileştirme: son anda kurtarma (`kurtarma` argümanı)

Ödevdeki kovma kuralı, yemlikte yiyen tavukları acıktıkları andaki **eski** deadline'larıyla karşılaştırır.
Zaten yiyen ve güvende olan bir tavuk bu yüzden "en acil" sanılıp korunabilir, dışarıda bekleyen tavuk ölür.

İyileştirme açıkken ödevin kovma kuralı aynen çalışır. Üstüne tek bir kural eklenir:

- Bekleyen bir tavuğun deadline'ı geldiyse ve yer yoksa, yemlikte **şimdi kovulsa en geç tehlikeye girecek** tavuk kovulur
  (tehlike anı = şimdi + T_yeni + S), ölmek üzere olan oturtulur.
- **Sınır:** Kovulan tavuk en az 1 sn tokluk kazanmalıdır (T_yeni ≥ 1). Böylece hiç yemeden açlık sayacını sıfırlatan
  "yarım lokma" döngüsü engellenir.

| Veri seti | Ödevin kuralı | Son anda kurtarma |
|---|---|---|
| orijinal | 0 ölüm, 33 tam öğün | aynı (0 ölüm, 33 tam öğün) |
| degistirilmis | 2 ölüm (T6, T7), 26 tam öğün | 0 ölüm, 31 tam öğün, 2 kurtarma |
| demo | 5 ölüm (T0, T2, T4, T5, T9), 38 tam öğün | 3 ölüm (T6, T8, T9), 19 tam öğün, 32 kurtarma |

Sınır kaldırılırsa (`kurtarma-sinirsiz`) demo veri setinde ölüm 0'a iner, ama 88 kurtarma yapılır ve 90 saniyede
sadece 10 tam öğün yenir. Çünkü kurallarda tavuk yemliğe oturduğu an açlık sayacı sıfırlanıyor: tavuklar hiç tokluk
kazanmadan oturtulup kaldırılarak "hayatta tutuluyor". Bu yüzden önerilen sürüm sınırlı olandır.
