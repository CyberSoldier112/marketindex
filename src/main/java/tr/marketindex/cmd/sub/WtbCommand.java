package tr.marketindex.cmd.sub;

import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import tr.marketindex.MarketIndexPlugin;
import tr.marketindex.cmd.MarketTabCompleter;
import tr.marketindex.cmd.Subcommand;
import tr.marketindex.config.ConfigModel;
import tr.marketindex.config.Messages;
import tr.marketindex.store.BuyOrder;
import tr.marketindex.store.BuyOrderRepository;
import tr.marketindex.store.Database;
import tr.marketindex.ui.WtbGui;
import tr.marketindex.util.Locations;
import tr.marketindex.util.Numbers;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;

/**
 * {@code /market wtb}, {@code /market wtb add ...} and {@code /market wtb remove <id>}.
 *
 * <p>Listing is open to everyone with {@code marketindex.use}; creating and removing needs
 * {@code marketindex.wtb}, which is checked separately from the subcommand permission.</p>
 */
public final class WtbCommand implements Subcommand {

    private final MarketIndexPlugin plugin;

    public WtbCommand(MarketIndexPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String name() {
        return "wtb";
    }

    @Override
    public String permission() {
        return "marketindex.use";
    }

    @Override
    public String usage() {
        return "[add <item> <amount> <unitPrice> [days] [note] | remove <id>]";
    }

    @Override
    public String description() {
        return "Browse or post buy orders";
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length == 0) {
            list(sender);
            return;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "add" -> add(sender, args);
            case "remove", "delete", "cancel" -> remove(sender, args);
            default -> plugin.messages().error(sender, "Usage: /market wtb " + usage());
        }
    }

    // -------------------------------------------------------------------------------- listing

    private void list(CommandSender sender) {
        long now = System.currentTimeMillis();
        plugin.database().submit(connection -> BuyOrderRepository.listActive(connection, now))
                .whenComplete((orders, throwable) -> plugin.runSync(() -> {
                    if (throwable != null) {
                        plugin.getLogger().log(Level.WARNING, "Could not read buy orders",
                                Database.unwrap(throwable));
                        plugin.messages().error(sender, "Could not read the buy orders.");
                        return;
                    }
                    if (orders == null || orders.isEmpty()) {
                        plugin.messages().send(sender, "<yellow>There are no active buy orders.</yellow>");
                        return;
                    }
                    if (sender instanceof Player player) {
                        new WtbGui(plugin, player, orders).open();
                    } else {
                        printToConsole(sender, orders, now);
                    }
                }));
    }

    private void printToConsole(CommandSender sender, List<BuyOrder> orders, long now) {
        Messages messages = plugin.messages();
        messages.send(sender, "<aqua>Active buy orders</aqua>");
        for (BuyOrder order : orders) {
            messages.sendRaw(sender, "<gray> <white>#<id></white> <aqua><item></aqua> "
                            + "<white><amount>x</white> at <white><price></white> each "
                            + "<dark_gray>-</dark_gray> <white><buyer></white></gray>",
                    Messages.ph("id", order.id()),
                    Messages.ph("item", Locations.prettyMaterial(order.material())),
                    Messages.ph("amount", order.amount()),
                    Messages.ph("price", Numbers.money(order.unitPrice())),
                    Messages.ph("buyer", order.buyerName()));
        }
    }

    // ------------------------------------------------------------------------------- creating

    private void add(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.messages().error(sender, "Only players can post buy orders.");
            return;
        }
        if (!sender.hasPermission("marketindex.wtb")) {
            plugin.messages().error(sender, "You do not have permission to post buy orders.");
            return;
        }
        if (args.length < 4) {
            plugin.messages().error(sender, "Usage: /market wtb add <item> <amount> <unitPrice> [days] [note]");
            return;
        }
        ConfigModel config = plugin.config();

        Material material = plugin.signParser().resolveMaterial(args[1]);
        if (material == null) {
            plugin.messages().error(sender, "Unknown item: <white><item></white>", Messages.ph("item", args[1]));
            return;
        }
        Integer amount = Numbers.parsePositiveInt(args[2]);
        if (amount == null) {
            plugin.messages().error(sender, "Amount must be a positive whole number.");
            return;
        }
        Double unitPrice = Numbers.parsePositive(args[3]);
        if (unitPrice == null) {
            plugin.messages().error(sender, "Unit price must be a positive number.");
            return;
        }

