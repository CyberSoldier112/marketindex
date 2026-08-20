package tr.marketindex.cmd.sub;

import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import tr.marketindex.MarketIndexPlugin;
import tr.marketindex.cmd.Subcommand;
import tr.marketindex.config.Messages;
import tr.marketindex.util.Numbers;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code /market scan <world>} and {@code /market scan radius <blocks>}.
 *
 * <p>Both feed the shared {@link tr.marketindex.scan.ChunkScanQueue}, so a scan is spread over
 * ticks at {@code scan.max-chunks-per-tick} instead of freezing the server. The world form only
 * walks currently loaded chunks - forcing every region file of a world into memory would be far
 * more disruptive than useful. Use the radius form around a shopping district to cover chunks
 * that are not loaded.</p>
 */
public final class ScanCommand implements Subcommand {

    private static final int MAX_RADIUS_BLOCKS = 4096;

    private final MarketIndexPlugin plugin;

    public ScanCommand(MarketIndexPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String name() {
        return "scan";
    }

    @Override
    public String permission() {
        return "marketindex.admin";
    }

    @Override
    public String usage() {
        return "<world|radius <blocks>>";
    }

    @Override
    public String description() {
        return "Queue a manual scan";
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length == 0) {
            plugin.messages().error(sender, "Usage: /market scan " + usage());
            return;
        }
        if (args[0].equalsIgnoreCase("radius")) {
            scanRadius(sender, args);
            return;
        }
        scanWorld(sender, args[0]);
    }

    private void scanWorld(CommandSender sender, String worldName) {
        World world = Bukkit.getWorld(worldName);
        if (world == null) {
            plugin.messages().error(sender, "Unknown world: <white><world></white>",
                    Messages.ph("world", worldName));
            return;
        }
        if (plugin.config().worldsBlacklist.contains(world.getName().toLowerCase(Locale.ROOT))) {
            plugin.messages().error(sender, "That world is on the scan blacklist.");
            return;
        }
        Chunk[] loaded = world.getLoadedChunks();
        for (Chunk chunk : loaded) {
            plugin.chunkQueue().enqueueForced(world, chunk.getX(), chunk.getZ());
        }
        plugin.messages().send(sender, "<green>Queued <white><count></white> loaded chunk(s) in "
                        + "<white><world></white>.</green> <gray>Scanning at <rate> chunk(s) per tick.</gray>",
                Messages.ph("count", loaded.length),
                Messages.ph("world", world.getName()),
                Messages.ph("rate", plugin.config().maxChunksPerTick));
    }

    private void scanRadius(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.messages().error(sender, "Only players can scan around themselves. Use /market scan <world>.");
            return;
        }
        if (args.length < 2) {
            plugin.messages().error(sender, "Usage: /market scan radius <blocks>");
            return;
        }
        Integer blocks = Numbers.parsePositiveInt(args[1]);
        if (blocks == null) {
            plugin.messages().error(sender, "Radius must be a positive whole number of blocks.");
            return;
        }
        blocks = Math.min(blocks, MAX_RADIUS_BLOCKS);

        Location origin = player.getLocation();
        World world = origin.getWorld();
        if (world == null) {
            return;
        }
        if (plugin.config().worldsBlacklist.contains(world.getName().toLowerCase(Locale.ROOT))) {
            plugin.messages().error(sender, "That world is on the scan blacklist.");
            return;
        }
        int chunkRadius = Math.max(1, blocks >> 4);
        int centerX = origin.getBlockX() >> 4;
        int centerZ = origin.getBlockZ() >> 4;

        List<int[]> targets = new ArrayList<>();
        for (int x = centerX - chunkRadius; x <= centerX + chunkRadius; x++) {
            for (int z = centerZ - chunkRadius; z <= centerZ + chunkRadius; z++) {
                targets.add(new int[]{x, z});
            }
        }
        for (int[] target : targets) {
            plugin.chunkQueue().enqueueForced(world, target[0], target[1]);
        }
        plugin.messages().send(sender, "<green>Queued <white><count></white> chunk(s) within "
                        + "<white><blocks></white> blocks.</green> <gray>Scanning at <rate> chunk(s) per tick.</gray>",
                Messages.ph("count", targets.size()),
                Messages.ph("blocks", blocks),
                Messages.ph("rate", plugin.config().maxChunksPerTick));
    }

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            List<String> options = new ArrayList<>();
            options.add("radius");
            for (World world : Bukkit.getWorlds()) {
                options.add(world.getName());
            }
            String prefix = args[0].toLowerCase(Locale.ROOT);
            options.removeIf(option -> !option.toLowerCase(Locale.ROOT).startsWith(prefix));
            return options;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("radius")) {
            return List.of("64", "128", "256");
        }
        return List.of();
    }
}
