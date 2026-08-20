package tr.marketindex.cmd.sub;

import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import tr.marketindex.MarketIndexPlugin;
import tr.marketindex.cmd.MarketTabCompleter;
import tr.marketindex.cmd.Subcommand;
import tr.marketindex.config.ConfigModel;
import tr.marketindex.config.Messages;
import tr.marketindex.index.ShopIndex;
import tr.marketindex.store.Database;
import tr.marketindex.store.ShopRepository;
import tr.marketindex.store.ShopRow;
import tr.marketindex.ui.SearchGui;
import tr.marketindex.util.Locations;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;

/** {@code /market search <item> [--sell|--buy] [--instock]} */
public final class SearchCommand implements Subcommand {

    private final MarketIndexPlugin plugin;

    public SearchCommand(MarketIndexPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String name() {
        return "search";
    }

    @Override
    public String permission() {
        return "marketindex.use";
    }

    @Override
    public String usage() {
        return "<item> [--sell|--buy] [--instock]";
    }

    @Override
    public String description() {
        return "Find shops that trade an item";
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.messages().error(sender, "Only players can open the search menu. Use /market price <item> instead.");
            return;
        }
        if (args.length == 0) {
            plugin.messages().error(sender, "Usage: /market search " + usage());
            return;
        }

        boolean requireSell = false;
        boolean requireBuy = false;
        boolean inStockOnly = false;
        List<String> itemParts = new ArrayList<>();
        for (String arg : args) {
            switch (arg.toLowerCase(java.util.Locale.ROOT)) {
                case "--sell" -> requireSell = true;
                case "--buy" -> requireBuy = true;
                case "--instock" -> inStockOnly = true;
                default -> itemParts.add(arg);
            }
        }
        if (itemParts.isEmpty()) {
            plugin.messages().error(sender, "Usage: /market search " + usage());
            return;
        }

        Material material = plugin.signParser().resolveMaterial(String.join("_", itemParts));
        if (material == null) {
            plugin.messages().error(sender, "Unknown item: <white><item></white>",
                    Messages.ph("item", String.join(" ", itemParts)));
            return;
        }

        ConfigModel config = plugin.config();
        ShopIndex.Filter filter = new ShopIndex.Filter(requireSell, requireBuy, inStockOnly);

        // The cache is read on the main thread (microseconds); only the favorites lookup and the
        // demand log touch the database, and both do so asynchronously.
        plugin.database().submit(connection -> ShopRepository.favorites(connection, player.getUniqueId()))
                .whenComplete((favorites, throwable) -> {
                    Set<Long> pinned = throwable == null && favorites != null ? favorites : Set.of();
                    if (throwable != null) {
                        plugin.getLogger().log(Level.WARNING, "Could not load favorites",
                                Database.unwrap(throwable));
                    }
                    plugin.runSync(
                            () -> openResults(player, material, filter, config, pinned));
                });
    }

    private void openResults(Player player, Material material, ShopIndex.Filter filter,
                             ConfigModel config, Set<Long> favorites) {
        if (!player.isOnline()) {
            return;
        }
        long now = System.currentTimeMillis();
        List<ShopRow> results = plugin.shopIndex().search(
                material,
                filter,
                player.getLocation(),
                config.maxDistanceBlocks,
                config.staleBeforeMillis(now),
                favorites);

        boolean hadResults = !results.isEmpty();
        plugin.database().submit(connection -> {
            ShopRepository.logSearch(connection, material, hadResults, now);
            return null;
        });

        if (!hadResults) {
            plugin.messages().send(player,
                    "<yellow>No indexed shop trades <white><item></white> right now.</yellow> "
                            + "<gray>Leave a buy order with <white>/market wtb add <item> <amount> <price></white>.</gray>",
                    Messages.ph("item", Locations.prettyMaterial(material)));
            return;
        }
        new SearchGui(plugin, player, material, results, favorites).open();
    }

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            return MarketTabCompleter.completeMaterials(args[0], 40);
        }
        List<String> flags = new ArrayList<>(List.of("--sell", "--buy", "--instock"));
        String prefix = args[args.length - 1].toLowerCase(java.util.Locale.ROOT);
        flags.removeIf(flag -> !flag.startsWith(prefix));
        return flags;
    }
}
