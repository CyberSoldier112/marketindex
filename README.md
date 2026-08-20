# MarketIndex

**A search engine for the player shops your server already has.**

MarketIndex does not create shops, hold money, or take a cut. It quietly reads the shop signs
players have already placed, counts what is actually inside the chest behind them, and turns all
of it into something you can search:

```
/market search diamond
```

Because it only *reads* signs, it works on top of whatever shop plugin your server runs —
ChestShop, QuickShop, or your own custom format. You describe the sign layout with a regex in
`config.yml` and MarketIndex indexes it. There is **no dependency on Vault or any economy
plugin**, and no dependency on the shop plugin itself.

Buyers can also leave a **want-to-buy (WTB)** listing — "I'll pay 120 each for 32 diamonds" — so
sellers can see what the server is actually short on.

> MarketIndex is an information layer. Trading still happens the normal way: you walk to the shop
> and click the sign. Nothing is bought, sold, or escrowed by this plugin.

---

## Requirements

| | |
|---|---|
| Server | **Paper** 1.21 – 1.21.11 (Spigot is not supported) |
| Java | 21+ |
| Dependencies | none — the SQLite driver ships inside the jar, nothing is downloaded |

Paper-only because MarketIndex uses Paper's chunk-snapshot and async chunk APIs to scan without
stalling the main thread. No NMS or reflection is used, so a single jar covers the whole
1.21 – 1.21.11 range.

## Installation

1. Drop `MarketIndex-<version>.jar` into `plugins/`.
2. Start the server. MarketIndex creates `plugins/MarketIndex/config.yml` and
   `plugins/MarketIndex/marketindex.db`.
   *(The jar is self-contained — no internet access is needed at any point.)*
