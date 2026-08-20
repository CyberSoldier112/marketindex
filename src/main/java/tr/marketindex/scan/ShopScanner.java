package tr.marketindex.scan;

import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.Sign;
import org.bukkit.block.sign.Side;
import org.bukkit.block.sign.SignSide;
import org.bukkit.scheduler.BukkitTask;
import tr.marketindex.MarketIndexPlugin;
import tr.marketindex.config.ConfigModel;
import tr.marketindex.store.BuyOrderRepository;
import tr.marketindex.store.ShopLocation;
import tr.marketindex.store.ShopRepository;
import tr.marketindex.store.ShopRow;
import tr.marketindex.store.ShopSnapshot;
import tr.marketindex.store.ShopStatus;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;

/**
 * Reads shop signs on the main thread and hands the results to the database thread in batches.
 *
 * <p>Scan results accumulate in a lock-free queue and are flushed every five seconds; the read
 * cache is rebuilt from the database after each flush so searches never touch disk.</p>
 */
public final class ShopScanner {

    private static final long FLUSH_INTERVAL_TICKS = 100L; // 5 seconds
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();

    private final MarketIndexPlugin plugin;
    private final ConcurrentLinkedQueue<ShopSnapshot> pending = new ConcurrentLinkedQueue<>();
    private final ConcurrentLinkedQueue<ShopLocation> goneMarks = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean flushing = new AtomicBoolean(false);

    private BukkitTask flushTask;

