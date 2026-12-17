import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * YEMLİK = paylaşılan kaynak + zamanlayıcı (scheduler). Bir MONİTÖR olarak yazıldı:
 *
 *  - Aynı anda en fazla 'capacity' (3) tavuk yiyebilir.
 *  - Yer bekleyen aç tavuklar bir öncelik kuyruğunda (PriorityQueue) durur.
 *    Kuyruğun başında HER ZAMAN deadline'ı en yakın tavuk vardır  ->  EDF.
 *  - Bütün public metodlar tek bir ReentrantLock ile korunur: yemliğin durumunu
 *    aynı anda sadece bir thread değiştirebilir (kritik bölge).
 *  - Her tavuğun kendi Condition'ı var. Yemlik bir tavuğu uyandırmak isteyince
 *    sadece onun Condition'ına signal() gönderir.
 *
 * OLAY SIRASI (tekrarlanabilirlik için önemli):
 *  Aynı saniyede birden fazla olay olabilir (biri doyarken başkası acıkır).
 *  Bu olayları hangi thread'in birkaç milisaniye önce uyandığına bırakırsak,
 *  her çalıştırmada farklı sonuç alabiliriz (race condition). Bu yüzden yemlik,
 *  kendisine gelen HER çağrıda önce advanceTo(t) ile o ana kadar olması gereken
 *  bütün olayları zaman sırasıyla ve her saniye içinde şu sabit sırayla işler:
 *     1) yemeği biten tavuklar kalkar
 *     2) tokluğu biten tavuklar acıkır
 *     3) boş yerler EDF ile dağıtılır
 *     4) kovma kontrolü (preemption)
 *     5) deadline'ı gelmiş ve hâlâ yer bulamamış tavuklar ölür
 *
 * KOVMA (preemption):
 *  Yemlik doluyken yeni acıkan bir tavuğun deadline'ı, yemlikteki tavuklardan
 *  birininkinden daha yakınsa: yemlikte deadline'ı EN UZAK olan tavuk kovulur ve
 *  yerine acil tavuk oturur. Kovulan tavuk yediği kadar tokluk kazanır:
 *      T_yeni = T * (yediği süre / C)      (tam sayı bölmesi = aşağı yuvarlama)
 *
 * İYİLEŞTİRME - SON ANDA KURTARMA (isteğe bağlı, "kurtarma" argümanıyla açılır):
 *  Ödevdeki kovma kuralı, yemekteki tavukları acıktıkları andaki ESKİ deadline'larıyla
 *  karşılaştırıyor. Zaten yiyen ve güvende olan bir tavuk bu yüzden "en acil" sanılıp
 *  korunabiliyor, dışarıdaki tavuk ölüyor. İyileştirmede, bekleyen bir tavuğun deadline'ı
 *  geldiğinde yer yoksa, yemlikte GERÇEKTEN en az tehlikede olan tavuk kovulur:
 *      şimdi kovulsa tehlikeye gireceği an = t + T_yeni + S   (en büyük olan kovulur)
 *  Sınır: kovulan tavuk en az 1 sn tokluk kazanmalı (T_yeni >= 1). Böylece hiç yemeden
 *  açlık sayacını sıfırlatan "yarım lokma" döngüsü engellenir.
 *  ("kurtarma-sinirsiz" argümanı bu sınırı kaldırır; sadece karşılaştırma için.)
 */
public class FeederMonitor {

    private final int capacity;
    private final SimClock clock;
    private final ReentrantLock lock = new ReentrantLock();

    /** İyileştirme (son anda kurtarma) açık mı? */
    private final boolean lastMomentRescue;

    /** true ise kurtarmadaki "en az 1 sn tokluk" sınırı uygulanmaz (karşılaştırma için). */
    private final boolean rescueWithoutLimit;

    /** Son anda kurtarma kaç kez yapıldı (özet için). */
    private int rescueCount = 0;

    /** Bütün tavuklar (numara sırasıyla). */
    private final List<Chicken> all = new ArrayList<Chicken>();

    /** Şu an yemlikte yiyen tavuklar (en fazla 'capacity' tane). */
    private final List<Chicken> eaters = new ArrayList<Chicken>();

    /**
     * EDF sıralaması: deadline'ı küçük (yakın) olan önce.
     * Deadline'lar eşitse numarası küçük olan önce (karar #6).
     */
    static final Comparator<Chicken> EDF_ORDER = new Comparator<Chicken>() {
        @Override
        public int compare(Chicken a, Chicken b) {
            if (a.deadline != b.deadline) {
                return Integer.compare(a.deadline, b.deadline);
            }
            return Integer.compare(a.id, b.id);
        }
    };

