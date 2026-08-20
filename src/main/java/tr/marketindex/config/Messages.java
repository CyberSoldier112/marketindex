package tr.marketindex.config;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.command.CommandSender;

/** Central place for building and sending Adventure components. */
public final class Messages {

    private final MiniMessage miniMessage = MiniMessage.miniMessage();
    private Component prefix = Component.empty();

    public void setPrefix(String legacyPrefix) {
        this.prefix = legacyPrefix == null || legacyPrefix.isEmpty()
                ? Component.empty()
                : LegacyComponentSerializer.legacyAmpersand().deserialize(legacyPrefix);
    }

    public Component prefix() {
        return prefix;
    }

    public Component parse(String miniMessageText, TagResolver... resolvers) {
        return miniMessage.deserialize(miniMessageText, resolvers);
    }

    public Component prefixed(String miniMessageText, TagResolver... resolvers) {
        return Component.empty().append(prefix).append(parse(miniMessageText, resolvers));
    }

    public void send(CommandSender target, String miniMessageText, TagResolver... resolvers) {
        target.sendMessage(prefixed(miniMessageText, resolvers));
    }

    /** Sends a line without the prefix - used for multi-line listings. */
    public void sendRaw(CommandSender target, String miniMessageText, TagResolver... resolvers) {
        target.sendMessage(parse(miniMessageText, resolvers));
    }

    public void error(CommandSender target, String miniMessageText, TagResolver... resolvers) {
        target.sendMessage(Component.empty().append(prefix)
                .append(parse("<red>" + miniMessageText + "</red>", resolvers)));
    }

    public static TagResolver ph(String key, String value) {
        return Placeholder.unparsed(key, value == null ? "" : value);
    }

    public static TagResolver ph(String key, Number value) {
        return Placeholder.unparsed(key, String.valueOf(value));
    }
}
