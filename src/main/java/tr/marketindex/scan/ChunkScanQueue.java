package tr.marketindex.scan;

import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.scheduler.BukkitTask;
import tr.marketindex.MarketIndexPlugin;
import tr.marketindex.config.ConfigModel;

import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.logging.Level;

/**
 * Throttled chunk scanning queue.
 *
 * <p>Chunk-load scans are opportunistic: if the chunk unloaded again before its turn came up, it
 * is simply skipped. Manual {@code /market scan} entries are "forced" - they load the chunk with
 * a plugin ticket and release it right after. Either way at most
 * {@code scan.max-chunks-per-tick} chunks are touched per tick, which is what keeps a full scan
 * of a busy shopping district from tanking TPS.</p>
 */
public final class ChunkScanQueue {

    private final MarketIndexPlugin plugin;
    private final ConcurrentLinkedDeque<Entry> queue = new ConcurrentLinkedDeque<>();
    private final Set<String> queued = ConcurrentHashMap.newKeySet();

    private BukkitTask task;

    public ChunkScanQueue(MarketIndexPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 1L);
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        queue.clear();
        queued.clear();
    }

    public int pending() {
        return queue.size();
    }

    /** Queues a chunk that is currently loaded; skipped later if it unloads in the meantime. */
    public void enqueue(World world, int chunkX, int chunkZ) {
        add(new Entry(world.getName(), chunkX, chunkZ, false), false);
    }

    /** Queues a chunk and loads it if needed - used by {@code /market scan}. */
    public void enqueueForced(World world, int chunkX, int chunkZ) {
        add(new Entry(world.getName(), chunkX, chunkZ, true), true);
    }

    /** Queues a freshly loaded chunk after the configured settle delay. */
    public void enqueueDelayed(Chunk chunk) {
        ConfigModel config = plugin.config();
        int delay = config.chunkScanDelayTicks;
        World world = chunk.getWorld();
        int x = chunk.getX();
        int z = chunk.getZ();
        if (delay <= 0) {
            enqueue(world, x, z);
            return;
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (world.isChunkLoaded(x, z)) {
                enqueue(world, x, z);
            }
        }, delay);
    }

    private void add(Entry entry, boolean priority) {
        ConfigModel config = plugin.config();
        if (config.worldsBlacklist.contains(entry.world().toLowerCase(Locale.ROOT))) {
            return;
        }
        if (!queued.add(entry.key())) {
            return;
        }
        if (priority) {
            queue.addFirst(entry);
        } else {
            queue.addLast(entry);
        }
    }

    private void tick() {
        int budget = plugin.config().maxChunksPerTick;
        for (int i = 0; i < budget; i++) {
            Entry entry = queue.poll();
            if (entry == null) {
                return;
            }
            queued.remove(entry.key());
            process(entry);
        }
    }

    private void process(Entry entry) {
        World world = Bukkit.getWorld(entry.world());
        if (world == null) {
            return;
        }
        if (world.isChunkLoaded(entry.x(), entry.z())) {
            scan(world.getChunkAt(entry.x(), entry.z()));
            return;
        }
        if (!entry.forced()) {
            return;
        }
        world.addPluginChunkTicket(entry.x(), entry.z(), plugin);
        world.getChunkAtAsync(entry.x(), entry.z(), false).whenComplete((chunk, throwable) -> {
            // Bukkit API is main-thread only, so hop back before touching the chunk.
            plugin.runSync(() -> {
                try {
                    if (throwable != null) {
                        plugin.getLogger().log(Level.WARNING, "Could not load chunk "
                                + entry.x() + "," + entry.z() + " in " + entry.world() + " for scanning", throwable);
                    } else if (chunk != null) {
                        scan(chunk);
                    }
                } finally {
                    world.removePluginChunkTicket(entry.x(), entry.z(), plugin);
                }
            });
        });
    }

    private void scan(Chunk chunk) {
        plugin.scanner().scanChunk(chunk);
    }

    private record Entry(String world, int x, int z, boolean forced) {
        String key() {
            return world + ':' + x + ':' + z;
        }
    }
}
