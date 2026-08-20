package tr.marketindex.util;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/** Number formatting helpers shared by chat output and GUI lore. */
public final class Numbers {

    private static final DecimalFormat MONEY =
            new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(Locale.ROOT));
    private static final DecimalFormat PLAIN =
            new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(Locale.ROOT));

    private Numbers() {
    }

    public static String money(double value) {
        synchronized (MONEY) {
            return MONEY.format(round(value));
        }
    }

    public static String count(long value) {
        synchronized (PLAIN) {
            return PLAIN.format(value);
        }
    }

    /** Two decimal places is plenty for a price index and keeps lore lines short. */
    public static double round(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return 0.0D;
        }
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    /** Parses a user supplied price; returns {@code null} when it is not a usable positive number. */
    public static Double parsePositive(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            double value = Double.parseDouble(raw.trim().replace(',', '.'));
            if (Double.isNaN(value) || Double.isInfinite(value) || value <= 0) {
                return null;
            }
            return value;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /** Parses a user supplied whole number; returns {@code null} when it is not positive. */
    public static Integer parsePositiveInt(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            int value = Integer.parseInt(raw.trim());
            return value > 0 ? value : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
