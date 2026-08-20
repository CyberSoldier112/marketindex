package tr.marketindex.cmd.sub;

import org.bukkit.command.CommandSender;
import tr.marketindex.MarketIndexPlugin;
import tr.marketindex.cmd.Subcommand;
import tr.marketindex.config.Messages;

/** {@code /market reload} - re-reads config.yml without restarting the server. */
public final class ReloadCommand implements Subcommand {

    private final MarketIndexPlugin plugin;

    public ReloadCommand(MarketIndexPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String name() {
        return "reload";
    }

    @Override
    public String permission() {
        return "marketindex.admin";
    }

    @Override
    public String usage() {
        return "";
    }

    @Override
    public String description() {
        return "Reload config.yml";
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        try {
            plugin.reloadSettings();
        } catch (RuntimeException ex) {
            plugin.messages().error(sender, "Reload failed: <white><error></white>",
                    Messages.ph("error", String.valueOf(ex.getMessage())));
            return;
        }
        plugin.messages().send(sender, "<green>Configuration reloaded.</green> "
                        + "<gray><formats> sign format(s), <shops> shop(s) cached.</gray>",
                Messages.ph("formats", plugin.config().signFormats.size()),
                Messages.ph("shops", plugin.shopIndex().size()));
        plugin.messages().sendRaw(sender,
                "<dark_gray>Note: database.file only takes effect after a restart.</dark_gray>");
    }
}
