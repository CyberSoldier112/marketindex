package tr.marketindex.cmd.sub;

import org.bukkit.command.CommandSender;
import tr.marketindex.MarketIndexPlugin;
import tr.marketindex.cmd.Subcommand;
import tr.marketindex.config.Messages;
import tr.marketindex.store.Database;
import tr.marketindex.store.ShopRepository;
import tr.marketindex.store.ShopRow;
import tr.marketindex.util.Numbers;

import java.util.List;
import java.util.logging.Level;

/** {@code /market purge <days>} - physically deletes stale and {@code GONE} records. */
public final class PurgeCommand implements Subcommand {

    private final MarketIndexPlugin plugin;

    public PurgeCommand(MarketIndexPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String name() {
        return "purge";
    }

    @Override
    public String permission() {
        return "marketindex.admin";
    }

    @Override
    public String usage() {
        return "<days>";
    }

    @Override
    public String description() {
        return "Delete records older than N days";
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length == 0) {
            plugin.messages().error(sender, "Usage: /market purge " + usage());
            return;
        }
        Integer days = Numbers.parsePositiveInt(args[0]);
        if (days == null) {
            plugin.messages().error(sender, "Days must be a positive whole number.");
            return;
        }
        long cutoff = System.currentTimeMillis() - (days * 86_400_000L);
        int window = days;

        plugin.database().submit(connection -> {
            int removed = ShopRepository.purge(connection, cutoff);
            // Rebuild the cache so purged shops disappear from searches immediately.
            List<ShopRow> rows = ShopRepository.loadAll(connection);
            plugin.shopIndex().replace(rows);
            return removed;
        }).whenComplete((removed, throwable) -> plugin.runSync(() -> {
            if (throwable != null) {
                plugin.getLogger().log(Level.WARNING, "Purge failed", Database.unwrap(throwable));
                plugin.messages().error(sender, "The purge failed - see the console.");
                return;
            }
            plugin.messages().send(sender, "<green>Removed <white><count></white> record(s) not verified "
                            + "in the last <white><days></white> day(s).</green> "
                            + "<gray><remaining> shop(s) remain indexed.</gray>",
                    Messages.ph("count", removed == null ? 0 : removed),
                    Messages.ph("days", window),
                    Messages.ph("remaining", plugin.shopIndex().size()));
        }));
    }

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        return args.length == 1 ? List.of("7", "30", "90") : List.of();
    }
}
