package tr.marketindex.store;

import org.bukkit.Material;

import java.util.UUID;

/** A want-to-buy listing. */
public record BuyOrder(long id,
                       UUID buyerUuid,
                       String buyerName,
                       Material material,
                       int amount,
                       double unitPrice,
                       String note,
                       long createdAt,
                       long expiresAt) {

    public boolean expired(long now) {
        return expiresAt <= now;
    }

    public double total() {
        return unitPrice * amount;
    }
}
