import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Font;
import java.awt.GridLayout;
import java.util.Locale;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingConstants;

/**
 * Tek bir tavuğun ekrandaki kutusu.
 *
 *  +-----------------------------+
 *  | Tavuk 7      C=3 T=10 S=4   |   <- başlık
 *  |           YİYOR             |   <- durum (arka plan rengi de duruma göre değişir)
 *  | Yeme   [=======    ] 2.1/3  |   <- 1. çubuk: yeme ilerlemesi
 *  | Tokluk [           ] 0/10   |   <- 2. çubuk: kalan tokluk
 *  | Ölüme  [===========] güvende|   <- 3. çubuk: ölüm eşiği geri sayımı
 *  | Doygunluk: +70%  Öğün: 2 ... |   <- grafikteki değerin aynısı
 *  +-----------------------------+
 *
 * Bu sınıf sadece Swing'in kendi thread'inde (EDT) kullanılır.
 */
public class ChickenPanel extends JPanel {

    // Durum renkleri (arka plan)
    static final Color EATING_COLOR = new Color(0xA5D6A7);  // yeşil
    static final Color FULL_COLOR = new Color(0x90CAF9);    // mavi
    static final Color HUNGRY_COLOR = new Color(0xFFE082);  // sarı (yeni acıktı)
    static final Color DANGER_COLOR = new Color(0xEF5350);  // kırmızı (ölüme çok az kaldı)
    static final Color DEAD_COLOR = new Color(0x424242);    // koyu gri

    private static final Color DANGER_BAR = new Color(0xC62828);  // ölüm çubuğu: aç iken kırmızı
    private static final Color SAFE_BAR = new Color(0x757575);    // ölüm çubuğu: güvendeyken gri

    private static final int BAR_MAX = 1000; // çubuklar 0..1000 arası: akıcı görünsün diye

    static {
        // Çubukların üstündeki yazı renkleri (Swing'in varsayılanı çok soluk):
        // dolu kısmın üstünde beyaz, boş kısmın üstünde koyu gri.
        javax.swing.UIManager.put("ProgressBar.selectionForeground", Color.WHITE);
        javax.swing.UIManager.put("ProgressBar.selectionBackground", new Color(0x212121));
    }

    private final JLabel titleLabel = new JLabel();
    private final JLabel stateLabel = new JLabel("", SwingConstants.CENTER);
    private final JLabel statsLabel = new JLabel();
    private final JLabel[] rowLabels = new JLabel[3];
    private final JProgressBar eatBar = makeBar(new Color(0x2E7D32));
    private final JProgressBar fullBar = makeBar(new Color(0x1565C0));
    private final JProgressBar starveBar = makeBar(DANGER_BAR);

