package tr.marketindex.index;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import tr.marketindex.MarketIndexPlugin;
import tr.marketindex.config.ConfigModel;
import tr.marketindex.config.Messages;
import tr.marketindex.store.BuyOrder;
import tr.marketindex.store.BuyOrderRepository;
import tr.marketindex.store.ShopRow;
import tr.marketindex.util.Numbers;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tells buyers when a shop that matches their want-to-buy listing shows up in the index.
 *
 * <p>Two layers of spam protection: the {@code wtb_notified} table makes every (order, shop) pair
 * fire at most once ever, and an in-memory cooldown keeps a player from being flooded when a
 * whole shopping district gets indexed at once.</p>
 */
public final class WtbNotifier {

    private final MarketIndexPlugin plugin;
    private final Map<UUID, Long> lastNotified = new ConcurrentHashMap<>();

    public WtbNotifier(MarketIndexPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Called on the database thread right after a batch of shops was written.
     *
     * @param touched rows that were just (re)indexed
     */
    public void process(Connection connection, List<ShopRow> touched, long now) throws SQLException {
        if (touched.isEmpty()) {
            return;
        }
        ConfigModel config = plugin.config();
        Map<Material, List<BuyOrder>> ordersByMaterial = new HashMap<>();
        List<Match> matches = new ArrayList<>();

        for (ShopRow row : touched) {
            if (!row.inStock() || row.sellPrice() == null || row.sellPrice() <= 0) {
                continue;
            }
            List<BuyOrder> orders = ordersByMaterial.computeIfAbsent(row.material(), material -> {
                try {
                    return BuyOrderRepository.listActiveFor(connection, material, now);
                } catch (SQLException ex) {
                    throw new RuntimeException(ex);
                }
            });
            for (BuyOrder order : orders) {
                // Only worth a ping when the shop is at or below what the buyer offered.
                if (row.unitPrice() > order.unitPrice()) {
                    continue;
                }
                if (BuyOrderRepository.claimNotification(connection, order.id(), row.id())) {
                    matches.add(new Match(order, row));
                }
            }
        }
        if (matches.isEmpty()) {
            return;
        }
        long cooldownMillis = config.wtbNotifyCooldownMinutes * 60_000L;
        plugin.runSync(() -> deliver(matches, cooldownMillis));
    }

    private void deliver(List<Match> matches, long cooldownMillis) {
        Messages messages = plugin.messages();
        long now = System.currentTimeMillis();
        for (Match match : matches) {
            Player buyer = Bukkit.getPlayer(match.order().buyerUuid());
            if (buyer == null || !buyer.isOnline()) {
                continue;
            }
            if (cooldownMillis > 0) {
                Long previous = lastNotified.get(buyer.getUniqueId());
                if (previous != null && now - previous < cooldownMillis) {
                    continue;
                }
                lastNotified.put(buyer.getUniqueId(), now);
            }
            ShopRow shop = match.shop();
            messages.send(buyer,
                    "<green>A shop matching your buy order <gray>#<id></gray> was found: "
                            + "<white><owner></white> sells <white><item></white> at "
                            + "<white><price></white> each <gray>(you offered <offer>)</gray>. "
                            + "Use <white>/market search <item></white> to locate it.</green>",
                    Messages.ph("id", match.order().id()),
                    Messages.ph("owner", shop.ownerName()),
                    Messages.ph("item", shop.material().name().toLowerCase(java.util.Locale.ROOT)),
                    Messages.ph("price", Numbers.money(shop.unitPrice())),
                    Messages.ph("offer", Numbers.money(match.order().unitPrice())));
        }
    }

    /** Drops cooldown state for players who logged out. */
    public void forget(UUID player) {
        lastNotified.remove(player);
    }

    private record Match(BuyOrder order, ShopRow shop) {
    }
}
