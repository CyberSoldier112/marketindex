package tr.marketindex.cmd.sub;

import org.bukkit.command.CommandSender;
import tr.marketindex.MarketIndexPlugin;
import tr.marketindex.cmd.Subcommand;
import tr.marketindex.config.Messages;
import tr.marketindex.store.Database;
import tr.marketindex.store.ShopRepository;
import tr.marketindex.util.Locations;
import tr.marketindex.util.Numbers;

import java.util.List;
import java.util.logging.Level;

/**
 * {@code /market top [days]} - what players searched for and could not find.
 *
 * <p>This is the demand report: every miss in {@code search_log} is somebody who wanted to spend
 * money and had nowhere to spend it.</p>
 */
public final class TopCommand implements Subcommand {

    private static final int LIMIT = 15;

    private final MarketIndexPlugin plugin;

    public TopCommand(MarketIndexPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String name() {
        return "top";
    }

    @Override
    public String permission() {
        return "marketindex.use";
    }

    @Override
    public String usage() {
        return "[days]";
    }

    @Override
    public String description() {
        return "Most searched items nobody stocks";
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        int days = 7;
        if (args.length > 0) {
            Integer parsed = Numbers.parsePositiveInt(args[0]);
            if (parsed == null) {
                plugin.messages().error(sender, "Days must be a positive whole number.");
                return;
            }
            days = Math.min(parsed, 3650);
        }
        long since = System.currentTimeMillis() - (days * 86_400_000L);
        int window = days;

        plugin.database().submit(connection -> ShopRepository.topDemand(connection, since, LIMIT))
                .whenComplete((rows, throwable) -> plugin.runSync(() -> {
                    if (throwable != null) {
                        plugin.getLogger().log(Level.WARNING, "Could not read demand report",
                                Database.unwrap(throwable));
                        plugin.messages().error(sender, "Could not read the demand report.");
                        return;
                    }
                    report(sender, rows, window);
                }));
    }

    private void report(CommandSender sender, List<ShopRepository.DemandRow> rows, int days) {
        Messages messages = plugin.messages();
        if (rows == null || rows.isEmpty()) {
            messages.send(sender, "<yellow>No unmet demand recorded in the last <white><days></white> day(s).</yellow>",
                    Messages.ph("days", days));
            return;
        }
        messages.send(sender, "<aqua>Unmet demand</aqua> <gray>- last <white><days></white> day(s)</gray>",
                Messages.ph("days", days));
        int position = 1;
        for (ShopRepository.DemandRow row : rows) {
            messages.sendRaw(sender, "<gray> <white><pos>.</white> <aqua><item></aqua> "
                            + "<dark_gray>-</dark_gray> <white><misses></white> search(es) with no result "
                            + "<dark_gray>(<total> total)</dark_gray></gray>",
                    Messages.ph("pos", position++),
                    Messages.ph("item", Locations.prettyMaterial(row.material())),
                    Messages.ph("misses", row.misses()),
                    Messages.ph("total", row.searches()));
        }
    }

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        return args.length == 1 ? List.of("1", "7", "30") : List.of();
    }
}
