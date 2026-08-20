package tr.marketindex.index;

import org.bukkit.Material;
import tr.marketindex.config.PriceMetric;
import tr.marketindex.store.ShopRow;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Unit-price statistics for one material.
 *
 * <p>The median is the headline number on purpose: a single troll shop selling one diamond for
 * 1,000,000 would wreck an average, but barely moves a median.</p>
 */
public record PriceStats(Material material,
                         int sellers,
                         long totalStock,
                         double min,
                         double median,
                         double max,
                         double average) {

    /** Builds statistics from shops that actually sell the item and have stock. */
    public static Optional<PriceStats> of(Material material, Collection<ShopRow> rows) {
        List<Double> prices = new ArrayList<>();
        Set<String> owners = new HashSet<>();
        long stock = 0;

        for (ShopRow row : rows) {
            if (!row.inStock() || row.sellPrice() == null || row.sellPrice() <= 0 || row.unitPrice() <= 0) {
                continue;
            }
            prices.add(row.unitPrice());
            owners.add(row.ownerName().toLowerCase(java.util.Locale.ROOT));
            stock += row.stock();
        }
        if (prices.isEmpty()) {
            return Optional.empty();
        }
        Collections.sort(prices);

        double sum = 0;
        for (double price : prices) {
            sum += price;
        }
        return Optional.of(new PriceStats(
                material,
                owners.size(),
                stock,
                prices.get(0),
                median(prices),
                prices.get(prices.size() - 1),
                sum / prices.size()));
    }

    /** Assumes {@code sorted} is already ascending and non-empty. */
    static double median(List<Double> sorted) {
        int size = sorted.size();
        int middle = size / 2;
        if (size % 2 == 1) {
            return sorted.get(middle);
        }
        return (sorted.get(middle - 1) + sorted.get(middle)) / 2.0D;
    }

    public double headline(PriceMetric metric) {
        return switch (metric) {
            case MIN -> min;
            case AVERAGE -> average;
            case MEDIAN -> median;
        };
    }
}