    /** Yemlikte yer bekleyen aç tavuklar. poll() her zaman en acil tavuğu verir. */
    private final PriorityQueue<Chicken> waiting = new PriorityQueue<Chicken>(11, EDF_ORDER);

    public FeederMonitor(int capacity, SimClock clock) {
        this(capacity, clock, false);   // ödevdeki kurallar, iyileştirme kapalı
    }

    public FeederMonitor(int capacity, SimClock clock, boolean lastMomentRescue) {
        this(capacity, clock, lastMomentRescue, false);   // kurtarma sınırı açık
    }

    public FeederMonitor(int capacity, SimClock clock, boolean lastMomentRescue, boolean rescueWithoutLimit) {
        this.capacity = capacity;
        this.clock = clock;
        this.lastMomentRescue = lastMomentRescue;
        this.rescueWithoutLimit = rescueWithoutLimit;
    }

    /** Son anda kurtarma kaç kez yapıldı. */
    public int getRescueCount() {
        lock.lock();
        try {
            return rescueCount;
        } finally {
            lock.unlock();
        }
    }

    /** Tavuklar kendi Condition'larını yemliğin kilidinden alır (Condition bir kilide bağlıdır). */
    public Condition newCondition() {
        return lock.newCondition();
    }

    // =====================================================================
    //  MAIN VE TAVUK THREAD'LERİNİN ÇAĞIRDIĞI METODLAR
    // =====================================================================

