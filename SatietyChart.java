import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.Icon;
import javax.swing.JPanel;

/**
 * 90 saniyelik DOYGUNLUK GRAFİĞİ.
 *   Yatay eksen: zaman (0..90 sn)
 *   Dikey eksen: doygunluk yüzdesi (-%100 açlıktan ölüm ... +%100 tam tokluk)
 *   10 tavuk = 10 farklı renkte çizgi.
 *
 * 10 rengi birbirinden ayırmak zor olduğu için kimlik sadece renge bırakılmadı:
 *   - T0-T4 düz çizgi, T5-T9 kesik çizgi
 *   - her çizginin sağ ucunda tavuğun adı yazar
 *   - ölen tavuğun öldüğü yere X işareti ve yazı konur
 *   - üstteki açıklamada (lejant) bir tavuğa tıklayınca onun çizgisi öne çıkar
 *
 * Çizim kodu render() içinde: hem ekrana (paintComponent) hem PNG dosyasına
 * (saveAsPng) aynı metod çizer.
 */
public class SatietyChart extends JPanel {

    /** Her tavuğun çizgi rengi (panellerdeki küçük çizgi işaretiyle aynı). */
    public static final Color[] SERIES_COLORS = {
            new Color(0x257DE0), // T0 mavi
            new Color(0xF47230), // T1 turuncu
            new Color(0x00B894), // T2 su yeşili
            new Color(0xF2A600), // T3 sarı
            new Color(0xEE7FAC), // T4 pembe
            new Color(0x008A17), // T5 yeşil
            new Color(0x6A4CE2), // T6 mor
            new Color(0xEC4647), // T7 kırmızı
            new Color(0x8F6B00), // T8 zeytin
            new Color(0xC2185B), // T9 koyu pembe
    };

    private static final Color TEXT = new Color(0x191919);
    private static final Color TEXT_SECONDARY = new Color(0x666666);
    private static final Color GRID = new Color(0xE6E6E6);
    private static final Color AXIS = new Color(0x9E9E9E);

    private final double[][] history;   // [tavuk][saniye]
    private final int[] deathTimes;     // ölmediyse -1
    private final String scenarioName;
    private final int duration;

    private int highlighted = -1;       // lejantta tıklanan tavuk (-1: hiçbiri)
    private final Rectangle[] legendHitAreas;

