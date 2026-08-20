package tr.marketindex.scan;

/**
 * The result of matching sign text against the configured formats, before any Bukkit type is
 * involved. Keeping this step pure is what makes the parser unit testable without a server.
 *
 * @param format     name of the sign-format that matched
 * @param owner      captured owner name, or {@code null} when the format does not carry one
 * @param amount     bundle size written on the sign (always &gt;= 1)
 * @param buyPrice   price the shop pays when a player sells to it, or {@code null}
 * @param sellPrice  price a player pays to buy from the shop, or {@code null}
 * @param item       raw item text, still unresolved
 */
public record RawSign(String format,
                      String owner,
                      int amount,
                      Double buyPrice,
                      Double sellPrice,
                      String item) {

    /**
     * Unit price used for sorting and price statistics. Prefers the price a buyer would pay;
     * falls back to the shop's buy price for buy-only shops.
     */
    public double unitPrice() {
        return SignParser.unitPrice(sellPrice, buyPrice, amount);
    }
}
