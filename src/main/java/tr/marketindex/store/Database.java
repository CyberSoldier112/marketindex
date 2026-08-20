package tr.marketindex.store;

import org.bukkit.plugin.Plugin;
import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteDataSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Owns the single SQLite connection. Every statement runs on one dedicated worker thread, which
 * keeps SQLite happy (no cross-thread connection sharing) and guarantees the main server thread
 * never performs disk IO.
 */
public final class Database {

    private final Plugin plugin;
    private final Path file;
    private final ExecutorService executor;
    private volatile Connection connection;

    public Database(Plugin plugin, Path file) {
        this.plugin = plugin;
        this.file = file;
        this.executor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "MarketIndex-DB");
            thread.setDaemon(true);
            return thread;
        });
    }

    public void open(boolean vacuumOnStartup) throws SQLException, IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());

        SQLiteConfig sqliteConfig = new SQLiteConfig();
        sqliteConfig.setJournalMode(SQLiteConfig.JournalMode.WAL);
        sqliteConfig.setSynchronous(SQLiteConfig.SynchronousMode.NORMAL);
        sqliteConfig.setBusyTimeout(5_000);
        sqliteConfig.enforceForeignKeys(false);

        SQLiteDataSource dataSource = new SQLiteDataSource(sqliteConfig);
        dataSource.setUrl("jdbc:sqlite:" + file.toAbsolutePath());

        Connection opened = dataSource.getConnection();
        opened.setAutoCommit(true);
        this.connection = opened;

        Migrations.apply(opened, plugin.getLogger());

        if (vacuumOnStartup) {
            try (Statement statement = opened.createStatement()) {
                statement.execute("VACUUM");
            }
        }
    }

    public boolean isOpen() {
        Connection current = connection;
        try {
            return current != null && !current.isClosed();
        } catch (SQLException ex) {
            return false;
        }
    }

    /** Runs {@code task} on the database thread. */
    public <T> CompletableFuture<T> submit(SqlTask<T> task) {
        CompletableFuture<T> future = new CompletableFuture<>();
        if (executor.isShutdown()) {
            future.completeExceptionally(new IllegalStateException("MarketIndex database is shutting down"));
            return future;
        }
        try {
            executor.execute(() -> {
                try {
                    future.complete(runNow(task));
                } catch (Throwable throwable) {
                    plugin.getLogger().log(Level.SEVERE, "Database task failed", throwable);
                    future.completeExceptionally(throwable);
                }
            });
        } catch (RuntimeException ex) {
            future.completeExceptionally(ex);
        }
        return future;
    }

    /**
     * Runs {@code task} on the calling thread. Only used during {@code onDisable}, when the
     * worker thread has already been shut down and blocking the main thread is acceptable.
     */
    public <T> T runNow(SqlTask<T> task) throws SQLException {
        Connection current = connection;
        if (current == null || current.isClosed()) {
            throw new SQLException("MarketIndex database connection is not open");
        }
        return task.run(current);
    }

    /** Stops accepting new work and waits for queued statements to finish. */
    public void close() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(15, TimeUnit.SECONDS)) {
                plugin.getLogger().warning("Database worker did not finish within 15s; forcing shutdown.");
                executor.shutdownNow();
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            executor.shutdownNow();
        }
        Connection current = connection;
        connection = null;
        if (current != null) {
            try {
                current.close();
            } catch (SQLException ex) {
                plugin.getLogger().log(Level.WARNING, "Failed to close the database connection", ex);
            }
        }
    }

    public static Throwable unwrap(Throwable throwable) {
        return throwable instanceof CompletionException && throwable.getCause() != null
                ? throwable.getCause()
                : throwable;
    }

    @FunctionalInterface
    public interface SqlTask<T> {
        T run(Connection connection) throws SQLException;
    }
}
