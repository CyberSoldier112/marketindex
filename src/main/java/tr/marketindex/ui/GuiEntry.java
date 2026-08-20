package tr.marketindex.ui;

import org.bukkit.inventory.ItemStack;

/**
 * One clickable slot: what is displayed and what it stands for.
 *
 * @param icon    the rendered stack
 * @param payload the domain object behind it (a {@code ShopRow}, a {@code BuyOrder}, ...)
 */
public record GuiEntry(ItemStack icon, Object payload) {
}
