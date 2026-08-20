package tr.marketindex.ui;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;

/** Makes MarketIndex menus read-only and routes clicks to the owning GUI. */
public final class GuiListener implements Listener {

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent event) {
        // getInventory() is the top inventory, i.e. the menu itself.
        if (!(event.getInventory().getHolder() instanceof PaginatedGui gui)) {
            return;
        }
        // Nothing in a MarketIndex menu is ever takeable, including shift-clicks from below.
        event.setCancelled(true);

        Inventory clicked = event.getClickedInventory();
        if (clicked == null || !(clicked.getHolder() instanceof PaginatedGui)) {
            return;
        }
        gui.handleClick(event.getRawSlot(), event.getClick());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof PaginatedGui) {
            event.setCancelled(true);
        }
    }
}
