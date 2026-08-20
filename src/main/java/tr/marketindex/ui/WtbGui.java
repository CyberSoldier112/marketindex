package tr.marketindex.ui;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import tr.marketindex.MarketIndexPlugin;
import tr.marketindex.config.Messages;
import tr.marketindex.store.BuyOrder;
import tr.marketindex.store.BuyOrderRepository;
import tr.marketindex.store.Database;
import tr.marketindex.util.Locations;
import tr.marketindex.util.Numbers;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/** Active want-to-buy listings, highest offer first. Right click removes your own listing. */
public final class WtbGui extends PaginatedGui {

    private final MarketIndexPlugin plugin;

    public WtbGui(MarketIndexPlugin plugin, Player viewer, List<BuyOrder> orders) {
        super(viewer, MiniMessage.miniMessage().deserialize("<dark_gray>Want to buy</dark_gray>"),
                plugin.config().resultsPerPage);
        this.plugin = plugin;
        setEntries(build(orders));
    }

    private List<GuiEntry> build(List<BuyOrder> orders) {
        long now = System.currentTimeMillis();
        List<GuiEntry> entries = new ArrayList<>(orders.size());
        for (BuyOrder order : orders) {
            entries.add(new GuiEntry(icon(order, now), order));
        }
        return entries;
    }

    private ItemStack icon(BuyOrder order, long now) {
        Material display = order.material().isItem() ? order.material() : Material.PAPER;
        ItemStack stack = new ItemStack(display, Math.max(1, Math.min(64, order.amount())));
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return stack;
        }
        boolean own = order.buyerUuid().equals(viewer.getUniqueId());
        meta.displayName(mini("<green>WTB</green> <aqua>" + Locations.prettyMaterial(order.material())
                + "</aqua> <dark_gray>-</dark_gray> <white>" + Numbers.money(order.unitPrice())
                + "</white><gray>/each</gray>"));

        List<Component> lore = new ArrayList<>();
        lore.add(mini("<gray>Buyer: <white>" + escape(order.buyerName()) + "</white></gray>"));
        lore.add(mini("<gray>Wants: <white>" + Numbers.count(order.amount()) + "</white></gray>"));
        lore.add(mini("<gray>Total: <white>" + Numbers.money(order.total()) + "</white></gray>"));
        lore.add(mini("<gray>Expires in: <white>" + remaining(order, now) + "</white></gray>"));
        if (order.note() != null && !order.note().isBlank()) {
            lore.add(mini("<gray>Note: <white>" + escape(order.note()) + "</white></gray>"));
        }
        lore.add(mini("<dark_gray>Order #" + order.id() + "</dark_gray>"));
        if (own) {
            lore.add(Component.empty());
            lore.add(mini("<dark_gray>Right click: cancel this order</dark_gray>"));
        }
        meta.lore(lore);
        stack.setItemMeta(meta);
        return stack;
    }

    private static String remaining(BuyOrder order, long now) {
        long millis = order.expiresAt() - now;
        if (millis <= 0) {
            return "expired";
        }
        long days = TimeUnit.MILLISECONDS.toDays(millis);
        if (days > 0) {
            return days + "d";
        }
        long hours = TimeUnit.MILLISECONDS.toHours(millis);
        return hours > 0 ? hours + "h" : Math.max(1, TimeUnit.MILLISECONDS.toMinutes(millis)) + "m";
    }

    @Override
    protected void onEntryClick(GuiEntry entry, ClickType clickType) {
        if (!(entry.payload() instanceof BuyOrder order)) {
            return;
        }
        if (!clickType.isRightClick()) {
            plugin.messages().send(viewer,
                    "<gray>Order <white>#<id></white>: <white><buyer></white> pays <white><price></white> "
                            + "each for <white><amount></white>x <aqua><item></aqua>.</gray>",
                    Messages.ph("id", order.id()),
                    Messages.ph("buyer", order.buyerName()),
                    Messages.ph("price", Numbers.money(order.unitPrice())),
                    Messages.ph("amount", order.amount()),
                    Messages.ph("item", Locations.prettyMaterial(order.material())));
            return;
        }
        if (!order.buyerUuid().equals(viewer.getUniqueId())) {
            plugin.messages().error(viewer, "That buy order is not yours.");
            return;
        }
        plugin.database().submit(connection ->
                        BuyOrderRepository.remove(connection, order.id(), viewer.getUniqueId(), false))
                .whenComplete((removed, throwable) -> plugin.runSync(() -> {
                    if (throwable != null) {
                        plugin.getLogger().log(Level.WARNING, "Could not remove buy order", Database.unwrap(throwable));
                        plugin.messages().error(viewer, "Could not remove that buy order.");
                        return;
                    }
                    if (Boolean.TRUE.equals(removed)) {
                        plugin.messages().send(viewer, "<yellow>Buy order <white>#<id></white> removed.</yellow>",
                                Messages.ph("id", order.id()));
                        viewer.closeInventory();
                    } else {
                        plugin.messages().error(viewer, "That buy order no longer exists.");
                    }
                }));
    }

    @Override
    protected ItemStack infoItem() {
        return navItem(Material.WRITABLE_BOOK, "<green>Want to buy</green>",
                entries().size() + " active order(s)",
                "Page " + currentPage() + " of " + pageCount(),
                "/market wtb add <item> <amount> <price>");
    }

    private static Component mini(String miniMessage) {
        return MiniMessage.miniMessage().deserialize(miniMessage).decoration(TextDecoration.ITALIC, false);
    }

    private static String escape(String raw) {
        return raw == null ? "" : raw.replace("<", "\\<");
    }
}
