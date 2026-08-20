package tr.marketindex.store;

import org.bukkit.Material;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** All want-to-buy SQL. Call from the database worker thread only. */
public final class BuyOrderRepository {

    private static final String COLUMNS =
            "id, buyer_uuid, buyer_name, material, amount, unit_price, note, created_at, expires_at";

    private BuyOrderRepository() {
    }

    public static long insert(Connection connection, UUID buyer, String buyerName, Material material,
                              int amount, double unitPrice, String note, long createdAt, long expiresAt)
            throws SQLException {
        String sql = "INSERT INTO buy_orders (buyer_uuid, buyer_name, material, amount, unit_price, note, "
                + "created_at, expires_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setString(1, buyer.toString());
            statement.setString(2, buyerName);
            statement.setString(3, material.name());
            statement.setInt(4, amount);
            statement.setDouble(5, unitPrice);
            if (note == null || note.isBlank()) {
                statement.setNull(6, Types.VARCHAR);
            } else {
                statement.setString(6, note);
            }
            statement.setLong(7, createdAt);
            statement.setLong(8, expiresAt);
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                return keys.next() ? keys.getLong(1) : -1L;
            }
        }
    }

    public static int activeCount(Connection connection, UUID buyer, long now) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT COUNT(*) FROM buy_orders WHERE buyer_uuid = ? AND expires_at > ?")) {
            statement.setString(1, buyer.toString());
            statement.setLong(2, now);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    public static List<BuyOrder> listActive(Connection connection, long now) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT " + COLUMNS + " FROM buy_orders WHERE expires_at > ? ORDER BY unit_price DESC, created_at ASC")) {
            statement.setLong(1, now);
            return readAll(statement);
        }
    }

    public static List<BuyOrder> listActiveFor(Connection connection, Material material, long now) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT " + COLUMNS
                + " FROM buy_orders WHERE material = ? AND expires_at > ? ORDER BY unit_price DESC")) {
            statement.setString(1, material.name());
            statement.setLong(2, now);
            return readAll(statement);
        }
    }

    public static List<BuyOrder> listByBuyer(Connection connection, UUID buyer, long now) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT " + COLUMNS
                + " FROM buy_orders WHERE buyer_uuid = ? AND expires_at > ? ORDER BY created_at ASC")) {
            statement.setString(1, buyer.toString());
            statement.setLong(2, now);
            return readAll(statement);
        }
    }

    /** Highest unit price anyone is currently offering for {@code material}. */
    public static BuyOrder highestOffer(Connection connection, Material material, long now) throws SQLException {
        List<BuyOrder> orders = listActiveFor(connection, material, now);
        return orders.isEmpty() ? null : orders.get(0);
    }

    /** Removes an order, but only when it belongs to {@code buyer} (unless {@code force}). */
    public static boolean remove(Connection connection, long id, UUID buyer, boolean force) throws SQLException {
        String sql = force
                ? "DELETE FROM buy_orders WHERE id = ?"
                : "DELETE FROM buy_orders WHERE id = ? AND buyer_uuid = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            if (!force) {
                statement.setString(2, buyer.toString());
            }
            if (statement.executeUpdate() == 0) {
                return false;
            }
        }
        try (PreparedStatement statement = connection.prepareStatement("DELETE FROM wtb_notified WHERE order_id = ?")) {
            statement.setLong(1, id);
            statement.executeUpdate();
        }
        return true;
    }

    public static int deleteExpired(Connection connection, long now) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM wtb_notified WHERE order_id IN (SELECT id FROM buy_orders WHERE expires_at <= ?)")) {
            statement.setLong(1, now);
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement("DELETE FROM buy_orders WHERE expires_at <= ?")) {
            statement.setLong(1, now);
            return statement.executeUpdate();
        }
    }

    /**
     * Claims the (order, shop) notification slot.
     *
     * @return {@code true} the first time this pair is seen - the caller may notify exactly once.
     */
    public static boolean claimNotification(Connection connection, long orderId, long shopId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT OR IGNORE INTO wtb_notified (order_id, shop_id) VALUES (?, ?)")) {
            statement.setLong(1, orderId);
            statement.setLong(2, shopId);
            return statement.executeUpdate() > 0;
        }
    }

    private static List<BuyOrder> readAll(PreparedStatement statement) throws SQLException {
        List<BuyOrder> orders = new ArrayList<>();
        try (ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                Material material = Material.matchMaterial(rs.getString("material"));
                if (material == null) {
                    continue;
                }
                UUID buyer;
                try {
                    buyer = UUID.fromString(rs.getString("buyer_uuid"));
                } catch (IllegalArgumentException | NullPointerException ignored) {
                    continue;
                }
                orders.add(new BuyOrder(
                        rs.getLong("id"),
                        buyer,
                        rs.getString("buyer_name"),
                        material,
                        rs.getInt("amount"),
                        rs.getDouble("unit_price"),
                        rs.getString("note"),
                        rs.getLong("created_at"),
                        rs.getLong("expires_at")));
            }
        }
        return orders;
    }
}
