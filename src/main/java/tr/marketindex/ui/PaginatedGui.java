package tr.marketindex.ui;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;

/**
 * Chest GUI with a navigation row at the bottom.
 *
 * <p>The inventory itself is the holder, which is how {@link GuiListener} recognises MarketIndex
 * menus without keeping any global session map around.</p>
 */
public abstract class PaginatedGui implements InventoryHolder {

    protected static final int NAV_ROW = 9;

    protected final Player viewer;
    private final int contentSlots;
    private final Inventory inventory;

    private List<GuiEntry> entries = List.of();
    private int page;

    protected PaginatedGui(Player viewer, Component title, int resultsPerPage) {
        this.viewer = viewer;
        // Round down to whole rows and leave the last row for navigation.
        this.contentSlots = Math.max(9, Math.min(45, (resultsPerPage / 9) * 9));
        this.inventory = Bukkit.createInventory(this, contentSlots + NAV_ROW, title);
    }

    public void setEntries(List<GuiEntry> entries) {
        this.entries = entries == null ? List.of() : entries;
        this.page = 0;
    }

    public List<GuiEntry> entries() {
        return entries;
    }

    public int pageCount() {
        return Math.max(1, (entries.size() + contentSlots - 1) / contentSlots);
    }

    /** 1-based page currently displayed. */
    public int currentPage() {
        return page + 1;
    }

    public void open() {
        render();
        viewer.openInventory(inventory);
    }

    public void render() {
        inventory.clear();
        int start = page * contentSlots;
        for (int slot = 0; slot < contentSlots; slot++) {
            int index = start + slot;
            if (index >= entries.size()) {
                break;
            }
            inventory.setItem(slot, entries.get(index).icon());
        }
        if (page > 0) {
            inventory.setItem(contentSlots, navItem(Material.ARROW, "<yellow>Previous page</yellow>",
                    "Page " + page + " of " + pageCount()));
        }
        inventory.setItem(contentSlots + 4, infoItem());
        if (page + 1 < pageCount()) {
            inventory.setItem(contentSlots + 8, navItem(Material.ARROW, "<yellow>Next page</yellow>",
                    "Page " + (page + 2) + " of " + pageCount()));
        }
    }

    /** Called by {@link GuiListener}. {@code rawSlot} is the slot in the top inventory. */
    public void handleClick(int rawSlot, ClickType clickType) {
        if (rawSlot < 0 || rawSlot >= contentSlots + NAV_ROW) {
            return;
        }
        if (rawSlot < contentSlots) {
            int index = page * contentSlots + rawSlot;
            if (index < entries.size()) {
                onEntryClick(entries.get(index), clickType);
            }
            return;
        }
        int navSlot = rawSlot - contentSlots;
        if (navSlot == 0 && page > 0) {
            page--;
            render();
        } else if (navSlot == 8 && page + 1 < pageCount()) {
            page++;
            render();
        }
    }

    /** Replaces one entry's icon in place, e.g. after toggling a favorite. */
    protected void refreshEntry(GuiEntry entry, ItemStack icon) {
        int index = entries.indexOf(entry);
        if (index < 0) {
            return;
        }
        List<GuiEntry> updated = new ArrayList<>(entries);
        updated.set(index, new GuiEntry(icon, entry.payload()));
        entries = updated;
        int slot = index - page * contentSlots;
        if (slot >= 0 && slot < contentSlots) {
            inventory.setItem(slot, icon);
        }
    }

    protected abstract void onEntryClick(GuiEntry entry, ClickType clickType);

    /** Middle item of the navigation row - subclasses describe the current view here. */
    protected abstract ItemStack infoItem();

    protected static ItemStack navItem(Material material, String miniMessageName, String... loreLines) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(net.kyori.adventure.text.minimessage.MiniMessage.miniMessage()
                    .deserialize(miniMessageName).decoration(TextDecoration.ITALIC, false));
            List<Component> lore = new ArrayList<>();
            for (String line : loreLines) {
                lore.add(Component.text(line, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
            }
            meta.lore(lore);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
