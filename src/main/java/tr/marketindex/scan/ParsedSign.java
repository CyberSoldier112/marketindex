package tr.marketindex.scan;

import org.bukkit.Material;

/** A {@link RawSign} whose item text has been resolved to a real {@link Material}. */
public record ParsedSign(String format,
                         String owner,
                         Material material,
                         int bundleAmount,
                         Double buyPrice,
                         Double sellPrice,
                         double unitPrice) {

    /** Shops that sell to players have a sell price; buy-only shops do not. */
    public boolean sells() {
        return sellPrice != null && sellPrice > 0;
    }

    /** Shops that buy from players have a buy price. */
    public boolean buys() {
        return buyPrice != null && buyPrice > 0;
    }
}
