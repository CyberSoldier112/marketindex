package tr.marketindex.config;

import java.util.Locale;

/** Which number {@code /market price} highlights as "the" price of an item. */
public enum PriceMetric {
    MEDIAN,
    MIN,
    AVERAGE;

    public static PriceMetric parse(String raw, PriceMetric fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            return valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }

    public String display() {
        return name().charAt(0) + name().substring(1).toLowerCase(Locale.ROOT);
    }
}
