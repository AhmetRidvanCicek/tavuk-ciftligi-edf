import java.util.concurrent.locks.Condition;

/**
 * Bir tavuk = bir thread.
 *
 * Tavuğun yaşam döngüsü:
 *
 *   ACIKTI --(yemlikte yer bulur)--> YİYOR --(C sn yer)--> TOK --(T sn bekler)--> ACIKTI --> ...
 *      |                               |
 *      |                               +--(daha acil tavuk gelir, kovulur)--> TOK (kısmi: T*yenen/C sn)
 *      +--(S sn içinde yer bulamazsa)--> ÖLÜ
 *
 * Tavuk kendi zamanını kendisi takip eder (ne zaman acıkacağını bekler), ama yemliğe
 * girip çıkmak için HER ZAMAN FeederMonitor'ü (yemliği) kullanır. Yemlikte kimin
 * yiyeceğine tavuk değil, yemlik karar verir (yemlik = zamanlayıcı / scheduler).
 */
public class Chicken extends Thread {

    // ---- Sabit parametreler (simülasyon boyunca değişmez) ----
    final int id;
    final int eatTime;     // C: aralıksız yerse kaç saniyede tam doyar
    final int fullTime;    // T: tam doyduktan sonra kaç saniye tok kalır
    final int starveTime;  // S: acıktıktan sonra yemezse kaç saniyede ölür

    private final FeederMonitor feeder;
    private final SimClock clock;

    /**
     * Bu tavuğa özel bekleme odası (Condition).
     * Yemlik, sadece BU tavuğu uyandırmak istediğinde wakeUp.signal() çağırır.
     * Böylece notifyAll() gibi bütün tavukları boşuna uyandırmayız.
     */
    final Condition wakeUp;

    // ---- Değişen durum ----
    // DİKKAT: Bu alanlar sadece yemliğin kilidi (lock) tutulurken okunur/yazılır.
    ChickenState state = ChickenState.HUNGRY;
    int hungrySince;     // en son ne zaman acıktı
    int deadline;        // mutlak deadline = hungrySince + S  (bu ana kadar yemezse ölür)
    int seatedAt;        // yemliğe ne zaman oturdu
    int fullUntil;       // tokluğu ne zaman bitecek (bu anda tekrar acıkır)
    int deathTime = -1;  // öldüyse ne zaman öldü

    // ---- İstatistikler (özet ve rapor için) ----
    int mealCount = 0;                     // kaç kez tam doydu
    int preemptCount = 0;                  // kaç kez masadan kovuldu
    int closestCall = Integer.MAX_VALUE;   // yemliğe otururken deadline'a en az kaç sn kalmıştı

    public Chicken(int id, int eatTime, int fullTime, int starveTime,
                   FeederMonitor feeder, SimClock clock) {
        super("Tavuk-" + id);   // thread'in adı (hata ayıklarken görünür)
        this.id = id;
        this.eatTime = eatTime;
        this.fullTime = fullTime;
        this.starveTime = starveTime;
        this.feeder = feeder;
        this.clock = clock;
        this.wakeUp = feeder.newCondition();
    }

    /** Thread başlayınca (start()) çalışan kod: tavuğun sonsuz yaşam döngüsü. */
    @Override
    public void run() {
        try {
            while (true) {
                // 1) ACIKTI: yemlikte yer açılmasını bekle (en geç deadline'a kadar)
                boolean seated = feeder.waitForSeat(this);
                if (!seated) {
                    return; // yer bulamadan deadline geçti -> tavuk öldü, thread biter
                }

                // 2) YİYOR: yemeğini bitirene (tam tokluk: T sn) ya da kovulana kadar
                //    (kısmi tokluk: T * yenen / C sn) ye. Yemlik, tavuğun tekrar ne
                //    zaman acıkacağını söyler; tavuğun hangisi olduğunu bilmesine gerek yok.
                int hungryAgainAt = feeder.eat(this);

                // 3) TOK: tokluk bitene kadar uyu (bu sırada yemliği hiç meşgul etmez)
                clock.sleepUntil(hungryAgainAt);

                // 4) Tekrar acıktı: yemliğe "acıktım" de, sıraya gir
                feeder.becomeHungry(this, hungryAgainAt);
            }
        } catch (InterruptedException e) {
            // Main, 90. saniyede bütün tavuk thread'lerini interrupt() eder.
            // Bu bir hata değil, "simülasyon bitti, dur" mesajıdır.
        }
    }

    @Override
    public String toString() {
        return "T" + id;
    }
}
