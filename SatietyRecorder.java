import java.util.List;

/**
 * KAYITÇI: Arka planda çalışan ayrı bir thread.
 * Her saniye (0, 1, 2, ..., 90) bütün tavukların doygunluk yüzdesini kaydeder.
 * 90 saniye dolunca bu kayıttan grafik çizilir.
 *
 * Zamanlama: k. saniyenin kaydını k + 0.4. saniyede alır. Neden 0.4 sn gecikme?
 * Tam k. saniyede olaylar (doyma, acıkma, kovma) işleniyor olabilir. Biraz bekleyip
 * yemliğin o saniyeyi bitirmesini garantiye alıyoruz. Olaylar sadece tam saniyelerde
 * olduğu için k ile k+1 arasında hiçbir şey değişmez; k+0.4'teki durum, k'deki durumdur.
 */
public class SatietyRecorder extends Thread {

    private final FeederMonitor feeder;
    private final SimClock clock;
    private final int duration;

    /** history[tavuk][saniye] = o saniyedeki doygunluk yüzdesi (-100..+100) */
    private final double[][] history;

    public SatietyRecorder(FeederMonitor feeder, SimClock clock, int chickenCount, int duration) {
        super("Kayitci");
        this.feeder = feeder;
        this.clock = clock;
        this.duration = duration;
        this.history = new double[chickenCount][duration + 1];
    }

    @Override
    public void run() {
        try {
            for (int second = 0; second <= duration; second++) {
                clock.sleepUntil(second + 0.4);
                List<ChickenSnapshot> snapshot = feeder.snapshot();   // kilit altında alınmış kopya
                for (int i = 0; i < snapshot.size(); i++) {
                    history[i][second] = snapshot.get(i).satietyAt(second);
                }
            }
        } catch (InterruptedException e) {
            // erken durdurulursa o ana kadarki kayıt kalır
        }
    }

    /**
     * Kaydı döndürür. Sadece bu thread bittikten sonra (join) çağrılmalı;
     * join(), kayıtçının yazdığı her şeyin çağıran thread'e görünür olmasını garanti eder.
     */
    public double[][] getHistory() {
        return history;
    }
}
