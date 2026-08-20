package tr.marketindex.scan;

import org.junit.jupiter.api.Test;
import tr.marketindex.config.SignFormat;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Parser tests. Everything here runs without a server: {@link SignParser#parseRaw} only touches
 * strings and regexes, which is exactly why that step was split out from material resolution.
 *
 * <p>The patterns mirror the shipped config.yml.</p>
 */
class SignParserTest {

    private static final SignFormat CHESTSHOP = new SignFormat("chestshop", new Pattern[]{
            Pattern.compile("^(?<owner>[A-Za-z0-9_]{3,16})$"),
            Pattern.compile("^(?<amount>\\d+)$"),
            Pattern.compile("^(?:B (?<buyPrice>[0-9.]+))?\\s*:?\\s*(?:(?<sellPrice>[0-9.]+) S)?$"),
            Pattern.compile("^(?<item>.+)$")
    });

    private static final SignFormat QUICKSHOP = new SignFormat("quickshop-display", new Pattern[]{
            Pattern.compile("^\\[QuickShop\\]$"),
            Pattern.compile("^(?<item>.+)$"),
            Pattern.compile("^Fiyat: (?<sellPrice>[0-9.]+)$"),
            Pattern.compile("^Stok: (?<amount>\\d+)$")
    });

    private static final List<SignFormat> FORMATS = List.of(CHESTSHOP, QUICKSHOP);

    private static Optional<RawSign> parse(String line0, String line1, String line2, String line3) {
        return SignParser.parseRaw(FORMATS, new String[]{line0, line1, line2, line3});
    }

    // ------------------------------------------------------------------- ChestShop price line

    @Test
    void bothPricesOnOneLine() {
        RawSign sign = parse("Steve", "64", "B 10:5 S", "DIAMOND").orElseThrow();

        assertEquals("chestshop", sign.format());
        assertEquals("Steve", sign.owner());
        assertEquals(64, sign.amount());
        assertEquals(10.0D, sign.buyPrice().doubleValue());
        assertEquals(5.0D, sign.sellPrice().doubleValue());
        assertEquals("DIAMOND", sign.item());
    }

    @Test
    void buyOnlySign() {
        RawSign sign = parse("Steve", "64", "B 10", "DIAMOND").orElseThrow();

        assertEquals(10.0D, sign.buyPrice().doubleValue());
        assertNull(sign.sellPrice(), "a buy-only sign must not invent a sell price");
    }

    @Test
    void sellOnlySign() {
        RawSign sign = parse("Steve", "64", "5 S", "DIAMOND").orElseThrow();

        assertNull(sign.buyPrice(), "a sell-only sign must not invent a buy price");
        assertEquals(5.0D, sign.sellPrice().doubleValue());
    }

    @Test
    void unpricedSignIsRejected() {
        // The price line pattern happily matches an empty line - but a sign with no price at all
        // carries no market information and must not be indexed.
        assertTrue(parse("Steve", "64", "", "DIAMOND").isEmpty());
    }

    @Test
    void garbagePriceLineIsRejected() {
        assertTrue(parse("Steve", "64", "free stuff!!", "DIAMOND").isEmpty());
    }

    @Test
    void nonShopSignIsRejected() {
        assertTrue(parse("Welcome", "to", "my", "base").isEmpty(),
                "a decorative sign must not match any format");
    }

    // ------------------------------------------------------------------------- bundle amounts

    @Test
    void zeroBundleAmountIsRejected() {
        assertTrue(parse("Steve", "0", "5 S", "DIAMOND").isEmpty(),
                "amount 0 would mean dividing by zero when computing the unit price");
    }

    @Test
    void unitPriceRejectsNonPositiveBundles() {
        assertThrows(IllegalArgumentException.class, () -> SignParser.unitPrice(5.0D, null, 0));
        assertThrows(IllegalArgumentException.class, () -> SignParser.unitPrice(5.0D, null, -3));
    }

    @Test
    void unitPriceIsConsistentAcrossBundleSizes() {
        // 640 for 64, 160 for 16 and 10 for 1 all describe the same 10-per-item market price.
        assertEquals(10.0D, parse("Steve", "64", "640 S", "DIAMOND").orElseThrow().unitPrice(), 1e-9);
        assertEquals(10.0D, parse("Steve", "16", "160 S", "DIAMOND").orElseThrow().unitPrice(), 1e-9);
        assertEquals(10.0D, parse("Steve", "1", "10 S", "DIAMOND").orElseThrow().unitPrice(), 1e-9);
    }

    @Test
    void unitPricePrefersTheSellPrice() {
        RawSign sign = parse("Steve", "64", "B 128:640 S", "DIAMOND").orElseThrow();

        assertEquals(10.0D, sign.unitPrice(), 1e-9, "buyers care about what they pay");
    }

    @Test
    void buyOnlyShopFallsBackToItsBuyPrice() {
        RawSign sign = parse("Steve", "32", "B 64", "DIAMOND").orElseThrow();

        assertEquals(2.0D, sign.unitPrice(), 1e-9);
    }

    // ------------------------------------------------------------------------- other formats

    @Test
    void quickShopFormatIsRecognised() {
        RawSign sign = parse("[QuickShop]", "Diamond Sword", "Fiyat: 250.5", "Stok: 12").orElseThrow();

        assertEquals("quickshop-display", sign.format());
        assertEquals("Diamond Sword", sign.item());
        assertEquals(250.5D, sign.sellPrice().doubleValue());
        assertEquals(12, sign.amount());
        assertNull(sign.owner(), "the QuickShop layout carries no owner name");
    }

    @Test
    void formatsAreTriedInOrderAndDoNotBleedIntoEachOther() {
        assertTrue(parse("[QuickShop]", "Diamond", "Fiyat: abc", "Stok: 12").isEmpty());
    }

    // -------------------------------------------------------------------------- normalisation

    @Test
    void itemKeysAreNormalised() {
        assertEquals("diamond", SignParser.normalizeItemKey(" Diamond "));
        assertEquals("ender_chest", SignParser.normalizeItemKey("Ender Chest"));
        assertEquals("ender_chest", SignParser.normalizeItemKey("minecraft:ender_chest"));
        assertEquals("ender_chest", SignParser.normalizeItemKey("ENDER-CHEST"));
        assertEquals("", SignParser.normalizeItemKey(null));
    }

    @Test
    void declaredGroupsAreDiscoveredFromThePattern() {
        assertEquals(List.of("buyPrice", "sellPrice"),
                List.copyOf(SignFormat.declaredGroups(
                        "^(?:B (?<buyPrice>[0-9.]+))?\\s*:?\\s*(?:(?<sellPrice>[0-9.]+) S)?$")));
        assertTrue(SignFormat.declaredGroups("^\\[QuickShop\\]$").isEmpty());
    }

    @Test
    void unconfiguredLinesMatchAnything() {
        SignFormat lenient = new SignFormat("lenient", new Pattern[]{
                null, null, Pattern.compile("^(?<sellPrice>[0-9.]+)$"), Pattern.compile("^(?<item>.+)$")
        });

        RawSign sign = SignParser.parseRaw(List.of(lenient),
                new String[]{"anything", "at all", "12", "DIRT"}).orElseThrow();

        assertEquals(1, sign.amount(), "a sign without an amount sells one item at a time");
        assertEquals(12.0D, sign.unitPrice(), 1e-9);
    }
}
