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
import tr.marketindex.config.ConfigModel;
import tr.marketindex.config.Messages;
import tr.marketindex.store.Database;
import tr.marketindex.store.ShopRepository;
import tr.marketindex.store.ShopRow;
import tr.marketindex.util.Locations;
import tr.marketindex.util.Numbers;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;

/**
 * Search results as a chest menu, cheapest first.
 *
 * <p>Left click prints the position to chat, right click pins the shop as a favorite.</p>
 */
public final class SearchGui extends PaginatedGui {

    private final MarketIndexPlugin plugin;
    private final Material material;
    private final Set<Long> favorites;
    private final long staleBefore;

    public SearchGui(MarketIndexPlugin plugin, Player viewer, Material material,
                     List<ShopRow> results, Set<Long> favorites) {
        super(viewer, MiniMessage.miniMessage().deserialize(
                "<dark_gray>Shops: <aqua>" + Locations.prettyMaterial(material) + "</aqua></dark_gray>"),
                plugin.config().resultsPerPage);
        this.plugin = plugin;
        this.material = material;
        this.favorites = new HashSet<>(favorites);
        this.staleBefore = plugin.config().staleBeforeMillis(System.currentTimeMillis());
        setEntries(build(results));
    }

    private List<GuiEntry> build(List<ShopRow> results) {
        List<GuiEntry> entries = new ArrayList<>(results.size());
        for (ShopRow row : results) {
            entries.add(new GuiEntry(icon(row), row));
        }
        return entries;
    }

    private ItemStack icon(ShopRow row) {
        Material display = row.material().isItem() ? row.material() : Material.PAPER;
        ItemStack stack = new ItemStack(display, Math.max(1, Math.min(64, row.stock())));
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return stack;
        }
        ConfigModel config = plugin.config();
        boolean favorite = favorites.contains(row.id());
        boolean stale = row.stale(staleBefore);

        String title = (favorite ? "<gold>★ </gold>" : "")
                + "<aqua>" + Locations.prettyMaterial(row.material()) + "</aqua>"
                + " <dark_gray>-</dark_gray> <white>" + Numbers.money(row.unitPrice()) + "</white><gray>/each</gray>";
        meta.displayName(mini(title));

        List<Component> lore = new ArrayList<>();
        lore.add(mini("<gray>Seller: <white>" + escape(row.ownerName()) + "</white></gray>"));
        if (row.sellPrice() != null && row.sellPrice() > 0) {
            lore.add(mini("<gray>Sells <white>" + row.bundleAmount() + "</white> for <white>"
                    + Numbers.money(row.sellPrice()) + "</white></gray>"));
        }
        if (row.buyPrice() != null && row.buyPrice() > 0) {
            lore.add(mini("<gray>Buys <white>" + row.bundleAmount() + "</white> for <white>"
                    + Numbers.money(row.buyPrice()) + "</white></gray>"));
        }
        lore.add(row.inStock()
                ? mini("<gray>Stock: <green>" + Numbers.count(row.stock()) + "</green></gray>")
                : mini("<gray>Stock: <red>out of stock</red></gray>"));
        lore.add(mini("<gray>Where: <white>" + escape(
                Locations.describe(viewer.getLocation(), row, config.showCoordinates)) + "</white></gray>"));
        if (stale) {
            lore.add(mini("<yellow>❓ unverified - not re-checked for over "
                    + config.staleAfterDays + " days</yellow>"));
        }
        lore.add(Component.empty());
        lore.add(mini("<dark_gray>Left click: show the way</dark_gray>"));
        lore.add(mini(favorite
                ? "<dark_gray>Right click: remove favorite</dark_gray>"
                : "<dark_gray>Right click: add favorite</dark_gray>"));

        meta.lore(lore);
        stack.setItemMeta(meta);
        return stack;
    }

    @Override
    protected void onEntryClick(GuiEntry entry, ClickType clickType) {
        if (!(entry.payload() instanceof ShopRow row)) {
            return;
        }
        if (clickType.isRightClick()) {
            toggleFavorite(entry, row);
            return;
        }
        Messages messages = plugin.messages();
        messages.send(viewer, "<aqua><item></aqua> <gray>from</gray> <white><owner></white> "
                        + "<gray>at</gray> <white><where></white> <gray>-</gray> <white><price></white><gray>/each</gray>",
                Messages.ph("item", Locations.prettyMaterial(row.material())),
                Messages.ph("owner", row.ownerName()),
                Messages.ph("where", Locations.describe(viewer.getLocation(), row, plugin.config().showCoordinates)),
                Messages.ph("price", Numbers.money(row.unitPrice())));
    }

    private void toggleFavorite(GuiEntry entry, ShopRow row) {
        plugin.database().submit(connection ->
                        ShopRepository.toggleFavorite(connection, viewer.getUniqueId(), row.id(), System.currentTimeMillis()))
                .whenComplete((nowFavorite, throwable) -> {
                    if (throwable != null) {
                        plugin.getLogger().log(Level.WARNING, "Could not toggle favorite", Database.unwrap(throwable));
                        return;
                    }
                    // Back to the main thread before touching the inventory or the player.
                    plugin.runSync(() -> {
                        if (nowFavorite) {
                            favorites.add(row.id());
                        } else {
                            favorites.remove(row.id());
                        }
                        refreshEntry(entry, icon(row));
                        plugin.messages().send(viewer, nowFavorite
                                        ? "<green>Added <white><owner></white>'s shop to your favorites.</green>"
                                        : "<yellow>Removed <white><owner></white>'s shop from your favorites.</yellow>",
                                Messages.ph("owner", row.ownerName()));
                    });
                });
    }

    @Override
    protected ItemStack infoItem() {
        return navItem(Material.COMPASS,
                "<aqua>" + Locations.prettyMaterial(material) + "</aqua>",
                entries().size() + " shop(s) indexed",
                "Page " + currentPage() + " of " + pageCount(),
                "Sorted by unit price");
    }

    private static Component mini(String miniMessage) {
        return MiniMessage.miniMessage().deserialize(miniMessage).decoration(TextDecoration.ITALIC, false);
    }

    /** Player names and world names are user controlled - never let them inject MiniMessage tags. */
    private static String escape(String raw) {
        return raw == null ? "" : raw.replace("<", "\\<");
    }
}
