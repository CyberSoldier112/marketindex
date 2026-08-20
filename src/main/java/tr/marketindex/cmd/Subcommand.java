package tr.marketindex.cmd;

import org.bukkit.command.CommandSender;

import java.util.List;

/** One {@code /market ...} branch. */
public interface Subcommand {

    String name();

    String permission();

    /** Argument syntax without the leading {@code /market <name>}. */
    String usage();

    String description();

    /** @param args arguments after the subcommand name */
    void execute(CommandSender sender, String[] args);

    /** @return tab suggestions for {@code args}, which excludes the subcommand name */
    default List<String> complete(CommandSender sender, String[] args) {
        return List.of();
    }
}
