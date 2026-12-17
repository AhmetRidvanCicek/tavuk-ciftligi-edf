import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.swing.BorderFactory;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.Timer;

/**
 * Ana pencere: üstte zaman ve yemlik bilgisi, ortada 10 tavuk paneli, altta renk açıklaması.
 *
 * ÖNEMLİ (Swing kuralı): Swing bileşenleri thread-safe DEĞİLDİR. Onlara sadece
 * Swing'in kendi thread'i (Event Dispatch Thread, EDT) dokunmalıdır. Tavuk
 * thread'leri ekrana hiç dokunmaz. Bunun yerine bir javax.swing.Timer her 100 ms'de
 * bir refresh() metodunu EDT üzerinde çalıştırır; refresh() yemlikten anlık kopya
 * alır ve panelleri günceller.
 */
public class FarmWindow extends JFrame {

    private final FeederMonitor feeder;
    private final SimClock clock;
    private final int duration;

    private final List<ChickenPanel> panels = new ArrayList<ChickenPanel>();
    private final JLabel timeLabel = new JLabel();
    private final JProgressBar timeBar = new JProgressBar(0, 1000);
    private final JLabel feederLabel = new JLabel();
    private final Timer refreshTimer;

    public FarmWindow(String scenarioName, int[][] data, FeederMonitor feeder, SimClock clock, int duration) {
        super("Tavuk Çiftliği - Kesintili (Preemptive) EDF Simülasyonu  [" + scenarioName + "]");
        this.feeder = feeder;
        this.clock = clock;
        this.duration = duration;
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);

        // ---- Üst bilgi çubuğu ----
        timeLabel.setFont(timeLabel.getFont().deriveFont(Font.BOLD, 16f));
        feederLabel.setFont(feederLabel.getFont().deriveFont(14f));
        timeBar.setPreferredSize(new java.awt.Dimension(300, 18));
        JPanel timeRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
        timeRow.add(timeLabel);
        timeRow.add(timeBar);
        JPanel header = new JPanel(new GridLayout(2, 1, 0, 4));
        header.setBorder(BorderFactory.createEmptyBorder(8, 8, 4, 8));
        header.add(timeRow);
        header.add(feederLabel);

        // ---- 10 tavuk paneli (2 satır x 5 sütun) ----
        JPanel grid = new JPanel(new GridLayout(2, 5, 6, 6));
        grid.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        for (int i = 0; i < data.length; i++) {
            ChickenPanel p = new ChickenPanel(i, data[i][0], data[i][1], data[i][2]);
            panels.add(p);
            grid.add(p);
        }

        // ---- Renk açıklaması ----
        JPanel legend = new JPanel(new FlowLayout(FlowLayout.CENTER, 14, 4));
        legend.add(legendChip("YİYOR", ChickenPanel.EATING_COLOR, Color.BLACK));
        legend.add(legendChip("TOK", ChickenPanel.FULL_COLOR, Color.BLACK));
        legend.add(legendChip("ACIKTI (sarı → kırmızı: ölüme yaklaşıyor)", ChickenPanel.HUNGRY_COLOR, Color.BLACK));
        legend.add(legendChip("ÖLÜ", ChickenPanel.DEAD_COLOR, Color.WHITE));

        getContentPane().add(header, BorderLayout.NORTH);
        getContentPane().add(grid, BorderLayout.CENTER);
        getContentPane().add(legend, BorderLayout.SOUTH);
        setSize(1400, 560);
        setLocationRelativeTo(null);

