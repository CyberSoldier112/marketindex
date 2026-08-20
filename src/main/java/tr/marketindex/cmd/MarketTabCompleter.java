package tr.marketindex.cmd;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Suggests subcommands, then delegates to the subcommand itself. */
public final class MarketTabCompleter implements TabCompleter {

    private final MarketCommand marketCommand;

    public MarketTabCompleter(MarketCommand marketCommand) {
        this.marketCommand = marketCommand;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (args.length <= 1) {
            String prefix = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
            List<String> names = new ArrayList<>();
            for (Subcommand subcommand : marketCommand.subcommands().values()) {
                if (sender.hasPermission(subcommand.permission()) && subcommand.name().startsWith(prefix)) {
                    names.add(subcommand.name());
                }
            }
            if ("help".startsWith(prefix)) {
                names.add("help");
            }
            return names;
        }
        Subcommand subcommand = marketCommand.subcommands().get(args[0].toLowerCase(Locale.ROOT));
        if (subcommand == null || !sender.hasPermission(subcommand.permission())) {
            return List.of();
        }
        return subcommand.complete(sender, Arrays.copyOfRange(args, 1, args.length));
    }

    /** Shared helper: item names matching what the player has typed so far. */
    public static List<String> completeMaterials(String prefix, int limit) {
        String lower = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
        List<String> matches = new ArrayList<>();
        for (org.bukkit.Material material : org.bukkit.Material.values()) {
            if (!material.isItem() || material.isLegacy()) {
                continue;
            }
            String name = material.name().toLowerCase(Locale.ROOT);
            if (name.startsWith(lower)) {
                matches.add(name);
                if (matches.size() >= limit) {
                    break;
                }
            }
        }
        return matches;
    }
}