    public SatietyChart(double[][] history, int[] deathTimes, String scenarioName) {
        this.history = history;
        this.deathTimes = deathTimes;
        this.scenarioName = scenarioName;
        this.duration = history[0].length - 1;
        this.legendHitAreas = new Rectangle[history.length];
        setBackground(Color.WHITE);
        setPreferredSize(new Dimension(1300, 760));

        // Lejantta bir tavuğa tıklayınca onu vurgula; tekrar tıklayınca (veya boş yere) vurguyu kaldır
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int clicked = -1;
                for (int i = 0; i < legendHitAreas.length; i++) {
                    if (legendHitAreas[i] != null && legendHitAreas[i].contains(e.getPoint())) {
                        clicked = i;
                    }
                }
                highlighted = (clicked == highlighted) ? -1 : clicked;
                repaint();
            }
        });
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        render((Graphics2D) g, getWidth(), getHeight());
    }

    /** Grafiği PNG dosyası olarak kaydeder (rapora eklemek için). */
    public void saveAsPng(File file, int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        int saved = highlighted;
        highlighted = -1;               // dosyada bütün tavuklar eşit görünsün
        render(g, width, height);
        highlighted = saved;
        g.dispose();
        ImageIO.write(image, "png", file);
    }

    // =====================================================================
    //  ÇİZİM
    // =====================================================================

    private void render(Graphics2D g, int w, int h) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, w, h);

        // Çizim alanının kenarları
        int x0 = 110;
        int x1 = w - 90;
        int y0 = 118;
        int y1 = h - 70;

        drawTitleAndLegend(g, x0);
        drawGridAndAxes(g, x0, x1, y0, y1);

        // Çizgiler: önce soluk olanlar, en son vurgulanan (en üstte görünsün)
        Shape oldClip = g.getClip();
        g.clipRect(x0, y0 - 3, x1 - x0, y1 - y0 + 6);
        for (int i = 0; i < history.length; i++) {
            if (i != highlighted) {
                drawSeries(g, i, x0, x1, y0, y1);
            }
        }
        if (highlighted >= 0) {
            drawSeries(g, highlighted, x0, x1, y0, y1);
        }
        g.setClip(oldClip);

        drawDeathMarkers(g, x0, x1, y0, y1);
        drawEndLabels(g, x1, y0, y1);
    }

    private void drawTitleAndLegend(Graphics2D g, int x0) {
        g.setColor(TEXT);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 18));
        g.drawString("Tavukların Doygunluk Durumu (0-" + duration + " sn)  -  " + scenarioName, x0, 34);
        g.setColor(TEXT_SECONDARY);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 13));
        g.drawString("+%100 = tam tok   |   0 = acıkma anı   |   -%100 = açlıktan ölüm.   "
                + "Lejantta bir tavuğa tıklayınca çizgisi öne çıkar.", x0, 56);

        // Lejant: [çizgi örneği] T0   [çizgi örneği] T1 ...
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
        FontMetrics fm = g.getFontMetrics();
        int x = x0;
        int y = 86;
        for (int i = 0; i < history.length; i++) {
            String name = "Tavuk " + i + (deathTimes[i] >= 0 ? " (öldü)" : "");
            boolean faded = highlighted >= 0 && highlighted != i;
            g.setColor(faded ? fade(SERIES_COLORS[i]) : SERIES_COLORS[i]);
            g.setStroke(seriesStroke(i, 3f));
            g.drawLine(x, y - 5, x + 26, y - 5);
            g.setColor(faded ? fade(TEXT) : TEXT);
            g.drawString(name, x + 32, y);
            int width = 32 + fm.stringWidth(name);
            legendHitAreas[i] = new Rectangle(x - 4, y - 18, width + 8, 26);
            x += width + 22;
        }
    }

    private void drawGridAndAxes(Graphics2D g, int x0, int x1, int y0, int y1) {
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 13));
        FontMetrics fm = g.getFontMetrics();

        // Yatay kılavuz çizgileri ve dikey eksen yazıları
        int[] levels = {100, 50, 0, -50, -100};
        String[] names = {"+%100", "+%50", "0", "-%50", "-%100"};
        String[] notes = {"tam tok", "", "acıktı", "", "ölüm"};
        for (int k = 0; k < levels.length; k++) {
            int y = yOf(levels[k], y0, y1);
            if (levels[k] == 0) {
                g.setColor(AXIS);
                g.setStroke(new BasicStroke(1.5f));
            } else {
                g.setColor(GRID);
                g.setStroke(new BasicStroke(1f));
            }
            g.drawLine(x0, y, x1, y);
            g.setColor(TEXT_SECONDARY);
            g.drawString(names[k], x0 - 10 - fm.stringWidth(names[k]), y + 5);
            if (!notes[k].isEmpty()) {
                g.drawString(notes[k], x0 - 10 - fm.stringWidth(notes[k]), y + 20);
            }
        }

        // Yatay eksen: 0, 10, 20, ... 90 sn
        g.setStroke(new BasicStroke(1f));
        for (int t = 0; t <= duration; t += 10) {
            int x = xOf(t, x0, x1);
            g.setColor(GRID);
            g.drawLine(x, y0, x, y1);
            g.setColor(AXIS);
            g.drawLine(x, y1, x, y1 + 5);
            g.setColor(TEXT_SECONDARY);
            String label = String.valueOf(t);
            g.drawString(label, x - fm.stringWidth(label) / 2, y1 + 22);
        }
        g.setColor(AXIS);
        g.drawRect(x0, y0, x1 - x0, y1 - y0);

        // Eksen başlıkları
        g.setColor(TEXT);
        String xTitle = "Zaman (saniye)";
        g.drawString(xTitle, (x0 + x1) / 2 - fm.stringWidth(xTitle) / 2, y1 + 46);
        AffineTransform old = g.getTransform();
        g.rotate(-Math.PI / 2);
        String yTitle = "Doygunluk (%)";
        g.drawString(yTitle, -(y0 + y1) / 2 - fm.stringWidth(yTitle) / 2, 22);
        g.setTransform(old);
    }

    private void drawSeries(Graphics2D g, int i, int x0, int x1, int y0, int y1) {
        Path2D.Double path = new Path2D.Double();
        for (int t = 0; t <= duration; t++) {
            double x = xOf(t, x0, x1);
            double y = yOfExact(history[i][t], y0, y1);
            if (t == 0) {
                path.moveTo(x, y);
            } else {
                path.lineTo(x, y);
            }
        }
        boolean isHighlighted = i == highlighted;
        boolean faded = highlighted >= 0 && !isHighlighted;
        g.setColor(faded ? fade(SERIES_COLORS[i]) : SERIES_COLORS[i]);
        g.setStroke(seriesStroke(i, isHighlighted ? 3.5f : 2f));
        g.draw(path);
    }

    /** Ölen tavuğun öldüğü noktaya X işareti ve "T6 öldü (15. sn)" yazısı. */
    private void drawDeathMarkers(Graphics2D g, int x0, int x1, int y0, int y1) {
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
        int stack = 0;   // yan yana ölümlerde yazılar üst üste binmesin
        for (int i = 0; i < history.length; i++) {
            if (deathTimes[i] < 0) {
                continue;
            }
            int x = xOf(deathTimes[i], x0, x1);
            int y = yOf(-100, y0, y1);
            boolean faded = highlighted >= 0 && highlighted != i;
            g.setColor(faded ? fade(SERIES_COLORS[i]) : SERIES_COLORS[i]);
            g.setStroke(new BasicStroke(2.5f));
            g.drawLine(x - 6, y - 6, x + 6, y + 6);
            g.drawLine(x - 6, y + 6, x + 6, y - 6);
            g.setColor(faded ? fade(TEXT) : TEXT);
            g.drawString("T" + i + " öldü (" + deathTimes[i] + ". sn)", x + 6, y - 12 - 16 * stack);
            stack++;
        }
    }

    /** Her çizginin sağ ucuna tavuğun adı; yazılar üst üste binmesin diye aralarını açar. */
    private void drawEndLabels(Graphics2D g, int x1, int y0, int y1) {
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        final int[] targetY = new int[history.length];
        List<Integer> order = new ArrayList<Integer>();
        for (int i = 0; i < history.length; i++) {
            targetY[i] = yOf(history[i][duration], y0, y1);
            order.add(i);
        }
        Collections.sort(order, new Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                return Integer.compare(targetY[a], targetY[b]);
            }
        });
        int gap = 14;
        int[] labelY = new int[history.length];
        int previous = Integer.MIN_VALUE;
        for (int i : order) {                         // yukarıdan aşağı: üsttekinden en az 'gap' aşağıda
            labelY[i] = Math.max(targetY[i], previous + gap);
            previous = labelY[i];
        }
        int overflow = previous - (y1 + 4);           // alta taştıysa hepsini yukarı kaydır
        if (overflow > 0) {
            for (int i = 0; i < labelY.length; i++) {
                labelY[i] -= overflow;
            }
        }
        for (int i = 0; i < history.length; i++) {
            boolean faded = highlighted >= 0 && highlighted != i;
            g.setColor(faded ? fade(SERIES_COLORS[i]) : SERIES_COLORS[i]);
            g.setStroke(new BasicStroke(1.5f));
            g.drawLine(x1, targetY[i], x1 + 10, labelY[i]);
            g.setColor(faded ? fade(TEXT) : TEXT);
            g.drawString("T" + i, x1 + 14, labelY[i] + 4);
        }
    }

    // ---------------- yardımcılar ----------------

    private int xOf(double t, int x0, int x1) {
        return (int) Math.round(x0 + t / duration * (x1 - x0));
    }

    private int yOf(double value, int y0, int y1) {
        return (int) Math.round(yOfExact(value, y0, y1));
    }

    private double yOfExact(double value, int y0, int y1) {
        return y0 + (100.0 - value) / 200.0 * (y1 - y0);
    }

    /** T0-T4 düz çizgi, T5-T9 kesik çizgi. */
    static Stroke seriesStroke(int i, float width) {
        if (i < 5) {
            return new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
        }
        return new BasicStroke(width, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10f,
                new float[]{9f, 5f}, 0f);
    }

    private static Color fade(Color c) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), 45);
    }

    /** Tavuk panellerinin başlığında görünen küçük çizgi işareti (grafikteki rengiyle aynı). */
    public static class SeriesIcon implements Icon {
        private final int index;

        public SeriesIcon(int index) {
            this.index = index;
        }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(Color.WHITE);
            g2.fillRoundRect(x, y, getIconWidth(), getIconHeight(), 4, 4);
            g2.setColor(SERIES_COLORS[index]);
            g2.setStroke(seriesStroke(index, 3f));
            int mid = y + getIconHeight() / 2;
            g2.drawLine(x + 3, mid, x + getIconWidth() - 3, mid);
            g2.dispose();
        }

        @Override
        public int getIconWidth() {
            return 26;
        }

        @Override
        public int getIconHeight() {
            return 12;
        }
    }
}
