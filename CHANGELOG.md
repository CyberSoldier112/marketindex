# Changelog

All notable changes to MarketIndex are documented here.
This project follows [Semantic Versioning](https://semver.org/).

## [1.0.0] — 2026-08-13

First release. MarketIndex turns the sign shops already on your server into a searchable index —
without owning a single shop itself.

### Added

**Sign-based indexing**
- Shop signs are recognised through configurable regexes (`sign-formats`) with named capture
  groups for `owner`, `amount`, `buyPrice`, `sellPrice` and `item`. Ships with working
  ChestShop and QuickShop layouts; both sides of a sign are checked.
- Stock is counted from the container the sign is attached to. Double chests count once, as a
  single combined inventory.
- Item names resolve through `item-matching.aliases` and vanilla names, normalising case, spaces,
  hyphens and a `minecraft:` prefix. Unresolvable names are logged once each instead of on every
  scan.
- Signs with a bundle size of `0`, a malformed price, or no price at all are rejected rather than
  indexed with nonsense values.

**Three scan triggers**
- Chunk load, throttled through an async queue with a configurable settle delay.
- Live refresh on `InventoryCloseEvent`, `BlockBreakEvent` and `SignChangeEvent`, so restocking a
  chest is reflected immediately.
- `/market scan <world>` for loaded chunks and `/market scan radius <blocks>` for a region around
  you, which force-loads chunks under a plugin ticket and releases them afterwards.
- Every path obeys `scan.max-chunks-per-tick`, so even a 5,000-shop district does not cost TPS.

**Search and prices**
- `/market search <item> [--sell|--buy] [--instock]` opens a chest menu sorted by unit price.
  Each entry shows seller, bundle price, unit price, stock and location. Left click reports the
  way there; right click pins a favorite, which persists and always sorts first.
- `/market price <item>` reports min / median / max unit price, seller count, total stock and the
  best standing buy order. The headline number is configurable (`median`, `min`, `average`) and
  defaults to the median so a single absurd listing cannot distort it.
- `/market top [days]` reports what players searched for and could not find — unmet demand.
- `/market mine` lists your own indexed shops and flags the ones that have run dry.

**Want-to-buy orders**
- `/market wtb`, `/market wtb add <item> <amount> <unitPrice> [days] [note]` and
  `/market wtb remove <id>`, with a per-player cap, a default and a maximum duration, and
  automatic expiry.
- Buyers are notified when a shop is indexed that sells their item at or below their offer.
  Each (order, shop) pair notifies at most once ever, plus a per-player cooldown.

**Record lifecycle**
- Empty shops become `OUT_OF_STOCK` instead of being deleted, so price history survives a
  restock, and they sort below shops that actually have stock.
- Broken signs become `GONE` and leave search results immediately.
- Records not re-verified within `index.stale-after-days` are tagged ❓ unverified and sorted
  last. `/market purge <days>` deletes them for good, together with orphaned favorites,
  notification records and old search logs.

**Privacy**
- `index.show-coordinates: false` reduces every result to a compass bearing and a distance. No
  coordinate reaches the player through any command or menu.

**Storage and performance**
- SQLite (`plugins/MarketIndex/marketindex.db`) with WAL journaling, a versioned schema and a
  forward migration path. Deleting the file is a clean restart.
- All SQL runs on one dedicated worker thread; the main server thread never performs disk IO.
- Scan results are batched and flushed every five seconds via
  `INSERT ... ON CONFLICT DO UPDATE`, so a sign can never be indexed twice.
- The full index is mirrored in memory and rebuilt after each flush, so searches answer from the
  main thread without touching the database.
- Anything still queued is flushed synchronously during `onDisable` — no writes are lost on
  shutdown or reload.

### Notes

- Paper 1.21 – 1.21.11, Java 21. Spigot is not supported.
- No dependency on Vault, any economy plugin, or any shop plugin. MarketIndex deliberately does
  not move money, hold items in escrow, or allow remote purchases — trading still happens at the
  shop.
- The SQLite driver is bundled inside the jar. MarketIndex never downloads anything, so it works
  on fully offline servers and adds no network wait to startup.
