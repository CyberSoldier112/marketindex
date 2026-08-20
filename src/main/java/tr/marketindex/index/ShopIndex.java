package tr.marketindex.index;

import org.bukkit.Location;
import org.bukkit.Material;
import tr.marketindex.store.ShopRow;
import tr.marketindex.store.ShopStatus;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * In-memory read cache of the shop table.
 *
 * <p>Rebuilt on the database thread after every flush and published by swapping immutable maps,
 * so {@code /market search} answers from the main thread without any locking or disk IO.</p>
 */
public final class ShopIndex {

    private volatile Map<Material, List<ShopRow>> byMaterial = Collections.emptyMap();
    private volatile Map<UUID, List<ShopRow>> byOwner = Collections.emptyMap();
    private volatile Map<Long, ShopRow> byId = Collections.emptyMap();
    private volatile int size;

    /** Replaces the whole cache. Safe to call from any thread. */
    public void replace(List<ShopRow> rows) {
        Map<Material, List<ShopRow>> materials = new EnumMap<>(Material.class);
        Map<UUID, List<ShopRow>> owners = new HashMap<>();
        Map<Long, ShopRow> ids = new HashMap<>(rows.size());

        for (ShopRow row : rows) {
            if (row.status() == ShopStatus.GONE) {
                continue;
            }
            materials.computeIfAbsent(row.material(), key -> new ArrayList<>()).add(row);
            if (row.ownerUuid() != null) {
                owners.computeIfAbsent(row.ownerUuid(), key -> new ArrayList<>()).add(row);
            }
            ids.put(row.id(), row);
        }
        materials.replaceAll((material, list) -> List.copyOf(list));
        owners.replaceAll((owner, list) -> List.copyOf(list));

        this.byMaterial = Collections.unmodifiableMap(materials);
        this.byOwner = Collections.unmodifiableMap(owners);
        this.byId = Collections.unmodifiableMap(ids);
        this.size = ids.size();
    }

    public int size() {
        return size;
    }

    public List<ShopRow> byMaterial(Material material) {
        return byMaterial.getOrDefault(material, List.of());
    }

    public List<ShopRow> byOwner(UUID owner) {
        return byOwner.getOrDefault(owner, List.of());
    }

    /** Falls back to a name scan for owners whose UUID was never resolved. */
    public List<ShopRow> byOwnerName(String name) {
        List<ShopRow> matches = new ArrayList<>();
        for (ShopRow row : byId.values()) {
            if (row.ownerName().equalsIgnoreCase(name)) {
                matches.add(row);
            }
        }
        return matches;
    }

    public ShopRow byId(long id) {
        return byId.get(id);
    }

    /**
     * Ordered search result.
     *
     * <p>Sorting is two-level: in-stock and freshly verified shops come first, then out-of-stock
     * ones, then anything that has not been re-verified within {@code stale-after-days}. Within a
     * tier the cheapest unit price wins.</p>
     */
    public List<ShopRow> search(Material material, Filter filter, Location viewer,
                                int maxDistanceBlocks, long staleBefore, Set<Long> favorites) {
        List<ShopRow> candidates = byMaterial(material);
        if (candidates.isEmpty()) {
            return List.of();
        }
        List<ShopRow> result = new ArrayList<>(candidates.size());
        for (ShopRow row : candidates) {
            if (filter.requireSell() && (row.sellPrice() == null || row.sellPrice() <= 0)) {
                continue;
            }
            if (filter.requireBuy() && (row.buyPrice() == null || row.buyPrice() <= 0)) {
                continue;
            }
            if (filter.inStockOnly() && !row.inStock()) {
                continue;
            }
            if (maxDistanceBlocks > 0 && viewer != null) {
                if (viewer.getWorld() == null || !viewer.getWorld().getName().equals(row.world())) {
                    continue;
                }
                if (distance(viewer, row) > maxDistanceBlocks) {
                    continue;
                }
            }
            result.add(row);
        }

        Set<Long> pinned = favorites == null ? Set.of() : favorites;
        result.sort(Comparator
                .comparingInt((ShopRow row) -> pinned.contains(row.id()) ? 0 : 1)
                .thenComparingInt(row -> tier(row, staleBefore))
                .thenComparingDouble(ShopRow::unitPrice)
                .thenComparing(ShopRow::ownerName, String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    /** 0 = fresh and stocked, 1 = fresh but empty, 2 = stale, 3 = stale and empty. */
    private static int tier(ShopRow row, long staleBefore) {
        int tier = row.stale(staleBefore) ? 2 : 0;
        return tier + (row.inStock() ? 0 : 1);
    }

    public static double distance(Location viewer, ShopRow row) {
        double dx = viewer.getX() - row.x();
        double dy = viewer.getY() - row.y();
        double dz = viewer.getZ() - row.z();
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /**
     * @param requireSell only shops that sell the item to players
     * @param requireBuy  only shops that buy the item from players
     * @param inStockOnly hide empty shops entirely
     */
    public record Filter(boolean requireSell, boolean requireBuy, boolean inStockOnly) {
        public static final Filter NONE = new Filter(false, false, false);
    }
}
