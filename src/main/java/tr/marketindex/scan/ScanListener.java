package tr.marketindex.scan;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.Sign;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.Inventory;
import tr.marketindex.MarketIndexPlugin;
import tr.marketindex.config.ConfigModel;

import java.util.List;
import java.util.Optional;

/**
 * The three scan triggers: chunk loads, targeted refreshes when a shop changes, and everything
 * driven by {@code /market scan}.
 */
public final class ScanListener implements Listener {

    private final MarketIndexPlugin plugin;

    public ScanListener(MarketIndexPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChunkLoad(ChunkLoadEvent event) {
        ConfigModel config = plugin.config();
        if (!config.scanOnChunkLoad || event.isNewChunk()) {
            return;
        }
        plugin.chunkQueue().enqueueDelayed(event.getChunk());
    }

    /** A newly written sign becomes searchable immediately. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSignChange(SignChangeEvent event) {
        ConfigModel config = plugin.config();
        String[] lines = new String[4];
        List<net.kyori.adventure.text.Component> components = event.lines();
        for (int i = 0; i < 4; i++) {
            lines[i] = i < components.size()
                    ? net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                            .serialize(components.get(i)).trim()
                    : "";
        }
        Optional<ParsedSign> parsed = plugin.signParser().parse(lines);
        if (parsed.isEmpty()) {
            return;
        }
        Block block = event.getBlock();
        if (config.worldsBlacklist.contains(block.getWorld().getName().toLowerCase(java.util.Locale.ROOT))) {
            return;
        }
        // Run a tick later so the sign block itself already carries the new text.
        plugin.runSync(() -> plugin.scanner().queue(block, parsed.get(), plugin.config()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        BlockState state = block.getState(false);
        if (state instanceof Sign) {
            plugin.scanner().markGone(block);
            return;
        }
        if (state instanceof Container) {
            // The container is gone; its signs need to drop to zero stock.
            Location location = block.getLocation();
            plugin.runSync(() -> plugin.scanner().refreshAround(location));
        }
    }

    /** Somebody restocked or emptied a shop container - refresh the attached signs right away. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClose(InventoryCloseEvent event) {
        Inventory inventory = event.getInventory();
        Location location = inventory.getLocation();
        if (location == null || location.getWorld() == null) {
            return;
        }
        if (!(inventory.getHolder() instanceof Container) && !isDoubleChest(inventory)) {
            return;
        }
        plugin.scanner().refreshAround(location);
    }

    private static boolean isDoubleChest(Inventory inventory) {
        return inventory.getHolder() instanceof org.bukkit.block.DoubleChest;
    }
}