        // Her 100 ms'de bir refresh() -> çubuklar saniye içinde de akıcı ilerler
        refreshTimer = new Timer(100, new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                refresh();
            }
        });
    }

    /** Simülasyon başlayınca Main çağırır. */
    public void startRefreshing() {
        refresh();
        refreshTimer.start();
    }

    /** EDT üzerinde çalışır: yemlikten kopya al, ekranı güncelle. */
    private void refresh() {
        double now = Math.min(clock.now(), duration);
        List<ChickenSnapshot> snapshot = feeder.snapshot();

        for (int i = 0; i < panels.size(); i++) {
            panels.get(i).update(snapshot.get(i), now);
        }

        // Üst bilgi: zaman, yemlikte kimler var, sırada kimler bekliyor
        timeLabel.setText(String.format(Locale.US, "Zaman: %5.1f / %d sn", now, duration));
        timeBar.setValue((int) (now / duration * 1000));

        StringBuilder eating = new StringBuilder();
        List<ChickenSnapshot> queue = new ArrayList<ChickenSnapshot>();
        int dead = 0;
        int preempts = 0;
        for (ChickenSnapshot s : snapshot) {
            if (s.state == ChickenState.EATING) {
                eating.append("T").append(s.id).append("  ");
            } else if (s.state == ChickenState.HUNGRY) {
                queue.add(s);
            } else if (s.state == ChickenState.DEAD) {
                dead++;
            }
            preempts += s.preemptCount;
        }
        // Sırayı EDF düzeninde göster (deadline'ı en yakın önce)
        java.util.Collections.sort(queue, new java.util.Comparator<ChickenSnapshot>() {
            @Override
            public int compare(ChickenSnapshot a, ChickenSnapshot b) {
                return a.deadline != b.deadline ? Integer.compare(a.deadline, b.deadline)
                        : Integer.compare(a.id, b.id);
            }
        });
        StringBuilder waiting = new StringBuilder();
        for (ChickenSnapshot s : queue) {
            waiting.append("T").append(s.id).append(" (").append(s.deadline).append(". sn)  ");
        }
        feederLabel.setText("Yemlikte: " + (eating.length() == 0 ? "-" : eating.toString())
                + "     |     Sırada (EDF): " + (waiting.length() == 0 ? "-" : waiting.toString())
                + "     |     Ölü: " + dead + "     |     Toplam kovma: " + preempts);

        if (clock.now() >= duration) {
            timeLabel.setText("Zaman: " + duration + " / " + duration + " sn  -  SİMÜLASYON BİTTİ");
            refreshTimer.stop();
        }
    }

    /**
     * 90 saniye dolunca Main çağırır (EDT üzerinde): grafik penceresini açar ve
     * grafiği PNG olarak kaydeder.
     */
    public void showChart(double[][] history, int[] deathTimes, String scenarioName, String fileTag, String csvPath) {
        SatietyChart chart = new SatietyChart(history, deathTimes, scenarioName);

        String pngInfo;
        File png = new File("grafik_" + fileTag + ".png");
        try {
            chart.saveAsPng(png, 1400, 800);
            pngInfo = "Grafik kaydedildi: " + png.getAbsolutePath();
        } catch (Exception e) {
            pngInfo = "Grafik PNG olarak kaydedilemedi: " + e.getMessage();
        }
        System.out.println(pngInfo);

        JLabel info = new JLabel("  " + pngInfo + "      |      Saniyelik kayıt (CSV): " + csvPath);
        info.setBorder(BorderFactory.createEmptyBorder(4, 4, 6, 4));

        JFrame frame = new JFrame("Doygunluk Grafiği (0-90 sn) - " + scenarioName);
        frame.getContentPane().add(chart, BorderLayout.CENTER);
        frame.getContentPane().add(info, BorderLayout.SOUTH);
        frame.pack();
        frame.setLocationRelativeTo(this);
        frame.setVisible(true);
    }

    private static JLabel legendChip(String text, Color bg, Color fg) {
        JLabel chip = new JLabel("  " + text + "  ");
        chip.setOpaque(true);
        chip.setBackground(bg);
        chip.setForeground(fg);
        chip.setBorder(BorderFactory.createLineBorder(Color.DARK_GRAY));
        return chip;
    }
}
