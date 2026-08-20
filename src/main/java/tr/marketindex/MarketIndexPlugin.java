package tr.marketindex;

import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.command.PluginCommand;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import tr.marketindex.cmd.MarketCommand;
import tr.marketindex.cmd.MarketTabCompleter;
import tr.marketindex.config.ConfigModel;
import tr.marketindex.config.Messages;
import tr.marketindex.index.ShopIndex;
import tr.marketindex.index.WtbNotifier;
import tr.marketindex.scan.ChunkScanQueue;
import tr.marketindex.scan.ScanListener;
import tr.marketindex.scan.ShopScanner;
import tr.marketindex.scan.SignParser;
import tr.marketindex.store.Database;
import tr.marketindex.store.ShopRepository;
import tr.marketindex.store.ShopRow;
import tr.marketindex.ui.GuiListener;

import java.util.List;
import java.util.Locale;
import java.util.logging.Level;

/**
 * MarketIndex - a passive search layer over whatever sign-shop plugin a server already runs.
 *
 * <p>MarketIndex owns no shops, moves no money and needs no economy plugin. It reads signs,
 * counts the container behind them and makes the result searchable.</p>
 */
public final class MarketIndexPlugin extends JavaPlugin implements Listener {

    private volatile ConfigModel config;
    private final Messages messages = new Messages();

    private Database database;
    private ShopIndex shopIndex;
    private volatile SignParser signParser;
    private ShopScanner scanner;
    private ChunkScanQueue chunkQueue;
    private WtbNotifier wtbNotifier;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        reloadSettings();

        this.shopIndex = new ShopIndex();
        this.wtbNotifier = new WtbNotifier(this);
        this.database = new Database(this, getDataFolder().toPath().resolve(config.databaseFile));

        try {
            database.open(config.vacuumOnStartup);
        } catch (Exception ex) {
            getLogger().log(Level.SEVERE, "Could not open the MarketIndex database - disabling.", ex);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        this.scanner = new ShopScanner(this);
        this.chunkQueue = new ChunkScanQueue(this);

        getServer().getPluginManager().registerEvents(new ScanListener(this), this);
        getServer().getPluginManager().registerEvents(new GuiListener(), this);
        getServer().getPluginManager().registerEvents(this, this);

        MarketCommand marketCommand = new MarketCommand(this);
        PluginCommand command = getCommand("market");
        if (command == null) {
            getLogger().severe("The 'market' command is missing from plugin.yml - disabling.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        command.setExecutor(marketCommand);
        command.setTabCompleter(new MarketTabCompleter(marketCommand));

        loadIndex();
        scanner.start();
        chunkQueue.start();
        queueAlreadyLoadedChunks();

        getLogger().info("MarketIndex enabled with " + config.signFormats.size() + " sign format(s).");
    }

    @Override
    public void onDisable() {
        // Stop producing new work first, then drain whatever is still queued.
        if (chunkQueue != null) {
            chunkQueue.stop();
        }
        if (scanner != null) {
            scanner.stop();
        }
        getServer().getScheduler().cancelTasks(this);

        if (database != null && database.isOpen()) {
            if (scanner != null) {
                int written = scanner.flushBlocking();
                if (written > 0) {
                    getLogger().info("Flushed " + written + " pending shop record(s) on shutdown.");
                }
            }
            database.close();
        }
        getLogger().info("MarketIndex disabled.");
    }

    /** Re-reads config.yml and swaps in a fresh, fully built model. */
    public void reloadSettings() {
        reloadConfig();
        ConfigModel loaded = ConfigModel.load(getConfig(), getLogger());
        this.config = loaded;
        this.messages.setPrefix(loaded.messagePrefix);
        // A new parser picks up changed aliases and formats, and forgets old "unknown item" warnings.
        this.signParser = new SignParser(loaded, getLogger());
    }

    private void loadIndex() {
        database.submit(ShopRepository::loadAll).whenComplete((rows, throwable) -> {
            if (throwable != null) {
                getLogger().log(Level.SEVERE, "Could not load the shop index", Database.unwrap(throwable));
                return;
            }
            List<ShopRow> loaded = rows == null ? List.of() : rows;
            shopIndex.replace(loaded);
            getLogger().info("Loaded " + loaded.size() + " indexed shop(s).");
        });
    }

    /** Worlds are already up when a plugin enables, so their loaded chunks need queueing manually. */
    private void queueAlreadyLoadedChunks() {
        if (!config.scanOnChunkLoad) {
            return;
        }
        int queued = 0;
        for (World world : getServer().getWorlds()) {
            if (config.worldsBlacklist.contains(world.getName().toLowerCase(Locale.ROOT))) {
                continue;
            }
            for (Chunk chunk : world.getLoadedChunks()) {
                chunkQueue.enqueue(world, chunk.getX(), chunk.getZ());
                queued++;
            }
        }
        if (queued > 0) {
            getLogger().info("Queued " + queued + " already loaded chunk(s) for the initial scan.");
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        if (wtbNotifier != null) {
            wtbNotifier.forget(event.getPlayer().getUniqueId());
        }
    }

    // ------------------------------------------------------------------------------ accessors

    public ConfigModel config() {
        return config;
    }

    public Messages messages() {
        return messages;
    }

    public Database database() {
        return database;
    }

    public ShopIndex shopIndex() {
        return shopIndex;
    }

    public SignParser signParser() {
        return signParser;
    }

    public ShopScanner scanner() {
        return scanner;
    }

    public ChunkScanQueue chunkQueue() {
        return chunkQueue;
    }

    public WtbNotifier wtbNotifier() {
        return wtbNotifier;
    }

    /**
     * Hops back to the main thread from a database callback.
     *
     * <p>Silently drops the task when the plugin is already disabled - otherwise every in-flight
     * query would blow up with {@code IllegalPluginAccessException} during shutdown.</p>
     */
    public void runSync(Runnable task) {
        if (!isEnabled()) {
            return;
        }
        getServer().getScheduler().runTask(this, task);
    }
}