    public ChickenPanel(int id, int eatTime, int fullTime, int starveTime) {
        super(new BorderLayout(4, 4));
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Color.DARK_GRAY, 1),
                BorderFactory.createEmptyBorder(6, 8, 6, 8)));

        titleLabel.setText("Tavuk " + id + "     C=" + eatTime + "  T=" + fullTime + "  S=" + starveTime);
        titleLabel.setIcon(new SatietyChart.SeriesIcon(id));   // grafikteki çizgi rengi
        titleLabel.setFont(titleLabel.getFont().deriveFont(Font.BOLD, 13f));
        stateLabel.setFont(stateLabel.getFont().deriveFont(Font.BOLD, 22f));

        JPanel top = transparentPanel(new GridLayout(2, 1));
        top.add(titleLabel);
        top.add(stateLabel);

        JPanel bars = transparentPanel(new GridLayout(3, 1, 0, 4));
        bars.add(row(0, "Yeme", eatBar));
        bars.add(row(1, "Tokluk", fullBar));
        bars.add(row(2, "Ölüme", starveBar));

        add(top, BorderLayout.NORTH);
        add(bars, BorderLayout.CENTER);
        add(statsLabel, BorderLayout.SOUTH);
    }

    /** Arayüz her 100 ms'de bir bunu çağırır: panel, tavuğun kopyasına göre yeniden boyanır. */
    public void update(ChickenSnapshot s, double now) {
        // 1) Durum yazısı ve arka plan rengi
        stateLabel.setText(s.state.label());
        Color bg;
        switch (s.state) {
            case EATING:
                bg = EATING_COLOR;
                break;
            case FULL:
                bg = FULL_COLOR;
                break;
            case HUNGRY:
                // Aç tavuğun rengi ölüme yaklaştıkça sarıdan kırmızıya döner
                double danger = 1.0 - s.starveRemaining(now) / s.starveTime;
                bg = mix(HUNGRY_COLOR, DANGER_COLOR, danger);
                break;
            default:
                bg = DEAD_COLOR;
        }
        setBackground(bg);
        Color text = s.state == ChickenState.DEAD ? Color.WHITE : Color.BLACK;
        titleLabel.setForeground(text);
        stateLabel.setForeground(text);
        statsLabel.setForeground(text);
        for (JLabel l : rowLabels) {
            l.setForeground(text);
        }

        // 2) Üç çubuk
        double eaten = s.eatenSeconds(now);
        setBar(eatBar, eaten / s.eatTime, fmt(eaten) + " / " + s.eatTime + " sn");

        double fullLeft = s.fullRemaining(now);
        setBar(fullBar, fullLeft / s.fullTime, fmt(fullLeft) + " / " + s.fullTime + " sn");

        double starveLeft = s.starveRemaining(now);
        String starveText;
        if (s.state == ChickenState.HUNGRY) {
            starveText = fmt(starveLeft) + " / " + s.starveTime + " sn";
            starveBar.setForeground(DANGER_BAR);     // geri sayım işliyor: kırmızı
        } else if (s.state == ChickenState.DEAD) {
            starveText = "öldü (" + s.deathTime + ". sn)";
        } else {
            starveText = "güvende (S=" + s.starveTime + " sn)";
            starveBar.setForeground(SAFE_BAR);       // yiyor veya tok: geri sayım durdu, gri
        }
        setBar(starveBar, starveLeft / s.starveTime, starveText);

        // 3) Alt satır
        statsLabel.setText(String.format(Locale.US, "Doygunluk: %+.0f%%     Öğün: %d     Kovulma: %d",
                s.satietyAt(now), s.mealCount, s.preemptCount));
    }

    // ---------------- yardımcılar ----------------

    private JPanel row(int index, String name, JProgressBar bar) {
        JLabel label = new JLabel(name);
        label.setPreferredSize(new java.awt.Dimension(50, 18));
        rowLabels[index] = label;
        JPanel p = transparentPanel(new BorderLayout(6, 0));
        p.add(label, BorderLayout.WEST);
        p.add(bar, BorderLayout.CENTER);
        return p;
    }

    private static JPanel transparentPanel(java.awt.LayoutManager layout) {
        JPanel p = new JPanel(layout);
        p.setOpaque(false);   // arka plan rengimiz görünsün
        return p;
    }

    private static JProgressBar makeBar(Color color) {
        JProgressBar bar = new JProgressBar(0, BAR_MAX);
        bar.setStringPainted(true);       // çubuğun üstünde yazı göster
        bar.setForeground(color);
        bar.setBackground(Color.WHITE);
        return bar;
    }

    private static void setBar(JProgressBar bar, double fraction, String text) {
        bar.setValue((int) Math.round(Math.max(0, Math.min(1, fraction)) * BAR_MAX));
        bar.setString(text);
    }

    /** İki rengi karıştırır: t=0 -> a, t=1 -> b. */
    private static Color mix(Color a, Color b, double t) {
        t = Math.max(0, Math.min(1, t));
        return new Color(
                (int) (a.getRed() + (b.getRed() - a.getRed()) * t),
                (int) (a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                (int) (a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }

    private static String fmt(double seconds) {
        return String.format(Locale.US, "%.1f", seconds);
    }
}