    /** Simülasyon başı (t=0): bütün tavuklar aç başlar (karar #1), ilk yerler EDF ile dağıtılır. */
    public void startSimulation(List<Chicken> chickens) {
        lock.lock();
        try {
            all.addAll(chickens);
            for (Chicken c : all) {
                markHungry(c, 0);
            }
            fillFreeSeats(0);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Tokluğu biten tavuğun thread'i çağırır: "acıktım".
     * (Acıkma olayı advanceTo içinde işlenir; başka bir thread bunu zaten
     * işlemişse burada yapılacak bir şey kalmamıştır.)
     */
    public void becomeHungry(Chicken c, int t) {
        lock.lock();
        try {
            advanceTo(t);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Aç tavuk burada yer açılmasını bekler.
     * @return true: yer buldu (artık YİYOR).  false: deadline geçti, öldü.
     */
    public boolean waitForSeat(Chicken c) throws InterruptedException {
        lock.lock();
        try {
            while (c.state == ChickenState.HUNGRY) {
                long remaining = clock.nanosUntil(c.deadline);
                if (remaining <= 0) {
                    // Deadline anı geldi: o ana kadarki olayları işle.
                    // Tam bu saniyede bir yer açılıyorsa tavuk oturur, açılmıyorsa ölür.
                    advanceTo(c.deadline);
                    break;
                }
                // Kilidi bırak ve uyu: ya yemlik signal() ile uyandırır (yer açıldı),
                // ya da deadline'a kadar kimse uyandırmazsa kendiliğinden uyanır.
                c.wakeUp.awaitNanos(remaining);
            }
            return c.state == ChickenState.EATING;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Yiyen tavuk yemeğini bitirene ya da KOVULANA kadar burada bekler.
     * Kovulursa yemlik onun Condition'ına signal() gönderir; tavuk uyanır,
     * durumunun FULL olduğunu görür ve döngüden çıkar.
     * @return tavuğun tokluğunun biteceği (tekrar acıkacağı) an
     */
    public int eat(Chicken c) throws InterruptedException {
        lock.lock();
        try {
            while (c.state == ChickenState.EATING) {
                int mealEnd = c.seatedAt + c.eatTime;
                long remaining = clock.nanosUntil(mealEnd);
                if (remaining <= 0) {
                    advanceTo(mealEnd);   // yemeğim bitti: kalk, yerimi boşalt
                    break;
                }
                c.wakeUp.awaitNanos(remaining);
            }
            return c.fullUntil;
        } finally {
            lock.unlock();
        }
    }

    /**
     * ARAYÜZ İÇİN: bütün tavukların o anki durumunun kopyasını döndürür.
     * Kilit sadece kopyalama süresince (mikrosaniyeler) tutulur; böylece
     * arayüz hiçbir zaman yarım güncellenmiş bir durum görmez
     * (ör. bir tavuk yemlikten kalkmış ama diğeri henüz oturmamış).
     */
    public List<ChickenSnapshot> snapshot() {
        lock.lock();
        try {
            List<ChickenSnapshot> copies = new ArrayList<ChickenSnapshot>();
            for (Chicken c : all) {
                copies.add(new ChickenSnapshot(c));
            }
            return copies;
        } finally {
            lock.unlock();
        }
    }

    // =====================================================================
    //  OLAY İŞLEME (hepsi kilit tutulurken çağrılır)
    // =====================================================================

    /** t anına kadar olması gereken bütün olayları zaman sırasıyla işler. */
    private void advanceTo(int t) {
        while (true) {
            int next = nextEventTime();
            if (next > t) {
                return;
            }
            processEventsAt(next);
        }
    }

    /** Henüz işlenmemiş en erken olayın zamanı. */
    private int nextEventTime() {
        int next = Integer.MAX_VALUE;
        for (Chicken c : all) {
            if (c.state == ChickenState.EATING) {
                next = Math.min(next, mealEnd(c));      // yemeğini bitirme anı
            } else if (c.state == ChickenState.FULL) {
                next = Math.min(next, c.fullUntil);     // acıkma anı
            } else if (c.state == ChickenState.HUNGRY) {
                next = Math.min(next, c.deadline);      // ölüm anı (yer bulamazsa)
            }
        }
        return next;
    }

    /** Aynı saniyedeki olayları sabit bir sırayla işler (sınıf açıklamasındaki 1-5). */
    private void processEventsAt(int t) {
        // 1) Yemeği t'de biten tavuklar kalkar
        for (Chicken c : all) {
            if (c.state == ChickenState.EATING && mealEnd(c) == t) {
                finishMeal(c, t);
            }
        }
        // 2) Tokluğu t'de biten tavuklar acıkır
        List<Chicken> newlyHungry = new ArrayList<Chicken>();
        for (Chicken c : all) {
            if (c.state == ChickenState.FULL && c.fullUntil == t) {
                markHungry(c, t);
                newlyHungry.add(c);
            }
        }
        // 3) Boş yerler EDF ile dağıtılır
        fillFreeSeats(t);
        // 4) Kovma: yeni acıkıp yer bulamayan tavuklar (en aciliden başlayarak)
        //    yemlikteki en rahat tavuktan daha acilse onu kovar.
        newlyHungry.sort(EDF_ORDER);
        for (Chicken c : newlyHungry) {
            if (c.state == ChickenState.HUNGRY) {
                tryPreempt(c, t);
            }
        }
        // 5) Deadline'ı gelmiş ve hâlâ yer bulamamış tavuklar ölür.
        //    (İyileştirme açıksa önce son anda kurtarma denenir; en aciliden başlayarak.)
        List<Chicken> dying = new ArrayList<Chicken>();
        for (Chicken c : all) {
            if (c.state == ChickenState.HUNGRY && c.deadline <= t) {
                dying.add(c);
            }
        }
        dying.sort(EDF_ORDER);
        for (Chicken c : dying) {
            if (lastMomentRescue && tryRescue(c, t)) {
                continue;   // kurtarıldı, ölmüyor
            }
            die(c, c.deadline);
        }
    }

    /**
     * İYİLEŞTİRME - SON ANDA KURTARMA.
     * Ölmek üzere olan tavuk için yemlikte, şimdi kovulsa EN GEÇ tehlikeye girecek tavuğu
     * bulur ve kovar. Kovulan tavuk en az 1 sn tokluk kazanamayacaksa aday sayılmaz.
     * @return true: kurtarıldı (oturdu).  false: uygun aday yok, tavuk ölecek.
     */
    private boolean tryRescue(Chicken dying, int t) {
        Chicken best = null;
        int bestDanger = 0;
        for (Chicken e : eaters) {
            int partialFull = partialFullTime(e, t);
            if (partialFull < 1 && !rescueWithoutLimit) {
                continue;                       // sınır: hiç tokluk kazanamayacaksa kovma
            }
            int danger = t + partialFull + e.starveTime;   // kovulursa tehlikeye gireceği an
            if (best == null || danger > bestDanger || (danger == bestDanger && e.id > best.id)) {
                best = e;
                bestDanger = danger;
            }
        }
        if (best == null) {
            return false;
        }
        kick(best, dying, t, true);
        waiting.remove(dying);
        seat(dying, t);
        rescueCount++;
        return true;
    }

    private void markHungry(Chicken c, int t) {
        c.state = ChickenState.HUNGRY;
        c.hungrySince = t;
        c.deadline = t + c.starveTime;   // MUTLAK deadline
        waiting.add(c);
        log(t, c + " acıktı (deadline: " + c.deadline + ". sn)");
    }

    private void finishMeal(Chicken c, int t) {
        eaters.remove(c);
        c.state = ChickenState.FULL;
        c.mealCount++;
        c.fullUntil = t + c.fullTime;
        log(t, c + " tam doydu, " + c.fullTime + " sn tok kalacak");
        c.wakeUp.signal();       // tavuğun thread'i eat() içinde bekliyorsa uyansın
    }

    /** Boş yer oldukça kuyruğun başındaki (deadline'ı en yakın) tavuğu oturtur. */
    private void fillFreeSeats(int t) {
        while (eaters.size() < capacity && !waiting.isEmpty()) {
            Chicken next = waiting.poll();   // EDF: en acil tavuk
            seat(next, t);
        }
    }

    private void seat(Chicken c, int t) {
        c.state = ChickenState.EATING;
        c.seatedAt = t;
        eaters.add(c);
        int slack = c.deadline - t;      // ölmesine kaç saniye kala yemeğe oturdu
        c.closestCall = Math.min(c.closestCall, slack);
        log(t, c + " yemliğe oturdu (ölümüne " + slack + " sn vardı)");
        c.wakeUp.signal();               // waitForSeat() içinde bekleyen tavuğu uyandır
    }

    /**
     * KOVMA KURALI: Yemlik doluysa ve acil tavuğun deadline'ı, yemlikte
     * deadline'ı en uzak olan ("en rahat") tavuğunkinden daha yakınsa,
     * en rahat tavuk kovulur ve acil tavuk onun yerine oturur.
     */
    private void tryPreempt(Chicken urgent, int t) {
        if (eaters.size() < capacity) {
            return;                                  // boş yer var, kovmaya gerek yok
        }
        Chicken mostRelaxed = mostRelaxedEater();
        if (urgent.deadline < mostRelaxed.deadline) {
            kick(mostRelaxed, urgent, t, false);
            waiting.remove(urgent);
            seat(urgent, t);
        }
    }

    /** Yemlikte deadline'ı en uzak olan tavuk (eşitlikte numarası büyük olan). */
    private Chicken mostRelaxedEater() {
        Chicken best = null;
        for (Chicken e : eaters) {
            if (best == null || EDF_ORDER.compare(e, best) > 0) {
                best = e;
            }
        }
        return best;
    }

    /** Tavuğu masadan kaldırır; yediği süre oranında tokluk verir (karar #3). */
    /** Tavuk şu anda kovulsa kazanacağı tokluk: T_yeni = T * yenen / C (aşağı yuvarlanır). */
    private static int partialFullTime(Chicken c, int t) {
        int eaten = t - c.seatedAt;
        return c.fullTime * eaten / c.eatTime;
    }

    private void kick(Chicken victim, Chicken urgent, int t, boolean rescue) {
        int eaten = t - victim.seatedAt;                          // kaç saniye yiyebildi
        int partialFull = partialFullTime(victim, t);             // T_yeni = T * yenen / C
        eaters.remove(victim);
        victim.state = ChickenState.FULL;
        victim.fullUntil = t + partialFull;
        victim.preemptCount++;
        String why = rescue ? " için, son anda kurtarma" : " için";
        log(t, victim + " KOVULDU (" + urgent + why + "): " + eaten + "/" + victim.eatTime
                + " sn yemişti -> " + partialFull + " sn tok");
        victim.wakeUp.signal();   // eat() içinde bekleyen tavuğu uyandır: "kalk, kovuldun"
    }

    private void die(Chicken c, int t) {
        waiting.remove(c);
        c.state = ChickenState.DEAD;
        c.deathTime = t;
        log(t, "*** " + c + " AÇLIKTAN ÖLDÜ ***");
        c.wakeUp.signal();
    }

    private static int mealEnd(Chicken c) {
        return c.seatedAt + c.eatTime;
    }

    /** Olayı, yemliğin o anki durumuyla birlikte konsola yazar. */
    private void log(int t, String message) {
        List<Chicken> queue = new ArrayList<Chicken>(waiting);
        queue.sort(EDF_ORDER);
        StringBuilder q = new StringBuilder();
        for (Chicken c : queue) {
            q.append(c).append("(").append(c.deadline).append(") ");
        }
        System.out.printf("[%3d sn] %-58s | Yemlik: %-14s | Sıra: %s%n",
                t, message, eaters.toString(), q.toString().trim());
    }
}
