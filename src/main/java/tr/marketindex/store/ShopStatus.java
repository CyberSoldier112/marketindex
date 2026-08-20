package tr.marketindex.store;

import java.util.Locale;

/** Lifecycle state of an indexed shop record. */
public enum ShopStatus {
    /** Sign parsed, container found, stock &gt; 0. */
    ACTIVE,
    /** Sign still there but the container is empty. Kept so price history is not lost. */
    OUT_OF_STOCK,
    /** Sign was broken or could no longer be found during a scan. Removed by /market purge. */
    GONE;

    public static ShopStatus parse(String raw) {
        if (raw == null) {
            return GONE;
        }
        try {
            return valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return GONE;
        }
    }
}
