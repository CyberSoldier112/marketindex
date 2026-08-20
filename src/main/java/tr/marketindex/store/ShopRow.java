package tr.marketindex.store;

import org.bukkit.Material;

import java.util.UUID;

/** A shop row as stored in the database, including its generated id. */
public record ShopRow(long id,
                      String world,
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
        return ShopSnapshot.locationKey(world, x, y, z);
    }

    public boolean inStock() {
        return stock > 0 && status == ShopStatus.ACTIVE;
    }

    public boolean stale(long staleBefore) {
        return lastSeen < staleBefore;
    }
}
