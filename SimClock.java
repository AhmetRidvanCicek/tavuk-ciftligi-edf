import java.util.concurrent.TimeUnit;

/**
 * Simülasyon saati.
 *
 * Simülasyondaki bütün süreler (C, T, S) "simülasyon saniyesi" cinsindendir.
 * Bu sınıf simülasyon saniyesini gerçek zamana çevirir:
 *   - Normalde 1 simülasyon saniyesi = 1000 ms (gerçek 1 saniye).
 *   - Test ederken bu değeri küçültüp simülasyonu hızlandırabiliriz (ör. 100 ms).
 *
 * Bütün tavuk thread'leri AYNI saati kullanır; böylece "12. saniye" herkes için
 * aynı anı ifade eder.
 */
public class SimClock {

    private final long nanosPerSecond; // 1 simülasyon saniyesi kaç nanosaniye
    private long startNanos;           // simülasyonun başladığı an (System.nanoTime)

    public SimClock(long millisPerSecond) {
        this.nanosPerSecond = millisPerSecond * 1000000L;
    }

    /** Saati başlatır: bu andan itibaren zaman 0'dan sayılır. */
    public void start() {
        startNanos = System.nanoTime();
    }

    /** Şu anki simülasyon zamanı (saniye, küsuratlı olabilir: 12.37 gibi). */
    public double now() {
        return (System.nanoTime() - startNanos) / (double) nanosPerSecond;
    }

    /** Verilen simülasyon anına kaç nanosaniye kaldığını söyler (o an geçtiyse 0 veya eksi). */
    public long nanosUntil(double simSecond) {
        long target = startNanos + (long) (simSecond * nanosPerSecond);
        return target - System.nanoTime();
    }

    /** Çağıran thread'i verilen simülasyon anına kadar uyutur. */
    public void sleepUntil(double simSecond) throws InterruptedException {
        long remaining;
        while ((remaining = nanosUntil(simSecond)) > 0) {
            TimeUnit.NANOSECONDS.sleep(remaining);
        }
    }
}
