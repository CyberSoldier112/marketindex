package tr.marketindex.store;

import org.bukkit.Material;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * All shop related SQL. Every method expects to be called on the database worker thread
 * (see {@link Database#submit}).
 */
public final class ShopRepository {

    private static final String UPSERT = """
            INSERT INTO shops (world, x, y, z, owner_uuid, owner_name, material, bundle_amount,
                               sell_price, buy_price, unit_price, stock, status, last_seen)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(world, x, y, z) DO UPDATE SET
                owner_uuid    = excluded.owner_uuid,
                owner_name    = excluded.owner_name,
                material      = excluded.material,
                bundle_amount = excluded.bundle_amount,
                sell_price    = excluded.sell_price,
                buy_price     = excluded.buy_price,
                unit_price    = excluded.unit_price,
                stock         = excluded.stock,
                status        = excluded.status,
                last_seen     = excluded.last_seen
            """;

    private static final String SELECT_ALL = """
            SELECT id, world, x, y, z, owner_uuid, owner_name, material, bundle_amount,
                   sell_price, buy_price, unit_price, stock, status, last_seen
            FROM shops WHERE status <> 'GONE'
            """;

    private ShopRepository() {
    }

    /**
     * Writes a batch of scan results. The last snapshot per location wins, so the same sign
     * being scanned twice in one flush cycle can never produce two rows.
     */
    public static int upsert(Connection connection, Collection<ShopSnapshot> snapshots, int batchSize) throws SQLException {
        if (snapshots.isEmpty()) {
            return 0;
        }
        boolean previousAutoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        int written = 0;
        try (PreparedStatement statement = connection.prepareStatement(UPSERT)) {
            int pending = 0;
            for (ShopSnapshot snapshot : snapshots) {
                statement.setString(1, snapshot.world());
                statement.setInt(2, snapshot.x());
                statement.setInt(3, snapshot.y());
                statement.setInt(4, snapshot.z());
                if (snapshot.ownerUuid() == null) {
                    statement.setNull(5, Types.VARCHAR);
                } else {
                    statement.setString(5, snapshot.ownerUuid().toString());
                }
                statement.setString(6, snapshot.ownerName());
                statement.setString(7, snapshot.material().name());
                statement.setInt(8, snapshot.bundleAmount());
                setNullableDouble(statement, 9, snapshot.sellPrice());
                setNullableDouble(statement, 10, snapshot.buyPrice());
                statement.setDouble(11, snapshot.unitPrice());
                statement.setInt(12, snapshot.stock());
                statement.setString(13, snapshot.status().name());
                statement.setLong(14, snapshot.lastSeen());
                statement.addBatch();
                written++;
                if (++pending >= batchSize) {
                    statement.executeBatch();
                    connection.commit();
                    pending = 0;
                }
            }
            if (pending > 0) {
                statement.executeBatch();
            }
            connection.commit();
        } catch (SQLException ex) {
            connection.rollback();
            throw ex;
        } finally {
            connection.setAutoCommit(previousAutoCommit);
        }
        return written;
    }

    /** Flags shops as {@code GONE} (broken sign / sign no longer found). */
    public static int markGone(Connection connection, Collection<ShopLocation> locations, long now) throws SQLException {
        if (locations.isEmpty()) {
            return 0;
        }
        String sql = "UPDATE shops SET status = 'GONE', last_seen = ? WHERE world = ? AND x = ? AND y = ? AND z = ?";
        int updated = 0;
        boolean previousAutoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (ShopLocation location : locations) {
                statement.setLong(1, now);
                statement.setString(2, location.world());
                statement.setInt(3, location.x());
                statement.setInt(4, location.y());
                statement.setInt(5, location.z());
                statement.addBatch();
                updated++;
            }
            statement.executeBatch();
            connection.commit();
        } catch (SQLException ex) {
            connection.rollback();
            throw ex;
        } finally {
            connection.setAutoCommit(previousAutoCommit);
        }
        return updated;
    }

    /** Loads every non-GONE shop for the in-memory read cache. */
    public static List<ShopRow> loadAll(Connection connection) throws SQLException {
        List<ShopRow> rows = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(SELECT_ALL);
             ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                ShopRow row = read(rs);
                if (row != null) {
                    rows.add(row);
                }
            }
        }
        return rows;
    }

    /** Deletes shops that were not re-verified since {@code cutoff}, plus everything marked GONE. */
    public static int purge(Connection connection, long cutoff) throws SQLException {
        int removed;
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM shops WHERE last_seen < ? OR status = 'GONE'")) {
            statement.setLong(1, cutoff);
            removed = statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM wtb_notified WHERE shop_id NOT IN (SELECT id FROM shops)")) {
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM favorites WHERE shop_id NOT IN (SELECT id FROM shops)")) {
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM search_log WHERE searched_at < ?")) {
            statement.setLong(1, cutoff);
            statement.executeUpdate();
        }
        return removed;
    }

    public static void logSearch(Connection connection, Material material, boolean hadResults, long now) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO search_log (material, searched_at, had_results) VALUES (?, ?, ?)")) {
            statement.setString(1, material.name());
            statement.setLong(2, now);
            statement.setInt(3, hadResults ? 1 : 0);
            statement.executeUpdate();
        }
    }

    /** Unmet demand: what people searched for without finding anything. */
    public static List<DemandRow> topDemand(Connection connection, long since, int limit) throws SQLException {
        String sql = """
                SELECT material,
                       SUM(CASE WHEN had_results = 0 THEN 1 ELSE 0 END) AS missed,
                       COUNT(*) AS total
                FROM search_log
                WHERE searched_at >= ?
                GROUP BY material
                HAVING missed > 0
                ORDER BY missed DESC, total DESC
                LIMIT ?
                """;
        List<DemandRow> rows = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, since);
            statement.setInt(2, limit);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    Material material = Material.matchMaterial(rs.getString("material"));
                    if (material != null) {
                        rows.add(new DemandRow(material, rs.getInt("missed"), rs.getInt("total")));
                    }
                }
            }
        }
        return rows;
    }

    public static Set<Long> favorites(Connection connection, UUID player) throws SQLException {
        Set<Long> ids = new LinkedHashSet<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT shop_id FROM favorites WHERE player_uuid = ?")) {
            statement.setString(1, player.toString());
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    ids.add(rs.getLong(1));
                }
            }
        }
        return ids;
    }

    /** @return {@code true} when the shop is a favorite after the call. */
    public static boolean toggleFavorite(Connection connection, UUID player, long shopId, long now) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM favorites WHERE player_uuid = ? AND shop_id = ?")) {
            statement.setString(1, player.toString());
            statement.setLong(2, shopId);
            if (statement.executeUpdate() > 0) {
                return false;
            }
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT OR IGNORE INTO favorites (player_uuid, shop_id, created_at) VALUES (?, ?, ?)")) {
            statement.setString(1, player.toString());
            statement.setLong(2, shopId);
            statement.setLong(3, now);
            statement.executeUpdate();
        }
        return true;
    }

    private static ShopRow read(ResultSet rs) throws SQLException {
        Material material = Material.matchMaterial(rs.getString("material"));
        if (material == null) {
            return null;
        }
        String rawUuid = rs.getString("owner_uuid");
        UUID ownerUuid = null;
        if (rawUuid != null && !rawUuid.isBlank()) {
            try {
                ownerUuid = UUID.fromString(rawUuid);
            } catch (IllegalArgumentException ignored) {
                ownerUuid = null;
            }
        }
        double sell = rs.getDouble("sell_price");
        Double sellPrice = rs.wasNull() ? null : sell;
        double buy = rs.getDouble("buy_price");
        Double buyPrice = rs.wasNull() ? null : buy;

        return new ShopRow(
                rs.getLong("id"),
                rs.getString("world"),
                rs.getInt("x"),
                rs.getInt("y"),
                rs.getInt("z"),
                ownerUuid,
                rs.getString("owner_name"),
                material,
                rs.getInt("bundle_amount"),
                sellPrice,
                buyPrice,
                rs.getDouble("unit_price"),
                rs.getInt("stock"),
                ShopStatus.parse(rs.getString("status")),
                rs.getLong("last_seen"));
    }

    private static void setNullableDouble(PreparedStatement statement, int index, Double value) throws SQLException {
        if (value == null) {
            statement.setNull(index, Types.REAL);
        } else {
            statement.setDouble(index, value);
        }
    }

    /** Aggregated {@code search_log} entry used by {@code /market top}. */
    public record DemandRow(Material material, int misses, int searches) {
    }
}
