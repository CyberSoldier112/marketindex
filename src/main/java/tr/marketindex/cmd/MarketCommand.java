package tr.marketindex.cmd;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import tr.marketindex.MarketIndexPlugin;
import tr.marketindex.config.Messages;
import tr.marketindex.cmd.sub.MineCommand;
import tr.marketindex.cmd.sub.PriceCommand;
import tr.marketindex.cmd.sub.PurgeCommand;
import tr.marketindex.cmd.sub.ReloadCommand;
import tr.marketindex.cmd.sub.ScanCommand;
import tr.marketindex.cmd.sub.SearchCommand;
import tr.marketindex.cmd.sub.TopCommand;
import tr.marketindex.cmd.sub.WtbCommand;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Entry point for {@code /market}; dispatches to the registered subcommands. */
public final class MarketCommand implements CommandExecutor {

    private final MarketIndexPlugin plugin;
    private final Map<String, Subcommand> subcommands = new LinkedHashMap<>();

    public MarketCommand(MarketIndexPlugin plugin) {
        this.plugin = plugin;
        register(new SearchCommand(plugin));
        register(new PriceCommand(plugin));
        register(new TopCommand(plugin));
        register(new WtbCommand(plugin));
        register(new MineCommand(plugin));
        register(new ScanCommand(plugin));
        register(new PurgeCommand(plugin));
        register(new ReloadCommand(plugin));
    }

    private void register(Subcommand subcommand) {
        subcommands.put(subcommand.name(), subcommand);
    }

    public Map<String, Subcommand> subcommands() {
        return subcommands;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            sendHelp(sender, label);
            return true;
        }
        Subcommand subcommand = subcommands.get(args[0].toLowerCase(Locale.ROOT));
        if (subcommand == null) {
            plugin.messages().error(sender, "Unknown subcommand <white><name></white>. Try <white>/<label> help</white>.",
                    Messages.ph("name", args[0]), Messages.ph("label", label));
            return true;
        }
        if (!sender.hasPermission(subcommand.permission())) {
            plugin.messages().error(sender, "You do not have permission to do that.");
            return true;
        }
        subcommand.execute(sender, Arrays.copyOfRange(args, 1, args.length));
        return true;
    }

    private void sendHelp(CommandSender sender, String label) {
        Messages messages = plugin.messages();
        messages.send(sender, "<aqua>MarketIndex</aqua> <gray>- player shop search engine</gray>");
        for (Subcommand subcommand : subcommands.values()) {
            if (!sender.hasPermission(subcommand.permission())) {
                continue;
            }
            messages.sendRaw(sender, "<gray> <white>/<label> <name> <usage></white> <dark_gray>-</dark_gray> <desc></gray>",
                    Messages.ph("label", label),
                    Messages.ph("name", subcommand.name()),
                    Messages.ph("usage", subcommand.usage()),
                    Messages.ph("desc", subcommand.description()));
        }
    }
}
