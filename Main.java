import java.io.File;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.swing.SwingUtilities;

/**
 * KESİNTİLİ (PREEMPTIVE) EDF ÇİZELGELEMELİ TAVUK ÇİFTLİĞİ SİMÜLASYONU - giriş noktası.
 *
 * 10 tavuk (her biri bir thread) 3 kişilik bir yemliği paylaşır. Yemlik (FeederMonitor)
 * bir zamanlayıcı gibi davranır: aç tavukları EDF sırasıyla yemliğe alır, gerekirse
 * deadline'ı en uzak olanı kovar. Simülasyon 90 saniye sürer; bu sırada Swing penceresi
 * tavukları canlı gösterir, arka planda bir kayıtçı thread her saniyeyi kaydeder ve
 * 90. saniyede doygunluk grafiği açılır.
 *
 * Çıktılar (programın çalıştığı klasöre):
 *   grafik_<veriseti>.png      -> 90 saniyelik doygunluk grafiği
 *   doygunluk_<veriseti>.csv   -> saniyelik kayıt (Excel ile açılabilir)
 *
 * Çalıştırma:
 *   javac -encoding UTF-8 *.java
 *   java Main                      -> orijinal veri seti, gerçek zamanlı (90 sn sürer)
 *   java Main degistirilmis        -> S değerleri değiştirilmiş veri seti
 *   java Main demo                 -> lab demosunda verilen yeni veri seti
 *   java Main demo kurtarma        -> aynı veri seti, İYİLEŞTİRME (son anda kurtarma) açık
 *   java Main demo kurtarma-sinirsiz -> kurtarma, "en az 1 sn tokluk" sınırı OLMADAN (karşılaştırma için)
 *   java Main orijinal 100         -> 1 simülasyon saniyesi = 100 ms (10 kat hızlı, test için)
 */
public class Main {

    static final int CAPACITY = 3;          // yemlik kapasitesi
    static final int SIM_DURATION = 90;     // simülasyon süresi (saniye)

