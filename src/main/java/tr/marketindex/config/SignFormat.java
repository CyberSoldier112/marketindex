package tr.marketindex.config;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One configured sign layout. Every non-null line pattern has to match the corresponding
 * sign line; the named groups captured across all four lines are merged into a single map.
 *
 * <p>This class is deliberately free of any Bukkit type so that it can be unit tested
 * without a running server.</p>
 */
public final class SignFormat {

    /** Group names MarketIndex understands. Anything else in the regex is ignored. */
    public static final List<String> KNOWN_GROUPS = List.of("owner", "amount", "buyPrice", "sellPrice", "item");

    private static final Pattern GROUP_DECLARATION = Pattern.compile("\\(\\?<([A-Za-z][A-Za-z0-9]*)>");

    private final String name;
    private final Pattern[] lines;
    private final List<Set<String>> groups;

    public SignFormat(String name, Pattern[] lines) {
        if (lines == null || lines.length != 4) {
            throw new IllegalArgumentException("A sign format needs exactly 4 line slots");
        }
        this.name = name;
        this.lines = lines.clone();
        List<Set<String>> declared = new java.util.ArrayList<>(4);
        for (Pattern pattern : this.lines) {
            declared.add(pattern == null ? Set.of() : declaredGroups(pattern.pattern()));
        }
        this.groups = Collections.unmodifiableList(declared);
    }

    /**
     * Extracts the named groups a regex declares. {@code Pattern} does not expose this in a
     * portable way, so the pattern source is scanned instead.
     */
    public static Set<String> declaredGroups(String regex) {
        Set<String> found = new LinkedHashSet<>();
        Matcher matcher = GROUP_DECLARATION.matcher(regex);
        while (matcher.find()) {
            String group = matcher.group(1);
            if (KNOWN_GROUPS.contains(group)) {
                found.add(group);
            }
        }
        return found;
    }

    public String name() {
        return name;
    }

    /**
     * @param signLines exactly four plain-text sign lines (never {@code null} entries)
     * @return the merged named-group values, or empty when the sign does not match this format
     */
    public Optional<Map<String, String>> match(String[] signLines) {
        if (signLines == null || signLines.length < 4) {
            return Optional.empty();
        }
        Map<String, String> captured = new LinkedHashMap<>();
        for (int i = 0; i < 4; i++) {
            Pattern pattern = lines[i];
            if (pattern == null) {
                continue;
            }
            String line = signLines[i] == null ? "" : signLines[i].trim();
            Matcher matcher = pattern.matcher(line);
            if (!matcher.matches()) {
                return Optional.empty();
            }
            for (String group : groups.get(i)) {
                String value = matcher.group(group);
                if (value != null && !value.isBlank()) {
                    captured.put(group, value.trim());
                }
            }
        }
        return Optional.of(captured);
    }

    @Override
    public String toString() {
        return "SignFormat[" + name + "]";
    }
}
