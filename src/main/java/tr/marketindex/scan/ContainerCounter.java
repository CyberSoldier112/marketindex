package tr.marketindex.scan;

import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.WallSign;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/**
 * Locates the container a shop sign belongs to and counts the matching stock inside it.
 *
 * <p>Must be called from the main server thread - it reads live block state.</p>
 */
public final class ContainerCounter {

    private ContainerCounter() {
    }

    /**
     * Finds the container for a sign: first the block the sign is attached to, then the block
     * below it, then a cube of {@code radius} blocks around the sign.
     *
     * @return the container, or {@code null} when the sign is not attached to one
     */
    public static Container findContainer(Block signBlock, int radius) {
        Container attached = asContainer(attachedBlock(signBlock));
        if (attached != null) {
            return attached;
        }
        Container below = asContainer(signBlock.getRelative(BlockFace.DOWN));
        if (below != null) {
            return below;
        }
        if (radius <= 0) {
            return null;
        }
        // Closest blocks first so a sign between two chests picks the nearer one.
        for (int distance = 1; distance <= radius; distance++) {
            for (int dx = -distance; dx <= distance; dx++) {
                for (int dy = -distance; dy <= distance; dy++) {
                    for (int dz = -distance; dz <= distance; dz++) {
                        int chebyshev = Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz)));
                        if (chebyshev != distance) {
                            continue;
                        }
                        Container candidate = asContainer(signBlock.getRelative(dx, dy, dz));
                        if (candidate != null) {
                            return candidate;
                        }
                    }
                }
            }
        }
        return null;
    }

    /** The block a sign is mounted on: behind it for wall signs, below it for sign posts. */
    public static Block attachedBlock(Block signBlock) {
        BlockData data = signBlock.getBlockData();
        if (data instanceof WallSign wallSign) {
            return signBlock.getRelative(wallSign.getFacing().getOppositeFace());
        }
        return signBlock.getRelative(BlockFace.DOWN);
    }

    private static Container asContainer(Block block) {
        // Cheap gate first: reading block state for every air block around a sign is wasted work.
        if (block == null || block.getType().isAir()) {
            return null;
        }
        BlockState state = block.getState(false);
        return state instanceof Container container ? container : null;
    }

    /**
     * Counts matching items in the container.
     *
     * <p>For a double chest {@link Container#getInventory()} already returns the combined
     * inventory of both halves, so a double chest is counted exactly once no matter which half
     * the sign points at.</p>
     */
    public static int countStock(Container container, Material material, boolean ignoreNbt) {
        Inventory inventory = container.getInventory();
        int total = 0;
        for (ItemStack stack : inventory.getContents()) {
            if (stack == null || stack.getType() != material) {
                continue;
            }
            if (!ignoreNbt && !isPlain(stack)) {
                continue;
            }
            total += stack.getAmount();
            if (total < 0) {
                return Integer.MAX_VALUE;
            }
        }
        return total;
    }

    /** A stack with no custom name, enchantments or custom model data. */
    @SuppressWarnings("deprecation")
    private static boolean isPlain(ItemStack stack) {
        if (!stack.hasItemMeta()) {
            return true;
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return true;
        }
        return !meta.hasDisplayName() && !meta.hasEnchants() && !meta.hasCustomModelData();
    }
}