    public static void main(String[] args) throws Exception {
        // Argümanlar her sırada yazılabilir: veri seti adı, "kurtarma", hız (ms)
        String scenarioName = "orijinal";
        int millisPerSecond = 1000;
        boolean rescue = false;
        boolean noLimit = false;
        for (String arg : args) {
            if (arg.equalsIgnoreCase("kurtarma")) {
                rescue = true;
            } else if (arg.equalsIgnoreCase("kurtarma-sinirsiz")) {
                rescue = true;
                noLimit = true;
            } else if (arg.matches("\\d+")) {
                millisPerSecond = Integer.parseInt(arg);
            } else {
                scenarioName = arg;
            }
        }
        int[][] data;
        try {
            data = Scenario.byName(scenarioName);
        } catch (IllegalArgumentException e) {
            System.out.println(e.getMessage());
            return;
        }
        // Ekranda görünen ad ve dosya adlarında kullanılan etiket
        String label = scenarioName + " veri seti"
                + (rescue ? " + son anda kurtarma" + (noLimit ? " (SINIRSIZ)" : "") : "");
        final String fileTag = scenarioName + (rescue ? "_kurtarma" + (noLimit ? "_sinirsiz" : "") : "");

        SimClock clock = new SimClock(millisPerSecond);
        final FeederMonitor feeder = new FeederMonitor(CAPACITY, clock, rescue, noLimit);

        // 10 tavuk nesnesi (henüz thread'leri çalışmıyor)
        List<Chicken> chickens = new ArrayList<Chicken>();
        for (int i = 0; i < data.length; i++) {
            chickens.add(new Chicken(i, data[i][0], data[i][1], data[i][2], feeder, clock));
        }

        System.out.println("=== TAVUK ÇİFTLİĞİ - Kesintili EDF Simülasyonu | " + label + " ===");
        System.out.println("Parantez içindeki sayılar: o tavuğun mutlak deadline'ı (ölüm anı)\n");

        // Pencere Swing'in kendi thread'inde (EDT) oluşturulur ve gösterilir.
        // invokeAndWait: pencere hazır olana kadar ana thread bekler.
        final FarmWindow[] window = new FarmWindow[1];
        final String title = label;
        final int[][] chickenData = data;
        final FeederMonitor feederRef = feeder;
        final SimClock clockRef = clock;
        SwingUtilities.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                window[0] = new FarmWindow(title, chickenData, feederRef, clockRef, SIM_DURATION);
                window[0].setVisible(true);
            }
        });

        // Arka planda her saniye doygunluk kaydı alan thread
        SatietyRecorder recorder = new SatietyRecorder(feeder, clock, chickens.size(), SIM_DURATION);

        clock.start();                       // zaman 0'dan saymaya başlar
        feeder.startSimulation(chickens);    // t=0: herkes aç, ilk 3 yer EDF ile dağıtılır
        for (Chicken c : chickens) {
            c.start();                       // her tavuğun thread'i çalışmaya başlar
        }
        recorder.start();                    // kayıtçı thread de çalışmaya başlar
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                window[0].startRefreshing(); // ekran 100 ms'de bir yenilenmeye başlar
            }
        });

        // Ana thread 90 saniye bekler (yarım saniye fazlası: 90. saniyedeki olaylar da işlensin)
        clock.sleepUntil(SIM_DURATION + 0.5);

        // Simülasyon bitti: bütün tavuk thread'lerini durdur ve bitmelerini bekle
        for (Chicken c : chickens) {
            c.interrupt();
        }
        for (Chicken c : chickens) {
            c.join();
        }
        recorder.join();                     // kayıtçı 90. saniyenin kaydını da alıp bitsin

        // Kayıt + ölüm zamanları (thread'ler bittiği için güvenle okunur)
        final double[][] history = recorder.getHistory();
        final int[] deathTimes = new int[chickens.size()];
        for (int i = 0; i < chickens.size(); i++) {
            deathTimes[i] = chickens.get(i).deathTime;
        }

        printSummary(chickens, history);
        final String csvPath = saveCsv(history, fileTag);
        if (rescue) {
            System.out.println("Son anda kurtarma sayısı: " + feeder.getRescueCount());
        }

        // Grafik penceresini Swing thread'inde aç
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                window[0].showChart(history, deathTimes, title, fileTag, csvPath);
            }
        });
        // Pencereler açık kalır; ana pencereyi kapatınca program biter.
    }

    /** Saniyelik kaydı CSV dosyasına yazar (Excel ile açılabilir). */
    private static String saveCsv(double[][] history, String scenarioName) {
        File file = new File("doygunluk_" + scenarioName + ".csv");
        try {
            PrintWriter out = new PrintWriter(file, "UTF-8");
            StringBuilder header = new StringBuilder("saniye");
            for (int i = 0; i < history.length; i++) {
                header.append(";T").append(i);
            }
            out.println(header);
            for (int t = 0; t < history[0].length; t++) {
                StringBuilder row = new StringBuilder(String.valueOf(t));
                for (int i = 0; i < history.length; i++) {
                    row.append(';').append(String.format(Locale.US, "%.1f", history[i][t]));
                }
                out.println(row);
            }
            out.close();
            System.out.println("Saniyelik kayıt kaydedildi: " + file.getAbsolutePath());
            return file.getAbsolutePath();
        } catch (Exception e) {
            System.out.println("CSV kaydedilemedi: " + e.getMessage());
            return "(kaydedilemedi)";
        }
    }

    /** 90 saniye sonundaki özet tablo. (Bütün thread'ler join() ile bittiği için güvenle okunur.) */
    private static void printSummary(List<Chicken> chickens, double[][] history) {
        System.out.println("\n=================== " + SIM_DURATION + " SANİYE SONUNDA ÖZET ===================");
        System.out.println("Tavuk |  C   T   S | Tam öğün | Kovulma | En dar kurtuluş | En düşük doygunluk | Son durum");
        int deadCount = 0;
        for (Chicken c : chickens) {
            String closest = c.closestCall == Integer.MAX_VALUE ? "-" : c.closestCall + " sn";
            String status = c.state == ChickenState.DEAD
                    ? "ÖLDÜ (" + c.deathTime + ". sn)"
                    : c.state.label();
            if (c.state == ChickenState.DEAD) {
                deadCount++;
            }
            double lowest = 100;
            for (double v : history[c.id]) {
                lowest = Math.min(lowest, v);
            }
            System.out.printf(Locale.US, "%-5s | %2d  %2d  %2d | %8d | %7d | %15s | %17.0f%% | %s%n",
                    c, c.eatTime, c.fullTime, c.starveTime, c.mealCount, c.preemptCount, closest, lowest, status);
        }
        System.out.println("Ölen tavuk sayısı: " + deadCount + " / " + chickens.size());
        System.out.println("(En dar kurtuluş: tavuk yemliğe otururken ölümüne en az kaç saniye kalmıştı.)");
        System.out.println("(En düşük doygunluk: grafikte inebildiği en alt nokta; -%100 = ölüm.)");
    }
}
