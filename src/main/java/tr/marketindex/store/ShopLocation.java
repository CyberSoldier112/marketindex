package tr.marketindex.store;

import org.bukkit.block.Block;

/** Immutable block coordinate of a shop sign, safe to hand to the database thread. */
public record ShopLocation(String world, int x, int y, int z) {

    public static ShopLocation of(Block block) {
        return new ShopLocation(block.getWorld().getName(), block.getX(), block.getY(), block.getZ());
    }

    public String key() {
        return ShopSnapshot.locationKey(world, x, y, z);
    }
}
