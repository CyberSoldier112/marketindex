package tr.marketindex.cmd.sub;

import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import tr.marketindex.MarketIndexPlugin;
import tr.marketindex.cmd.MarketTabCompleter;
import tr.marketindex.cmd.Subcommand;
import tr.marketindex.config.ConfigModel;
import tr.marketindex.config.Messages;
import tr.marketindex.index.PriceStats;
import tr.marketindex.store.BuyOrder;
import tr.marketindex.store.BuyOrderRepository;
import tr.marketindex.store.Database;
import tr.marketindex.store.ShopRow;
import tr.marketindex.util.Locations;
import tr.marketindex.util.Numbers;

import java.util.List;
import java.util.Optional;
import java.util.logging.Level;

/** {@code /market price <item>} - min / median / max unit price plus the best standing offer. */
public final class PriceCommand implements Subcommand {

    private final MarketIndexPlugin plugin;

    public PriceCommand(MarketIndexPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String name() {
        return "price";
    }

    @Override
    public String permission() {
        return "marketindex.use";
    }

    @Override
    public String usage() {
        return "<item>";
    }

    @Override
    public String description() {
        return "Price index for an item";
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length == 0) {
            plugin.messages().error(sender, "Usage: /market price " + usage());
            return;
        }
        Material material = plugin.signParser().resolveMaterial(String.join("_", args));
        if (material == null) {
            plugin.messages().error(sender, "Unknown item: <white><item></white>",
                    Messages.ph("item", String.join(" ", args)));
            return;
        }

        List<ShopRow> rows = plugin.shopIndex().byMaterial(material);
        Optional<PriceStats> stats = PriceStats.of(material, rows);
        long now = System.currentTimeMillis();

        plugin.database().submit(connection -> BuyOrderRepository.highestOffer(connection, material, now))
                .whenComplete((offer, throwable) -> {
                    if (throwable != null) {
                        plugin.getLogger().log(Level.WARNING, "Could not read buy orders",
                                Database.unwrap(throwable));
                    }
                    plugin.runSync(() -> report(sender, material, stats, offer));
                });
    }

    private void report(CommandSender sender, Material material, Optional<PriceStats> stats, BuyOrder offer) {
        Messages messages = plugin.messages();
        ConfigModel config = plugin.config();
        String itemName = Locations.prettyMaterial(material);

        if (stats.isEmpty()) {
            messages.send(sender, "<yellow>No priced, in-stock shop for <white><item></white> is indexed.</yellow>",
                    Messages.ph("item", itemName));
        } else {
            PriceStats value = stats.get();
            messages.send(sender, "<aqua><item></aqua> <gray>-</gray> <white><metric></white> "
                            + "<gray>(<label>)</gray>",
                    Messages.ph("item", itemName),
                    Messages.ph("metric", Numbers.money(value.headline(config.priceMetric)) + " per item"),
                    Messages.ph("label", config.priceMetric.display()));
            messages.sendRaw(sender, "<gray>  min <white><min></white> <dark_gray>|</dark_gray> "
                            + "median <white><median></white> <dark_gray>|</dark_gray> max <white><max></white></gray>",
                    Messages.ph("min", Numbers.money(value.min())),
                    Messages.ph("median", Numbers.money(value.median())),
                    Messages.ph("max", Numbers.money(value.max())));
            messages.sendRaw(sender, "<gray>  <sellers> seller(s), <stock> in stock</gray>",
                    Messages.ph("sellers", value.sellers()),
                    Messages.ph("stock", Numbers.count(value.totalStock())));
        }

        if (offer != null) {
            messages.sendRaw(sender, "<gray>  highest buy order: <green><price></green> each "
                            + "<gray>from</gray> <white><buyer></white> <dark_gray>(#<id>, <amount>x)</dark_gray></gray>",
                    Messages.ph("price", Numbers.money(offer.unitPrice())),
                    Messages.ph("buyer", offer.buyerName()),
                    Messages.ph("id", offer.id()),
                    Messages.ph("amount", offer.amount()));
        } else {
            messages.sendRaw(sender, "<gray>  no active buy orders</gray>");
        }
    }

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        return args.length == 1 ? MarketTabCompleter.completeMaterials(args[0], 40) : List.of();
    }
}
