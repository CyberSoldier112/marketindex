package tr.marketindex.store;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.logging.Logger;

/**
 * Schema bootstrap and forward migrations. A freshly deleted database file simply starts at
 * version 0 and walks through every step, so wiping the file is always a clean restart.
 */
public final class Migrations {

    public static final int CURRENT_VERSION = 2;

    private static final String[] V1 = {
            """
            CREATE TABLE IF NOT EXISTS shops (
              id            INTEGER PRIMARY KEY AUTOINCREMENT,
              world         TEXT    NOT NULL,
              x INTEGER NOT NULL, y INTEGER NOT NULL, z INTEGER NOT NULL,
              owner_uuid    TEXT,
              owner_name    TEXT    NOT NULL,
              material      TEXT    NOT NULL,
              bundle_amount INTEGER NOT NULL,
              sell_price    REAL,
              buy_price     REAL,
              unit_price    REAL,
              stock         INTEGER NOT NULL DEFAULT 0,
              status        TEXT    NOT NULL DEFAULT 'ACTIVE',
              last_seen     INTEGER NOT NULL,
              UNIQUE(world, x, y, z)
            )
            """,
            "CREATE INDEX IF NOT EXISTS idx_shops_lookup ON shops(material, status, unit_price)",
            "CREATE INDEX IF NOT EXISTS idx_shops_owner  ON shops(owner_uuid)",
            """
            CREATE TABLE IF NOT EXISTS buy_orders (
              id          INTEGER PRIMARY KEY AUTOINCREMENT,
              buyer_uuid  TEXT NOT NULL,
              buyer_name  TEXT NOT NULL,
              material    TEXT NOT NULL,
              amount      INTEGER NOT NULL,
              unit_price  REAL NOT NULL,
              note        TEXT,
              created_at  INTEGER NOT NULL,
              expires_at  INTEGER NOT NULL
            )
            """,
            "CREATE INDEX IF NOT EXISTS idx_orders_material ON buy_orders(material, expires_at)",
            """
            CREATE TABLE IF NOT EXISTS search_log (
              material    TEXT NOT NULL,
              searched_at INTEGER NOT NULL,
              had_results INTEGER NOT NULL
            )
            """,
            "CREATE INDEX IF NOT EXISTS idx_searchlog_time ON search_log(searched_at)",
            """
            CREATE TABLE IF NOT EXISTS wtb_notified (
              order_id INTEGER NOT NULL,
              shop_id  INTEGER NOT NULL,
              PRIMARY KEY(order_id, shop_id)
            )
            """
    };

    private static final String[] V2 = {
            """
            CREATE TABLE IF NOT EXISTS favorites (
              player_uuid TEXT    NOT NULL,
              shop_id     INTEGER NOT NULL,
              created_at  INTEGER NOT NULL,
              PRIMARY KEY(player_uuid, shop_id)
            )
            """
    };

    private Migrations() {
    }

    public static void apply(Connection connection, Logger log) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE IF NOT EXISTS schema_version (version INTEGER NOT NULL)");
        }

        int version = readVersion(connection);
        if (version >= CURRENT_VERSION) {
            return;
        }

        boolean previousAutoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            if (version < 1) {
                execute(connection, V1);
                log.info("Created MarketIndex schema (version 1).");
            }
            if (version < 2) {
                execute(connection, V2);
                log.info("Migrated MarketIndex schema to version 2 (favorites).");
            }
            writeVersion(connection, CURRENT_VERSION);
            connection.commit();
        } catch (SQLException ex) {
            connection.rollback();
            throw ex;
        } finally {
            connection.setAutoCommit(previousAutoCommit);
        }
    }

    private static void execute(Connection connection, String[] statements) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            for (String sql : statements) {
                statement.execute(sql);
            }
        }
    }

    private static int readVersion(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT MAX(version) FROM schema_version")) {
            if (rs.next()) {
                int value = rs.getInt(1);
                return rs.wasNull() ? 0 : value;
            }
        }
        return 0;
    }

    private static void writeVersion(Connection connection, int version) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("DELETE FROM schema_version");
            statement.executeUpdate("INSERT INTO schema_version(version) VALUES (" + version + ")");
        }
    }
}