        int days = config.wtbDefaultDurationDays;
        int noteStart = 4;
        if (args.length > 4) {
            Integer parsedDays = Numbers.parsePositiveInt(args[4]);
            if (parsedDays != null) {
                days = Math.min(parsedDays, config.wtbMaxDurationDays);
                noteStart = 5;
            }
        }
        String note = args.length > noteStart
                ? String.join(" ", java.util.Arrays.copyOfRange(args, noteStart, args.length))
                : null;

        long now = System.currentTimeMillis();
        long expiresAt = now + (days * 86_400_000L);
        int finalDays = days;
        double price = unitPrice;
        int finalAmount = amount;

        plugin.database().submit(connection -> {
            // Expired orders must not count against the per-player limit.
            BuyOrderRepository.deleteExpired(connection, now);
            if (BuyOrderRepository.activeCount(connection, player.getUniqueId(), now) >= config.wtbMaxActivePerPlayer) {
                return -1L;
            }
            return BuyOrderRepository.insert(connection, player.getUniqueId(), player.getName(), material,
                    finalAmount, price, note, now, expiresAt);
        }).whenComplete((id, throwable) -> plugin.runSync(() -> {
            if (throwable != null) {
                plugin.getLogger().log(Level.WARNING, "Could not create buy order", Database.unwrap(throwable));
                plugin.messages().error(sender, "Could not create that buy order.");
                return;
            }
            if (id == null || id < 0) {
                plugin.messages().error(sender,
                        "You already have <white><max></white> active buy orders. Remove one first.",
                        Messages.ph("max", config.wtbMaxActivePerPlayer));
                return;
            }
            plugin.messages().send(sender, "<green>Buy order <white>#<id></white> created: "
                            + "<white><amount>x</white> <aqua><item></aqua> at <white><price></white> each "
                            + "<gray>(expires in <days> day(s))</gray>.</green>",
                    Messages.ph("id", id),
                    Messages.ph("amount", finalAmount),
                    Messages.ph("item", Locations.prettyMaterial(material)),
                    Messages.ph("price", Numbers.money(price)),
                    Messages.ph("days", finalDays));
        }));
    }

    // ------------------------------------------------------------------------------- removing

    private void remove(CommandSender sender, String[] args) {
        if (!sender.hasPermission("marketindex.wtb")) {
            plugin.messages().error(sender, "You do not have permission to manage buy orders.");
            return;
        }
        if (args.length < 2) {
            plugin.messages().error(sender, "Usage: /market wtb remove <id>");
            return;
        }
        long id;
        try {
            id = Long.parseLong(args[1].replace("#", "").trim());
        } catch (NumberFormatException ignored) {
            plugin.messages().error(sender, "That is not a valid order id.");
            return;
        }
        // Admins may clean up anybody's order; players only their own.
        boolean force = !(sender instanceof Player) || sender.hasPermission("marketindex.admin");
        java.util.UUID owner = sender instanceof Player player ? player.getUniqueId() : new java.util.UUID(0, 0);

        plugin.database().submit(connection -> BuyOrderRepository.remove(connection, id, owner, force))
                .whenComplete((removed, throwable) -> plugin.runSync(() -> {
                    if (throwable != null) {
                        plugin.getLogger().log(Level.WARNING, "Could not remove buy order",
                                Database.unwrap(throwable));
                        plugin.messages().error(sender, "Could not remove that buy order.");
                        return;
                    }
                    if (Boolean.TRUE.equals(removed)) {
                        plugin.messages().send(sender, "<yellow>Buy order <white>#<id></white> removed.</yellow>",
                                Messages.ph("id", id));
                    } else {
                        plugin.messages().error(sender, "No buy order <white>#<id></white> of yours was found.",
                                Messages.ph("id", id));
                    }
                }));
    }

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            List<String> options = new ArrayList<>(List.of("add", "remove"));
            options.removeIf(option -> !option.startsWith(args[0].toLowerCase(Locale.ROOT)));
            return options;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("add")) {
            return MarketTabCompleter.completeMaterials(args[1], 40);
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("add")) {
            return List.of("1", "16", "32", "64");
        }
        return List.of();
    }
}