    public ShopScanner(MarketIndexPlugin plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------ main thread scanning

    /**
     * Reads a single sign block and queues the result.
     *
     * @return the queued snapshot, or empty when the block is not a recognised shop sign
     */
    public Optional<ShopSnapshot> scanSign(Block block) {
        if (block == null) {
            return Optional.empty();
        }
        ConfigModel config = plugin.config();
        if (isBlacklisted(config, block.getWorld().getName())) {
            return Optional.empty();
        }
        BlockState state = block.getState(false);
        if (!(state instanceof Sign sign)) {
            return Optional.empty();
        }
        return scanSign(block, sign, config);
    }

    private Optional<ShopSnapshot> scanSign(Block block, Sign sign, ConfigModel config) {
        ParsedSign parsed = null;
        for (Side side : Side.values()) {
            SignSide signSide = sign.getSide(side);
            Optional<ParsedSign> attempt = plugin.signParser().parse(plainLines(signSide));
            if (attempt.isPresent()) {
                parsed = attempt.get();
                break;
            }
        }
        if (parsed == null) {
            return Optional.empty();
        }
        return Optional.of(queue(block, parsed, config));
    }

    /**
     * Builds and queues a snapshot from an already parsed sign. Used by {@code SignChangeEvent},
     * where the new text is only available from the event itself.
     */
    public ShopSnapshot queue(Block block, ParsedSign parsed, ConfigModel config) {
        Container container = ContainerCounter.findContainer(block, config.containerSearchRadius);
        int stock = container == null ? 0 : ContainerCounter.countStock(container, parsed.material(), config.ignoreNbt);

        String ownerName = parsed.owner() == null || parsed.owner().isBlank() ? "unknown" : parsed.owner();
        UUID ownerUuid = lookupUuid(ownerName);

        ShopSnapshot snapshot = new ShopSnapshot(
                block.getWorld().getName(),
                block.getX(),
                block.getY(),
                block.getZ(),
                ownerUuid,
                ownerName,
                parsed.material(),
                parsed.bundleAmount(),
                parsed.sellPrice(),
                parsed.buyPrice(),
                parsed.unitPrice(),
                stock,
                stock > 0 ? ShopStatus.ACTIVE : ShopStatus.OUT_OF_STOCK,
                System.currentTimeMillis());
        pending.add(snapshot);
        return snapshot;
    }

    /** Scans every sign in a chunk. Main thread only. */
    public int scanChunk(Chunk chunk) {
        ConfigModel config = plugin.config();
        if (isBlacklisted(config, chunk.getWorld().getName())) {
            return 0;
        }
        int found = 0;
        for (BlockState state : chunk.getTileEntities(false)) {
            if (!(state instanceof Sign sign)) {
                continue;
            }
            Block block = sign.getBlock();
            if (scanSign(block, sign, config).isPresent()) {
                found++;
            }
        }
        return found;
    }

    /**
     * Re-reads every shop sign around a container - used when an inventory is closed or a
     * container is broken, so stock changes show up immediately instead of at the next chunk load.
     */
    public void refreshAround(Location center) {
        if (center == null || center.getWorld() == null) {
            return;
        }
        ConfigModel config = plugin.config();
        if (isBlacklisted(config, center.getWorld().getName())) {
            return;
        }
        // +2 covers signs attached to the far half of a double chest, whose inventory location
        // is the midpoint between both halves.
        int radius = config.containerSearchRadius + 2;
        Block origin = center.getBlock();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    Block block = origin.getRelative(dx, dy, dz);
                    if (!(block.getState(false) instanceof Sign sign)) {
                        continue;
                    }
                    scanSign(block, sign, config);
                }
            }
        }
    }

    /** Flags a sign as {@code GONE}; the row survives until {@code /market purge}. */
    public void markGone(Block block) {
        if (block == null) {
            return;
        }
        goneMarks.add(ShopLocation.of(block));
    }

    public static String[] plainLines(SignSide side) {
        List<net.kyori.adventure.text.Component> components = side.lines();
        String[] lines = new String[4];
        for (int i = 0; i < 4; i++) {
            lines[i] = i < components.size() ? PLAIN.serialize(components.get(i)).trim() : "";
        }
        return lines;
    }

    private static boolean isBlacklisted(ConfigModel config, String world) {
        return config.worldsBlacklist.contains(world.toLowerCase(java.util.Locale.ROOT));
    }

    /** Non-blocking name lookup - never hits Mojang's API from the main thread. */
    private static UUID lookupUuid(String name) {
        if (name == null || name.isBlank() || "unknown".equals(name)) {
            return null;
        }
        OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(name);
        return cached == null ? null : cached.getUniqueId();
    }

    // ------------------------------------------------------------------------------ flushing

    public void start() {
        flushTask = Bukkit.getScheduler().runTaskTimerAsynchronously(
                plugin, this::flush, FLUSH_INTERVAL_TICKS, FLUSH_INTERVAL_TICKS);
    }

    public void stop() {
        if (flushTask != null) {
            flushTask.cancel();
            flushTask = null;
        }
    }

    /** Drains the queues and writes them, then rebuilds the read cache. Never blocks a caller. */
    public CompletableFuture<Integer> flush() {
        if (!flushing.compareAndSet(false, true)) {
            return CompletableFuture.completedFuture(0);
        }
        Batch batch = drain();
        if (batch.isEmpty()) {
            flushing.set(false);
            return CompletableFuture.completedFuture(0);
        }
        if (!plugin.database().isOpen()) {
            flushing.set(false);
            return CompletableFuture.completedFuture(0);
        }
        return plugin.database()
                .submit(connection -> write(connection, batch))
                .whenComplete((written, throwable) -> {
                    flushing.set(false);
                    if (throwable != null) {
                        plugin.getLogger().log(Level.SEVERE, "Failed to flush shop index writes",
                                tr.marketindex.store.Database.unwrap(throwable));
                    }
                });
    }

    /**
     * Final flush during {@code onDisable}: the scheduler is already gone, so this runs the
     * write directly on the calling thread. Blocking shutdown briefly beats losing scan results.
     */
    public int flushBlocking() {
        Batch batch = drain();
        if (batch.isEmpty() || !plugin.database().isOpen()) {
            return 0;
        }
        try {
            return plugin.database().runNow(connection -> write(connection, batch));
        } catch (SQLException ex) {
            plugin.getLogger().log(Level.SEVERE, "Failed to flush pending writes on shutdown", ex);
            return 0;
        }
    }

    private Batch drain() {
        // Later snapshots of the same sign supersede earlier ones, so one flush can never
        // produce two rows for one location.
        Map<String, ShopSnapshot> snapshots = new LinkedHashMap<>();
        ShopSnapshot snapshot;
        while ((snapshot = pending.poll()) != null) {
            snapshots.put(snapshot.key(), snapshot);
        }
        Set<ShopLocation> gone = new LinkedHashSet<>();
        ShopLocation location;
        while ((location = goneMarks.poll()) != null) {
            gone.add(location);
            // A sign broken after it was scanned must not be resurrected by that stale snapshot.
            snapshots.remove(location.key());
        }
        return new Batch(new ArrayList<>(snapshots.values()), gone);
    }

    private int write(java.sql.Connection connection, Batch batch) throws SQLException {
        long now = System.currentTimeMillis();
        ConfigModel config = plugin.config();

        int written = ShopRepository.upsert(connection, batch.snapshots(), config.writeBatchSize);
        ShopRepository.markGone(connection, batch.gone(), now);
        BuyOrderRepository.deleteExpired(connection, now);

        List<ShopRow> rows = ShopRepository.loadAll(connection);
        plugin.shopIndex().replace(rows);

        if (config.wtbNotifyOnMatch && !batch.snapshots().isEmpty()) {
            Map<String, ShopRow> byKey = new HashMap<>(rows.size());
            for (ShopRow row : rows) {
                byKey.put(row.key(), row);
            }
            List<ShopRow> touched = new ArrayList<>(batch.snapshots().size());
            for (ShopSnapshot queued : batch.snapshots()) {
                ShopRow row = byKey.get(queued.key());
                if (row != null) {
                    touched.add(row);
                }
            }
            plugin.wtbNotifier().process(connection, touched, now);
        }
        return written;
    }

    private record Batch(List<ShopSnapshot> snapshots, Set<ShopLocation> gone) {
        boolean isEmpty() {
            return snapshots.isEmpty() && gone.isEmpty();
        }
    }
}
