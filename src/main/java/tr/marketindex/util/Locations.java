package tr.marketindex.util;

import org.bukkit.Location;
import tr.marketindex.store.ShopRow;

import java.util.Locale;

/** Direction and distance helpers, used to describe shop positions in chat and GUI lore. */
public final class Locations {

    private static final String[] COMPASS = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};

    private Locations() {
    }

    /**
     * Cardinal direction from {@code from} towards the shop, using Minecraft's yaw convention
     * (+Z is south, +X is east).
     */
    public static String direction(Location from, ShopRow to) {
        double dx = to.x() + 0.5D - from.getX();
        double dz = to.z() + 0.5D - from.getZ();
        if (Math.abs(dx) < 0.001D && Math.abs(dz) < 0.001D) {
            return "here";
        }
        double degrees = Math.toDegrees(Math.atan2(-dx, dz));
        int index = (int) Math.round(((degrees + 360.0D) % 360.0D) / 45.0D) % 8;
        return COMPASS[index];
    }

    /** Horizontal distance in blocks, rounded. Returns -1 when the shop is in another world. */
    public static long distance(Location from, ShopRow to) {
        if (from.getWorld() == null || !from.getWorld().getName().equals(to.world())) {
            return -1L;
        }
        double dx = to.x() + 0.5D - from.getX();
        double dz = to.z() + 0.5D - from.getZ();
        return Math.round(Math.sqrt(dx * dx + dz * dz));
    }

    /**
     * Describes where a shop is, honouring {@code index.show-coordinates}. With coordinates
     * disabled nothing but bearing and distance leaks - useful on servers where exact positions
     * would invite griefing.
     */
    public static String describe(Location viewer, ShopRow shop, boolean showCoordinates) {
        if (viewer == null || viewer.getWorld() == null) {
            return showCoordinates
                    ? shop.world() + " " + shop.x() + ", " + shop.y() + ", " + shop.z()
                    : shop.world();
        }
        long distance = distance(viewer, shop);
        if (distance < 0) {
            return showCoordinates
                    ? shop.world() + " " + shop.x() + ", " + shop.y() + ", " + shop.z()
                    : "another world (" + shop.world() + ")";
        }
        String bearing = direction(viewer, shop);
        if (showCoordinates) {
            return shop.x() + ", " + shop.y() + ", " + shop.z() + " (" + bearing + ", " + distance + "m)";
        }
        return bearing + ", " + distance + "m";
    }

    public static String prettyMaterial(org.bukkit.Material material) {
        String[] parts = material.name().toLowerCase(Locale.ROOT).split("_");
        StringBuilder builder = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) {
                continue;
            }
            if (builder.length() > 0) {
                builder.append(' ');
            }
            builder.append(Character.toUpperCase(part.charAt(0))).append(part, 1, part.length());
        }
        return builder.toString();
    }
}
