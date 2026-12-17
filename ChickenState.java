/**
 * Bir tavuğun olabileceği 4 durum.
 * Her durumun yanında ekranda/konsolda görünecek Türkçe adı var.
 */
public enum ChickenState {
    FULL("TOK"),        // yemiş, tok; T süresi dolana kadar yemliğe ihtiyacı yok
    HUNGRY("ACIKTI"),   // acıkmış; yemlikte yer bekliyor, ölüm geri sayımı (S) işliyor
    EATING("YİYOR"),    // yemlikte yiyor
    DEAD("ÖLÜ");        // deadline'ı kaçırdı (açlıktan öldü)

    private final String label;

    ChickenState(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
