/**
 * Ödevde verilen test veri setleri.
 * Her satır bir tavuk: { C, T, S }  (hepsi saniye)
 *   C = tam doyma süresi, T = tok kalma süresi, S = açlığa dayanma süresi (ölüm eşiği)
 */
public class Scenario {

    /** Ödevin 6. bölümündeki "zorlayıcı" veri seti. */
    public static final int[][] ORIGINAL = {
            {15, 20, 25},  // Tavuk 0
            {4, 15, 6},    // Tavuk 1
            {12, 25, 22},  // Tavuk 2
            {5, 12, 7},    // Tavuk 3
            {15, 30, 28},  // Tavuk 4
            {6, 18, 8},    // Tavuk 5
            {10, 22, 15},  // Tavuk 6
            {3, 10, 4},    // Tavuk 7
            {14, 28, 24},  // Tavuk 8
            {7, 19, 10},   // Tavuk 9
    };

    /** Ödevin sorusu: Tavuk0 S=10, Tavuk2 S=11, Tavuk8 S=12 yapılırsa ne olur? */
    public static int[][] modified() {
        int[][] data = new int[ORIGINAL.length][];
        for (int i = 0; i < ORIGINAL.length; i++) {
            data[i] = ORIGINAL[i].clone();
        }
        data[0][2] = 10;
        data[2][2] = 11;
        data[8][2] = 12;
        return data;
    }

    /** Lab demosunda verilen yeni veri seti. */
    public static final int[][] DEMO = {
            {14, 5, 6},    // Tavuk 0
            {6, 5, 4},     // Tavuk 1
            {12, 6, 7},    // Tavuk 2
            {5, 5, 3},     // Tavuk 3
            {15, 4, 6},    // Tavuk 4
            {7, 6, 4},     // Tavuk 5
            {10, 4, 3},    // Tavuk 6
            {4, 4, 3},     // Tavuk 7
            {12, 5, 5},    // Tavuk 8
            {7, 5, 4},     // Tavuk 9
    };

    /** Komut satırından gelen isme göre veri setini seçer: "orijinal", "degistirilmis" veya "demo". */
    public static int[][] byName(String name) {
        if (name.equalsIgnoreCase("degistirilmis") || name.equalsIgnoreCase("değiştirilmiş")) {
            return modified();
        }
        if (name.equalsIgnoreCase("demo")) {
            return DEMO;
        }
        if (name.equalsIgnoreCase("orijinal")) {
            return ORIGINAL;
        }
        // Yanlış yazılmış bir adı sessizce orijinale çevirmek yerine açıkça hata ver
        throw new IllegalArgumentException("Bilinmeyen veri seti: '" + name
                + "'. Geçerli adlar: orijinal, degistirilmis, demo");
    }
}
