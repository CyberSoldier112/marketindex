package tr.marketindex.config;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Immutable snapshot of config.yml. A fresh instance is built on every {@code /market reload}
 * and swapped in atomically, so nothing ever reads a half-updated configuration.
 */
public final class ConfigModel {

    // --- scan ---
    public final boolean scanOnChunkLoad;
    public final int chunkScanDelayTicks;
    public final int maxChunksPerTick;
    public final int containerSearchRadius;
    public final Set<String> worldsBlacklist;

    // --- sign formats ---
    public final List<SignFormat> signFormats;

    // --- item matching ---
    public final Map<String, Material> aliases;
    public final boolean ignoreNbt;

    // --- index ---
    public final int staleAfterDays;
    public final int resultsPerPage;
    public final int maxDistanceBlocks;
    public final boolean showCoordinates;
    public final PriceMetric priceMetric;

    // --- wtb ---
    public final int wtbMaxActivePerPlayer;
    public final int wtbDefaultDurationDays;
    public final int wtbMaxDurationDays;
    public final boolean wtbNotifyOnMatch;
    public final int wtbNotifyCooldownMinutes;

    // --- database ---
    public final String databaseFile;
    public final int writeBatchSize;
    public final boolean vacuumOnStartup;

    // --- messages ---
    public final String messagePrefix;

    private ConfigModel(FileConfiguration cfg, Logger log) {
        this.scanOnChunkLoad = cfg.getBoolean("scan.on-chunk-load", true);
        this.chunkScanDelayTicks = clamp(cfg.getInt("scan.chunk-scan-delay-ticks", 40), 0, 20 * 60);
        this.maxChunksPerTick = clamp(cfg.getInt("scan.max-chunks-per-tick", 4), 1, 64);
        this.containerSearchRadius = clamp(cfg.getInt("scan.container-search-radius", 1), 0, 5);

        Set<String> blacklist = new HashSet<>();
        for (String world : cfg.getStringList("scan.worlds-blacklist")) {
            if (world != null && !world.isBlank()) {
                blacklist.add(world.toLowerCase(Locale.ROOT));
            }
        }
        this.worldsBlacklist = Collections.unmodifiableSet(blacklist);

        this.signFormats = Collections.unmodifiableList(readSignFormats(cfg, log));
        this.aliases = Collections.unmodifiableMap(readAliases(cfg, log));
        this.ignoreNbt = cfg.getBoolean("item-matching.ignore-nbt", true);

        this.staleAfterDays = clamp(cfg.getInt("index.stale-after-days", 7), 1, 3650);
        this.resultsPerPage = clamp(cfg.getInt("index.results-per-page", 45), 9, 45);
        this.maxDistanceBlocks = cfg.getInt("index.max-distance-blocks", -1);
        this.showCoordinates = cfg.getBoolean("index.show-coordinates", true);
        this.priceMetric = PriceMetric.parse(cfg.getString("index.price-metric", "median"), PriceMetric.MEDIAN);

        this.wtbMaxActivePerPlayer = clamp(cfg.getInt("wtb.max-active-per-player", 3), 1, 100);
        this.wtbMaxDurationDays = clamp(cfg.getInt("wtb.max-duration-days", 30), 1, 3650);
        this.wtbDefaultDurationDays = clamp(cfg.getInt("wtb.default-duration-days", 7), 1, this.wtbMaxDurationDays);
        this.wtbNotifyOnMatch = cfg.getBoolean("wtb.notify-on-match", true);
        this.wtbNotifyCooldownMinutes = clamp(cfg.getInt("wtb.notify-cooldown-minutes", 30), 0, 24 * 60);

        String file = cfg.getString("database.file", "marketindex.db");
        this.databaseFile = (file == null || file.isBlank()) ? "marketindex.db" : file.trim();
        this.writeBatchSize = clamp(cfg.getInt("database.write-batch-size", 200), 1, 10_000);
        this.vacuumOnStartup = cfg.getBoolean("database.vacuum-on-startup", false);

        String prefix = cfg.getString("messages.prefix", "&8[&bMarket&8] &r");
        this.messagePrefix = prefix == null ? "" : prefix;
    }

    public static ConfigModel load(FileConfiguration cfg, Logger log) {
        return new ConfigModel(cfg, log);
    }

    private static List<SignFormat> readSignFormats(FileConfiguration cfg, Logger log) {
        List<SignFormat> formats = new ArrayList<>();
        ConfigurationSection root = cfg.getConfigurationSection("sign-formats");
        if (root == null) {
            log.warning("No 'sign-formats' section found - no shop sign will ever be indexed.");
            return formats;
        }
        for (String key : root.getKeys(false)) {
            ConfigurationSection section = root.getConfigurationSection(key);
            if (section == null) {
                continue;
            }
            Pattern[] lines = new Pattern[4];
            boolean valid = true;
            boolean any = false;
            for (int i = 0; i < 4; i++) {
                String raw = section.getString("line" + i);
                if (raw == null || raw.isEmpty()) {
                    continue;
                }
                try {
                    lines[i] = Pattern.compile(raw);
                    any = true;
                } catch (PatternSyntaxException ex) {
                    log.warning("sign-formats." + key + ".line" + i + " is not a valid regex: " + ex.getDescription());
                    valid = false;
                    break;
                }
            }
            if (!valid || !any) {
                if (valid) {
                    log.warning("sign-format '" + key + "' has no line patterns and was skipped.");
                }
                continue;
            }
            formats.add(new SignFormat(key, lines));
        }
        if (formats.isEmpty()) {
            log.warning("Every configured sign format was rejected - nothing will be indexed.");
        }
        return formats;
    }

    private static Map<String, Material> readAliases(FileConfiguration cfg, Logger log) {
        Map<String, Material> aliases = new HashMap<>();
        ConfigurationSection section = cfg.getConfigurationSection("item-matching.aliases");
        if (section == null) {
            return aliases;
        }
        for (String key : section.getKeys(false)) {
            String value = section.getString(key);
            if (value == null || value.isBlank()) {
                continue;
            }
            Material material = Material.matchMaterial(value.trim().toUpperCase(Locale.ROOT));
            if (material == null) {
                log.warning("item-matching.aliases." + key + " points at unknown material '" + value + "'.");
                continue;
            }
            aliases.put(key.trim().toLowerCase(Locale.ROOT), material);
        }
        return aliases;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    public long staleBeforeMillis(long now) {
        return now - (staleAfterDays * 86_400_000L);
    }
}