3. Open `config.yml` and make sure the `sign-formats` section matches the shop plugin you use —
   this is the one setting that genuinely must be correct. See
   [Teaching it your sign format](#teaching-it-your-sign-format).
4. Run `/market scan <world>` once to index the shops that already exist. From then on indexing
   happens by itself.

Nothing else is required. Shops are picked up as chunks load.

## How indexing works

A shop is indexed when three things line up:

1. **A sign matches a configured format.** Both sides of the sign are checked.
2. **A container is found.** MarketIndex looks at the block the sign is attached to, then the
   block below it, then outward up to `scan.container-search-radius` blocks.
3. **The item on the sign resolves to a real Minecraft item** (via `item-matching.aliases` or the
   vanilla name).

Stock is refreshed by three triggers:

| Trigger | When |
|---|---|
| Chunk load | A chunk loads → its signs are queued and scanned `scan.chunk-scan-delay-ticks` later |
| Live events | Someone closes the chest, breaks the sign or the container, or writes a new sign |
| Manual | `/market scan` |

A double chest counts as **one** shop with one combined stock — never doubled.

Empty shops are marked `OUT_OF_STOCK` rather than deleted, so their price history survives a
restock. Broken signs are marked `GONE` and vanish from search immediately; `/market purge`
deletes them for good.

Records that have not been re-verified for `index.stale-after-days` days are tagged
**❓ unverified** and sorted to the very bottom of results, so you can tell "cheap and confirmed"
from "cheap two weeks ago".

## Commands

Main command `/market`, aliases `/mi` and `/shopsearch`.

| Command | What it does | Permission |
|---|---|---|
| `/market search <item> [--sell\|--buy] [--instock]` | Opens a menu of shops trading the item, cheapest first | `marketindex.use` |
| `/market price <item>` | Min / median / max unit price, seller count, total stock, best buy order | `marketindex.use` |
| `/market top [days]` | Items people searched for and could **not** find — the demand report | `marketindex.use` |
| `/market wtb` | Browse active buy orders | `marketindex.use` |
| `/market wtb add <item> <amount> <unitPrice> [days] [note]` | Post a buy order | `marketindex.wtb` |
| `/market wtb remove <id>` | Cancel your own buy order | `marketindex.wtb` |
| `/market mine` | Your indexed shops and which ones have run dry | `marketindex.use` |
| `/market scan <world>` / `/market scan radius <blocks>` | Manual scan | `marketindex.admin` |
| `/market purge <days>` | Delete records not verified in N days | `marketindex.admin` |
| `/market reload` | Re-read `config.yml` | `marketindex.admin` |

**Search flags**

- `--sell` — only shops that **sell** the item to you.
- `--buy` — only shops that **buy** the item from you.
- `--instock` — hide empty shops entirely.

**In the search menu**

- **Left click** — prints where the shop is (direction, distance, and coordinates if enabled).
- **Right click** — pin the shop as a favorite. Favorites always appear first, and persist
  across restarts.

**`/market scan` in detail**

- `/market scan <world>` queues every **currently loaded** chunk of that world. It deliberately
  does not force-load every region file — that would be far more disruptive than useful on a
  large map.
- `/market scan radius <blocks>` queues every chunk within that many blocks of you, **loading
  them if needed** (with a plugin chunk ticket that is released right after). This is the one to
  use on a shopping district that nobody is standing in.

Both feed the same throttled queue, so a scan never processes more than
`scan.max-chunks-per-tick` chunks per tick.

## Permissions

| Node | Default | Grants |
|---|---|---|
| `marketindex.use` | everyone | Search, prices, demand report, browsing buy orders |
| `marketindex.wtb` | everyone | Creating and cancelling buy orders |
| `marketindex.admin` | operators | `scan`, `purge`, `reload`, and cancelling anyone's buy order |

## Configuration

Everything below lives in `plugins/MarketIndex/config.yml`. `/market reload` applies all of it
except `database.file`, which needs a restart.

### `scan` — when and how much to scan

```yaml
scan:
  on-chunk-load: true
  chunk-scan-delay-ticks: 40
  max-chunks-per-tick: 4
  container-search-radius: 1
  worlds-blacklist: [ "world_nether_backup" ]
```

- **`on-chunk-load`** — index chunks automatically as they load. Turning this off leaves you with
  only `/market scan`.
- **`chunk-scan-delay-ticks`** — how long to wait after a chunk loads before scanning it. The
  delay keeps the scan off the same tick as the chunk load itself.
- **`max-chunks-per-tick`** — the TPS safety valve. Raise it for faster scans, lower it if a
  manual scan of a huge shopping district is noticeable. `4` is comfortable on most hardware.
- **`container-search-radius`** — how far from a sign to look for its chest, in blocks. `1` covers
  the normal layouts (sign on the chest, sign above the chest). Raising it costs scan time.
- **`worlds-blacklist`** — worlds never indexed. Case-insensitive.

### `sign-formats` — the important one

Each entry is one sign layout, described with a Java regex per line (`line0`–`line3`). A sign is
accepted when **every configured line of at least one format matches**. A line you leave out
matches anything.

Named groups are how MarketIndex extracts meaning:

| Group | Meaning | Required? |
|---|---|---|
| `item` | Item name or alias | **yes** |
| `amount` | Bundle size (how many the price is for) | no — defaults to 1 |
| `sellPrice` | What a player pays to **buy from** the shop | at least one price |
| `buyPrice` | What the shop pays to **buy from** a player | at least one price |
| `owner` | Shop owner's name | no |

```yaml
sign-formats:
  chestshop:
    line0: "^(?<owner>[A-Za-z0-9_]{3,16})$"
    line1: "^(?<amount>\\d+)$"
    line2: "^(?:B (?<buyPrice>[0-9.]+))?\\s*:?\\s*(?:(?<sellPrice>[0-9.]+) S)?$"
    line3: "^(?<item>.+)$"
```

This handles all the usual ChestShop price lines — `B 10:5 S`, just `B 10`, and just `5 S`.

A sign is **rejected** (never indexed, no error to the player) when the bundle amount is `0`, a
price is malformed, no price is present at all, or the item name cannot be resolved. Unresolvable
item names are logged to console **once each**, so a typo is easy to spot without spamming the
log.

> Regexes live in YAML, so backslashes must be doubled: write `\\d`, not `\d`.

### `item-matching`

```yaml
item-matching:
  aliases:
    dia: DIAMOND
    ec: ENDER_CHEST
  ignore-nbt: true
```

- **`aliases`** — maps whatever players write on signs to a real material. Lookups are
  case-insensitive; spaces, hyphens and a `minecraft:` prefix are normalised away, so
  `Ender Chest`, `ENDER-CHEST` and `minecraft:ender_chest` all already work without an alias.
- **`ignore-nbt`** — `true` counts every stack of the right material. Set it to `false` to skip
  stacks that have a custom name, enchantments or custom model data — useful on servers where
  custom items share a base material with plain ones.

### `index` — search behaviour

```yaml
index:
  stale-after-days: 7
  results-per-page: 45
  max-distance-blocks: -1
  show-coordinates: true
  price-metric: median
```

- **`stale-after-days`** — after this long without re-verification a record is tagged
  ❓ unverified and sorted last. It is not deleted; that is `/market purge`.
- **`results-per-page`** — rounded down to whole rows, max 45 (the bottom row is navigation).
- **`max-distance-blocks`** — `-1` searches the whole server. Set a positive number to only show
  shops within that many blocks, which suits servers with several separate markets.
- **`show-coordinates`** — set to `false` and search results reveal only a compass bearing and a
  distance. No coordinate ever reaches the player. Good for servers where "find the shop" is part
  of the game, or where base locations are sensitive.
- **`price-metric`** — which number `/market price` leads with: `median`, `min`, or `average`.
  **Median is the default on purpose**: one troll listing a diamond for a million ruins an
  average and barely moves a median.

### `wtb` — buy orders

```yaml
wtb:
  max-active-per-player: 3
  default-duration-days: 7
  max-duration-days: 30
  notify-on-match: true
  notify-cooldown-minutes: 30
```

- **`max-active-per-player`** — how many buy orders one player may have open. Expired orders do
  not count.
- **`default-duration-days` / `max-duration-days`** — the duration used when the player omits it,
  and the ceiling they cannot exceed. Expired orders drop out of listings automatically.
- **`notify-on-match`** — message a buyer when a shop is indexed that sells their item at or below
  the price they offered.
- **`notify-cooldown-minutes`** — minimum gap between notifications to the same player. Each
  (order, shop) pair also notifies **at most once ever**, so re-scanning the same shop is silent.

### `database`

```yaml
database:
  file: "marketindex.db"
  write-batch-size: 200
  vacuum-on-startup: false
```

- **`file`** — SQLite file inside `plugins/MarketIndex/`. **Changing it requires a restart.**
- **`write-batch-size`** — rows per transaction when flushing scan results. Larger batches are
  faster; smaller batches commit more often.
- **`vacuum-on-startup`** — compact the database on boot. Reclaims space after a big `purge`, but
  adds startup time. Leave it off unless you just purged a lot.

### `messages`

```yaml
messages:
  prefix: "&8[&bMarket&8] &r"
```

The chat prefix, in legacy `&` colour codes.

## Performance notes

- **Searches never touch the disk.** The whole index is mirrored in memory and rebuilt after each
  write, so `/market search` answers from the main thread in microseconds.
- **All SQL runs on a dedicated worker thread.** The main thread never blocks on IO.
- **Scan results are batched**, drained into SQLite every 5 seconds rather than row by row.
- **Nothing is lost on shutdown.** Whatever is still queued is written synchronously during
  `onDisable`.
- Deleting `marketindex.db` is a safe way to start over — the schema is recreated on next boot and
  the shops re-index themselves as chunks load.

## Troubleshooting

**My shops aren't showing up.**
Almost always `sign-formats`. Check the console for `unknown item` warnings, confirm your regexes
match your sign layout line for line, then run `/market scan radius 128` while standing in the
market.

**A shop shows the wrong stock.**
Stock refreshes when the chest is closed or the chunk reloads. `/market scan radius 64` forces it.

**A shop I deleted is still listed.**
Breaking the sign marks it `GONE` and it disappears from search at once. If the sign was removed
while the chunk was unloaded, the record survives until a scan notices — or until
`/market purge <days>`.

**Everything is tagged ❓ unverified.**
Those chunks have not been loaded recently. Either raise `index.stale-after-days` or run a scan.

## Notes for developers

- Package root `tr.marketindex`; `scan/` reads the world, `store/` owns SQLite, `index/` is the
  read cache, `ui/` the menus, `cmd/` the commands, `config/` the settings model.
- Sign parsing is split in two on purpose: `SignParser.parseRaw` is a pure function over strings
  and regexes with no Bukkit types, so the price and bundle arithmetic is covered by ordinary
  JUnit tests (`./gradlew test`). Only material resolution needs a server.
- The SQLite driver is bundled into the jar by the `jar` task in `build.gradle` (plain Gradle, no
  shadow plugin — sqlite-jdbc has no transitive dependencies). It is deliberately *not* pulled
  through Paper's `libraries:` loader: that resolves from Maven Central while the server boots, so
  an offline or throttled host would stall startup. `org.sqlite` is only touched through
  `SQLiteDataSource`, so nothing is registered globally with `DriverManager`.

## License / credits

Author: **XenbleDev**
