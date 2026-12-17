/**
 * Bir tavuğun belirli bir andaki durumunun KOPYASI (fotoğrafı).
 *
 * Neden kopya? Tavuğun asıl alanları yemliğin kilidiyle korunuyor. Arayüz her
 * 100 ms'de bir çizim yapıyor; çizim boyunca kilidi tutarsak tavuk thread'leri
 * boşuna bekler. Bu yüzden arayüz kilidi çok kısa bir an tutup bütün tavukların
 * kopyasını alır (FeederMonitor.snapshot), kilidi bırakır ve çizimi bu kopyadan yapar.
 * Kopyanın alanları 'final': oluşturulduktan sonra değişmez, thread'ler arasında güvenle okunur.
 */
public class ChickenSnapshot {

    public final int id;
    public final int eatTime;      // C
    public final int fullTime;     // T
    public final int starveTime;   // S
    public final ChickenState state;
    public final int hungrySince;
    public final int seatedAt;
    public final int fullUntil;
    public final int deadline;
    public final int deathTime;
    public final int mealCount;
    public final int preemptCount;

    /** Sadece FeederMonitor çağırır (kilit tutulurken). */
    ChickenSnapshot(Chicken c) {
        this.id = c.id;
        this.eatTime = c.eatTime;
        this.fullTime = c.fullTime;
        this.starveTime = c.starveTime;
        this.state = c.state;
        this.hungrySince = c.hungrySince;
        this.seatedAt = c.seatedAt;
        this.fullUntil = c.fullUntil;
        this.deadline = c.deadline;
        this.deathTime = c.deathTime;
        this.mealCount = c.mealCount;
        this.preemptCount = c.preemptCount;
    }

    /** Yeme ilerlemesi (saniye, 0..C). Sadece YİYOR iken artar, diğer durumlarda 0. */
    public double eatenSeconds(double now) {
        if (state != ChickenState.EATING) {
            return 0;
        }
        return clamp(now - seatedAt, 0, eatTime);
    }

    /** Kalan tokluk (saniye, 0..T). Sadece TOK iken anlamlı, diğer durumlarda 0. */
    public double fullRemaining(double now) {
        if (state != ChickenState.FULL) {
            return 0;
        }
        return clamp(fullUntil - now, 0, fullTime);
    }

    /**
     * Ölüme kalan süre (saniye, 0..S).
     * ACIKTI iken S'den 0'a geri sayar. YİYOR/TOK iken tavuk güvende: S (dolu).
     * ÖLÜ ise 0.
     */
    public double starveRemaining(double now) {
        switch (state) {
            case HUNGRY:
                return clamp(deadline - now, 0, starveTime);
            case DEAD:
                return 0;
            default:
                return starveTime;
        }
    }

    /**
     * GRAFİK İÇİN DOYGUNLUK YÜZDESİ (-100 .. +100), karar #5:
     *   ACIKTI : 0'dan -100'e iner   = -(geçen açlık / S) * 100   (-100 = ölüm anı)
     *   YİYOR  : 0'dan +100'e çıkar  =  (yediği süre / C) * 100
     *   TOK    : +100'den 0'a iner   =  (kalan tokluk / T) * 100
     *   ÖLÜ    : -100'de sabit
     * Güzel bir özelliği: kovulan tavuk "yediği oran x 100" değerinde masadan kalkar ve
     * tokluğu da (neredeyse) aynı değerden başlar, çünkü T_yeni / T ~= yenen / C
     * (fark sadece aşağı yuvarlamadan gelir). Yani çizgi kopmaz.
     */
    public double satietyAt(double t) {
        switch (state) {
            case HUNGRY:
                return -100.0 * clamp(t - hungrySince, 0, starveTime) / starveTime;
            case EATING:
                return 100.0 * clamp(t - seatedAt, 0, eatTime) / eatTime;
            case FULL:
                return 100.0 * clamp(fullUntil - t, 0, fullTime) / fullTime;
            default:
                return -100.0;
        }
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
