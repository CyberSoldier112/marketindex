package tr.marketindex.store;

import org.bukkit.Material;

import java.util.UUID;

/**
 * A shop as observed by a main-thread scan. Contains no live Bukkit objects, so it can safely
 * be handed to the database thread.
 */
public record ShopSnapshot(String world,
                           int x,
                           int y,
                           int z,
                           UUID ownerUuid,
                           String ownerName,
                           Material material,
                           int bundleAmount,
                           Double sellPrice,
                           Double buyPrice,
                           double unitPrice,
                           int stock,
                           ShopStatus status,
                           long lastSeen) {

    public String key() {
        return locationKey(world, x, y, z);
    }

    public static String locationKey(String world, int x, int y, int z) {
        return world + ':' + x + ':' + y + ':' + z;
    }
}
