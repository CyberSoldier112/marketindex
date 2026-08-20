package tr.marketindex.cmd.sub;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import tr.marketindex.MarketIndexPlugin;
import tr.marketindex.cmd.Subcommand;
import tr.marketindex.config.ConfigModel;
import tr.marketindex.config.Messages;
import tr.marketindex.store.ShopRow;
import tr.marketindex.store.ShopStatus;
import tr.marketindex.util.Locations;
import tr.marketindex.util.Numbers;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** {@code /market mine} - your own indexed shops and whether they still have stock. */
public final class MineCommand implements Subcommand {

    private static final int MAX_LINES = 40;

    private final MarketIndexPlugin plugin;

    public MineCommand(MarketIndexPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String name() {
        return "mine";
    }

    @Override
    public String permission() {
        return "marketindex.use";
    }

    @Override
    public String usage() {
        return "";
    }

    @Override
    public String description() {
        return "Your indexed shops and their stock";
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.messages().error(sender, "Only players have shops.");
            return;
        }
        // Older records may predate the UUID lookup, so fall back to a name match and merge.
        Map<Long, ShopRow> merged = new LinkedHashMap<>();
        for (ShopRow row : plugin.shopIndex().byOwner(player.getUniqueId())) {
            merged.put(row.id(), row);
        }
        for (ShopRow row : plugin.shopIndex().byOwnerName(player.getName())) {
            merged.put(row.id(), row);
        }
        List<ShopRow> rows = new ArrayList<>(merged.values());

        Messages messages = plugin.messages();
        if (rows.isEmpty()) {
            messages.send(sender, "<yellow>None of your shops are indexed yet.</yellow> "
                    + "<gray>They show up after the chunk is scanned.</gray>");
            return;
        }
        ConfigModel config = plugin.config();
        long staleBefore = config.staleBeforeMillis(System.currentTimeMillis());
        rows.sort(Comparator.comparing((ShopRow row) -> row.material().name())
                .thenComparingDouble(ShopRow::unitPrice));

        int empty = 0;
        for (ShopRow row : rows) {
            if (!row.inStock()) {
                empty++;
            }
        }
        messages.send(sender, "<aqua>Your shops</aqua> <gray>- <total> indexed, <empty> out of stock</gray>",
                Messages.ph("total", rows.size()),
                Messages.ph("empty", empty));

        int shown = 0;
        for (ShopRow row : rows) {
            if (shown++ >= MAX_LINES) {
                messages.sendRaw(sender, "<dark_gray>... and <more> more</dark_gray>",
                        Messages.ph("more", rows.size() - MAX_LINES));
                break;
            }
            String status = row.status() == ShopStatus.ACTIVE && row.stock() > 0
                    ? "<green>" + Numbers.count(row.stock()) + " in stock</green>"
                    : "<red>out of stock</red>";
            String staleTag = row.stale(staleBefore) ? " <yellow>❓</yellow>" : "";
            messages.sendRaw(sender, "<gray> <aqua><item></aqua> <white><price></white><gray>/each</gray> "
                            + "<dark_gray>-</dark_gray> " + status + " <dark_gray>@</dark_gray> <white><where></white>"
                            + staleTag + "</gray>",
                    Messages.ph("item", Locations.prettyMaterial(row.material())),
                    Messages.ph("price", Numbers.money(row.unitPrice())),
                    Messages.ph("where", Locations.describe(player.getLocation(), row, config.showCoordinates)));
        }
    }
}
