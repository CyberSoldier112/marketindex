package tr.marketindex.scan;

import org.bukkit.Material;
import tr.marketindex.config.ConfigModel;
import tr.marketindex.config.SignFormat;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * Turns four lines of sign text into a shop definition.
 *
 * <p>The {@link #parseRaw} half is a pure function over strings and regexes - no Bukkit types -
 * so the tricky price/bundle arithmetic can be covered by plain JUnit tests. Only
 * {@link #resolveMaterial} needs the server.</p>
 */
public final class SignParser {

    private final ConfigModel config;
    private final Logger logger;
    /** Item texts already reported as unknown, so the console is warned exactly once each. */
    private final Set<String> warnedItems = ConcurrentHashMap.newKeySet();

    public SignParser(ConfigModel config, Logger logger) {
        this.config = config;
        this.logger = logger;
    }

    /**
     * Matches the sign against every configured format, in order, and validates the captured
     * values.
     *
     * @return empty when no format matched or the captured values are unusable
     */
    public static Optional<RawSign> parseRaw(List<SignFormat> formats, String[] lines) {
        if (formats == null || lines == null) {
            return Optional.empty();
        }
        for (SignFormat format : formats) {
            Optional<Map<String, String>> matched = format.match(lines);
            if (matched.isEmpty()) {
                continue;
            }
            Optional<RawSign> parsed = build(format.name(), matched.get());
            if (parsed.isPresent()) {
                return parsed;
            }
        }
        return Optional.empty();
    }

    private static Optional<RawSign> build(String formatName, Map<String, String> groups) {
        String item = groups.get("item");
        if (item == null || item.isBlank()) {
            return Optional.empty();
        }

        // A sign without an explicit bundle size sells one item at a time.
        int amount = 1;
        String rawAmount = groups.get("amount");
        if (rawAmount != null) {
            Integer parsed = parseInt(rawAmount);
            // No bundle size means no way to compute a unit price - reject instead of dividing by zero.
            if (parsed == null || parsed < 1) {
                return Optional.empty();
            }
            amount = parsed;
        }

        Double buyPrice = parsePrice(groups.get("buyPrice"));
        Double sellPrice = parsePrice(groups.get("sellPrice"));
        if (groups.containsKey("buyPrice") && buyPrice == null) {
            return Optional.empty();
        }
        if (groups.containsKey("sellPrice") && sellPrice == null) {
            return Optional.empty();
        }
        // Neither side priced: the sign carries no market information.
        if (buyPrice == null && sellPrice == null) {
            return Optional.empty();
        }

        String owner = groups.get("owner");
        return Optional.of(new RawSign(formatName, owner, amount, buyPrice, sellPrice, item.trim()));
    }

    /**
     * Unit price of a bundle. Prefers the price a buyer pays; buy-only shops fall back to their
     * buy price so they still sort sensibly.
     *
     * @throws IllegalArgumentException when {@code bundleAmount} is not positive
     */
    public static double unitPrice(Double sellPrice, Double buyPrice, int bundleAmount) {
        if (bundleAmount < 1) {
            throw new IllegalArgumentException("bundleAmount must be >= 1, got " + bundleAmount);
        }
        Double base = sellPrice != null ? sellPrice : buyPrice;
        if (base == null) {
            return 0.0D;
        }
        return base / bundleAmount;
    }

    /** Lower-cases, strips the {@code minecraft:} namespace and turns spaces into underscores. */
    public static String normalizeItemKey(String raw) {
        if (raw == null) {
            return "";
        }
        String key = raw.trim().toLowerCase(Locale.ROOT);
        if (key.startsWith("minecraft:")) {
            key = key.substring("minecraft:".length());
        }
        return key.replace(' ', '_').replace('-', '_');
    }

    private static Integer parseInt(String raw) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /** @return the parsed price, or {@code null} when it is malformed or not a sane amount */
    private static Double parsePrice(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        double value;
        try {
            value = Double.parseDouble(raw.trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
        if (Double.isNaN(value) || Double.isInfinite(value) || value < 0) {
            return null;
        }
        return value;
    }

    // ---------------------------------------------------------------- server-side resolution

    /** Full parse including material resolution. */
    public Optional<ParsedSign> parse(String[] lines) {
        Optional<RawSign> raw = parseRaw(config.signFormats, lines);
        if (raw.isEmpty()) {
            return Optional.empty();
        }
        RawSign sign = raw.get();
        Material material = resolveMaterial(sign.item());
        if (material == null) {
            return Optional.empty();
        }
        return Optional.of(new ParsedSign(
                sign.format(),
                sign.owner(),
                material,
                sign.amount(),
                sign.buyPrice(),
                sign.sellPrice(),
                sign.unitPrice()));
    }

    /**
     * Resolves sign text to a material via the configured aliases first, then Bukkit's own
     * matcher. Unknown names are logged once and never indexed.
     */
    public Material resolveMaterial(String rawItem) {
        String key = normalizeItemKey(rawItem);
        if (key.isEmpty()) {
            return null;
        }
        Material alias = config.aliases.get(key);
        if (alias != null) {
            return alias;
        }
        Material material = Material.matchMaterial(key);
        if (material == null && key.length() > 1 && key.endsWith("s")) {
            material = Material.matchMaterial(key.substring(0, key.length() - 1));
        }
        if (material == null || !material.isItem()) {
            if (warnedItems.add(key)) {
                logger.warning("Shop sign refers to unknown item '" + rawItem + "' - not indexed. "
                        + "Add an entry under item-matching.aliases if this is intentional.");
            }
            return null;
        }
        return material;
    }

    /** Called on reload so renamed aliases can produce a fresh warning. */
    public void clearWarnings() {
        warnedItems.clear();
    }
}
