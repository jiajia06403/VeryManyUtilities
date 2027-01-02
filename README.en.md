# VeryManyUtilities · Super Many Useful Devices

English | [简体中文](README.md)

A Rebar addon that recreates parts of the classic mod **Extra Utilities (ExU)** and adds more useful items.

**Requirements**: Minecraft / Paper **26.3**, Java **25**, [Rebar](https://github.com/pylonmc/rebar) **0.48.0-26.3**.

> 0.1.0 used the legacy key namespace `verymanyutilites`; from 0.1.1 it is `verymanyutilities`. Blocks, items, entities, and research progress from old saves are migrated automatically when loaded / opened / joined.

## Items

### Building

- **Angel Block**: Can be placed in mid-air (default max reach 5 blocks, 3 blocks while sneaking); left-click breaks it instantly and puts it straight into your inventory.
  - Recipe: Gold Ingot ×1 + Feather ×2 + Obsidian ×1

### Farming

- **Snad** (Sand): Supports Sugar Cane, Cactus, Bamboo and Kelp like vanilla sand; each random tick advances the crop above by extra growth steps: Sugar Cane / Cactus / Kelp can exceed the vanilla 3-block height limit (default max 6 blocks), while Bamboo grows faster under vanilla rules (still naturally capped at 12–16 blocks). Sampled by the world's `randomTickSpeed`, so it does nothing when that is 0; tune growth steps, extra height and the per-tick cap in `snad.yml`.
  - Recipe: Sand ×2 → Snad ×1 (shapeless)
- **Red Snad** (Red Sand): Same mechanics and effects as Snad; only the appearance and crafting material differ.
  - Recipe: Red Sand ×2 → Red Snad ×1 (shapeless)
- **Soul Snad** (Soul Sand): Keeps Soul Sand's entity slowdown and planting behavior, and only speeds up Nether Wart above it (under vanilla Nether Wart rules, max 3 blocks; `extra-height` does not apply).
  - Recipe: Soul Sand ×2 → Soul Snad ×1 (shapeless)

### Environment Control

- **Sound Muffler**: Reduces block / entity volume to 1% within a ±8-block cube (17×17×17) around the sound, matching ExU2's range; below the mute threshold, so a single muffler silences normal sounds. Multiple mufflers stack multiplicatively. Does not affect music, jukeboxes, or UI sounds. Emits a few black smoke particles while active.
  - Recipe: White Wool ×8 + Note Block ×1
- **Rain Muffler (No Rain)**: Silences rain sound and rain particles within a 64-block radius only. Client-side only; does not change world weather.
  - Recipe: White Wool ×8 + Water Bucket ×1

### Compressed Blocks

- **Compressed Blocks**: The 5 ExU2 compressed block types (Cobblestone / Dirt / Gravel / Sand / Netherrack × compression levels 1–8, 40 in total, placeable). Listed in a dedicated "Compressed Blocks" category page in the guide.
- With the resource pack, the appearance darkens monotonically with the compression level (the original ExU2 1.10.2 `SpriteCompressed` algorithm: radially darker towards the centre, with the border darkened twice as hard).
- 9 items of one tier craft 1 of the next tier; 1 higher-tier item can be split back into 9 lower-tier items.

### Logistics

- **Trash Can**: Accepts items from item pipes or adjacent item-transport blocks on all six faces and destroys them immediately. Right-click with an item in hand to destroy a full stack.
  - Recipe: Iron Ingot ×8 + Hopper ×1
- **Trash Can (Fluid)**: Fluid input on all six faces; destroys any fluid flowing in once connected to a logistics network.
  - Recipe: Iron Ingot ×8 + Water Bucket ×1
- **Trash Can (Energy)**: Accepts power on all six faces; absorbs and destroys excess network power (priority as a consumer).
  - Recipe: Iron Ingot ×8 + Block of Redstone ×1
- Appearance: a 3D barrel model (inset body + protruding lid); the items / fluids / energy variants are told apart by lid colour. The physical carrier is a barrier block. Players with custom block textures enabled see the textured pack model; everyone else sees vanilla-material fallback display entities (barrel body + variant-coloured lid). The two appearances are toggled per player and never overlap (item appearance is unaffected and still shows the iron block / cyan concrete / redstone block models).

### Defense

- **Spikes**: The 6 ExU types (Wood / Stone / Iron / Gold / Diamond / Creative). Can be placed on floors, walls, and ceilings; the tip always faces the clicked face.
- Appearance: placed spikes are shown to players with custom block textures enabled by the pack's stepped-pyramid model (matching the item icon, oriented via the `apex` property); everyone else sees vanilla-material fallback display entities (base plate + 8 shrinking cone layers, matching the pack model's shape). The two appearances are toggled per player and never overlap. The physical block is a barrier and can be mined and collected normally in survival.
  - Traits: Wood spikes only reduce health to 1 and never kill; Stone / Iron spikes clear XP on kill; Gold spikes do not clear XP; Diamond spikes drop player-kill-only loot; Creative spikes kill instantly with no drops and cannot be broken in Survival.
  - Recipe (3 swords + 3 materials + 1 block → 4 spikes):
    | Type | Sword | Material | Base Block |
    |---|---|---|---|
    | Wood | Wooden Sword | Any Planks | Any Log |
    | Stone | Stone Sword | Cobblestone | Compressed Cobblestone |
    | Iron | Iron Sword | Iron Ingot | Block of Iron |
    | Gold | Golden Sword | Gold Ingot | Block of Gold |
    | Diamond | Diamond Sword | Diamond | Block of Diamond |
    | Creative | — | — | No recipe |
- **Magnum Torch**: Prevents natural mob spawning centered on itself within a horizontal radius of 64 blocks and a vertical radius of 32 blocks, regardless of light level. Only blocks natural spawning; does not affect spawners, spawn eggs, raids, or Cursed Earth. Can only be placed on top of a block.
  - Appearance: placed torches use the pack's full-block-height torch model (uniform 4 px width, glowing head, no base pedestal, matching the original ExU render) for players with custom block textures enabled; everyone else sees an upscaled vanilla-torch fallback display entity (4px-wide shaft, 1 block tall). The two appearances are toggled per player and never overlap. The physical block is a barrier and can be mined and collected normally in survival.
  - Recipe: Potion of Regeneration ×1 + Diamond ×1 + Potion of Healing ×1 + Gold Ingot ×4 + Any Log ×2 → ×1

### Cursed Earth

- In darkness, ignores light level and Magnum Torch no-spawn zones, spawning mobs rapidly above the block according to the current dimension / biome spawn settings.
- In darkness, spreads to nearby dirt using vanilla random ticks (affected by `randomTickSpeed`); cannot be pushed by pistons.
- When lit, stops spawning, damages mobs above it and may set them on fire; after a while it reverts to plain dirt.
- No crafting recipe for now.
- **Drop of Evil**: dropped by wither skeletons when killed by a player at a base 10% chance (+10% per Looting level); no crafting recipe.
  - Right-click dirt / grass blocks to randomly corrupt dirt / grass blocks within a default ±1 horizontal, ±2 vertical box (only open-above blocks, up to 64 blocks) into Cursed Earth; sneak + right-click corrupts only the clicked block. Consumes 1 on success; Creative does not consume.
  - Does not implement the original "Re-formation spawner" feature. Tunable in `drop_of_evil.yml` (drop chance, corruption range and conditions).

### Castle Door

- A Castle Door Frame combined with any full block crafts into a "<Block Name> Castle Door"; placing the door alone in the crafting grid splits out the inner block and returns the frame. Supports Shift for batch fill / split (returning old blocks one by one).
- After right-clicking empty-handed or triggering with redstone, connected castle doors disappear in sequence and reappear about 4 seconds later (recreating the Twilight Forest Castle Door).
- Appearance (requires the resource pack): the empty frame shows an iron block with a red concentric-square badge in the centre; placed frames and filled variants alike overlay the red concentric badge on top of the carrier block; while active (including chain activation of neighbours) the badge turns lime green (Twilight Forest vanishing-block style), and nothing is rendered while fully vanished. Filled door items keep the original block icon — vanilla item definitions cannot cleanly layer a custom overlay, so no overlay is applied there.
- Recipe: Iron Ingot ×8 in a ring → Castle Door Frame.

### Division Sigil & Unstable Ingot

- **Division Sigil (three states: Inactive / Activated / Pseudo-Inverse)**
  - Not craftable: Dungeon / Stronghold / Trial Chamber chests drop an inactive sigil with an 8% chance; the Wither drops one with a 5% chance on death. Sigils obtained from the guide or `/rebar give` start activated with full uses (256).
  - **Activation**: Kill a mob at midnight (around world time 18:00) on a Dirt Altar (Enchanting Table + 8 Redstone Dust around it + outer ring of Dirt + open sky + light level ≤ 7). Lightning strikes, nearby ground may turn into Cursed Earth, and all inactive sigils in your inventory become activated (256 uses). Shift+right-click an Enchanting Table while holding an inactive sigil to view each requirement in chat (time and current time, redstone ring, dirt altar, darkness, open sky seeing the moon).
  - **Pseudo-Inverse Ritual** (End-type dimensions only): Lay a 9×9 spiral (40 Redstone Dust + 40 Tripwire) centered on a Beacon, and place a chest 5 blocks away from the beacon on each of the four cardinal sides:
    - North chest, 12 kinds: Stone / Glass / Charcoal / Gold Ingot / Iron Ingot / Cooked Porkchop / Steak / Terracotta / Cooked Chicken / Green Dye / Baked Potato / Cooked Cod
    - East chest: 12 potions with different effects
    - South chest, 12 kinds: Dirt / Grass Block / Sand / Gravel / Clay + Coal / Iron / Gold / Redstone / Diamond / Emerald / Lapis Lazuli Ore
    - West chest: 12 different music discs
  - Shift+right-click a Beacon while holding an activated sigil to view the ritual requirements in chat: dimension (Overworld shows `Too much natural earth`, Nether `Too hot`, other dimensions `Too otherworldly`), difficulty (Peaceful prevents starting), 9×9 spiral redstone / tripwire counts, and progress for the four chests. When unmet, lists the exact missing items in the North / South chests, how many distinct potion effects are still missing in the East chest (including effects already counted), how many discs are still missing in the West chest and which of the classic 12 have not been placed. When all ready, shows `Everything is prepared.` Once the structure is complete, sacrifice an Iron Golem in the ritual area to start it. After killing the 100 spawned mobs, the first activated sigil in your inventory turns into a Pseudo-Inverse Sigil (infinite durability). Dying or leaving the End midway fails the ritual.
- **Unstable Ingot / Nugget / Mobius Ingot**
  - Unstable Ingot (`Iron Ingot / Sigil / Diamond` vertically): the ingot cut out by an activated sigil explodes 10 seconds after being obtained unless used in crafting (without breaking blocks); using it to craft a tool within 10 seconds is safe. Guide grants, 9-nugget crafting and the registry template all produce the stable normal ingot (stackable to 64, never explodes).
  - Unstable Nugget (Gold Nugget in place of the Iron Ingot): safe, stackable to 64; 9 nuggets craft 1 stable normal Unstable Ingot.
  - Mobius Ingot: crafted with a Pseudo-Inverse Sigil using the same recipe; stable and stackable.
- **Unstable Tools (6 items, infinite durability, stable once crafted)**
  | Tool | Materials | Effect |
  |---|---|---|
  | Axe of Healing | 3 Ingots + 2 Obsidian | Slowly restores hunger while held; deals 1.5× damage to undead and backfires half onto the wielder; heals zombie villagers; deals no damage to non-undead (except cats) and restores their health |
  | Pickaxe of Destruction | 3 Ingots + 2 Obsidian | Instantly mines stone-type blocks; roughly hand-speed for others; mining drops nothing |
  | Shovel of Erosion | 1 Ingot + 2 Obsidian | Instantly mines soft blocks and also removes sand / gravel above them; no drops |
  | Hoe of Reversion | 2 Ingots + 2 Obsidian | Right-click: Farmland→Dirt / Dirt→Grass Block / Cobblestone→Stone / Ripe crops→Unripe |
  | Sword of the Heavens | 2 Ingots + 1 Obsidian | 8 magic damage (ignores armor); attacking costs no durability |
  | Kikoku | 2 Mobius Ingots + 1 Obsidian | Each hit deals 7 physical + 4 armor-piercing (ignores armor) + 2 divine damage (works like void damage: ignores resistance and can hurt creative players) |
  - **Mobius variants (separate items)**: replacing every Unstable Ingot in the recipes above with Mobius Ingots yields the corresponding Mobius variant item (listed alongside the normal tools in the guide):
    - Mobius Axe of Healing / Mobius Pickaxe of Destruction / Mobius Shovel of Erosion: carry Efficiency X; the pickaxe / shovel mine at diamond speed and no longer destroy drops (blocks drop normally); all other effects match the normal version
    - Mobius Hoe of Reversion: no extra enchantment, same right-click behaviour
    - The Sword of the Heavens recipe yields a Kikoku instead
- **Bedrock / Bedrockium**
  - **Bedrock**: dropped after mining vanilla bedrock with a Pickaxe of Destruction (either the Unstable or Mobius variant) for about 9.4 seconds (same as an unenchanted diamond pickaxe on obsidian); cannot be placed.
  - **Bedrockium Ingot**: Bedrock ×1 → Bedrockium Ingot ×4; Triple Compressed Cobblestone ×4 (corners) + Quadruple Compressed Cobblestone ×4 (edges) + Block of Diamond ×1 → Bedrockium Ingot ×1; Block of Bedrockium ×1 → Bedrockium Ingot ×9.
  - **Block of Bedrockium**: crafted from 9 Bedrockium Ingots, placeable, splits back into 9 ingots; uses the vanilla Netherite Block as physical carrier (shows its own texture with the resource pack).
  - **Weight**: carrying Bedrock, Bedrockium Ingots or Blocks of Bedrockium anywhere in your inventory (including armor / offhand) keeps Slowness IV active (refreshed every second, fading soon after removal) and has a 5% chance per second to play an eerie cave noise; tune the effect level, duration, noise chance and bedrock-breaking time in `bedrockium.yml`.

### Redstone

The BUD / Advanced BUD / Redstone Clock / TPS Meter / Scanner all use the vanilla Target Block as their physical carrier (they look like targets). BUD / Advanced BUD / Redstone Clock emit strength-15 pulses; the TPS Meter outputs a 0–15 signal based on TPS.

- **Block Update Detector**: Immediately outputs a strength-15 redstone pulse when an adjacent block changes (default 1 game tick; further changes during the pulse refresh its duration). After the pulse it cools down for 3 game ticks; changes during cooldown fire the moment cooldown ends (all in game ticks, 20 game ticks = 1 second). Event-driven; detects crop growth, bone meal, signs, and extended change sources such as furnaces / brewing stands / composters / farmland / cauldrons. Adjacent Block Update Detectors ignore each other.
  - Recipe: Stone ×4 + Redstone Dust ×1 + Sticky Piston ×1 + Redstone Torch ×1 (`SRS / SPS / STS`)
- **Block Update Detector (Advanced)**: Event-driven immediate response, plus polls the state and block data of the six adjacent blocks every tick (container items, furnace progress, jukebox, lectern, chiseled bookshelf, sign text, banner patterns, beacon effects, beehive, hopper, spawner, mob heads, and Rebar containers' virtual inventories and logistic slots, etc.). The first poll only establishes a baseline. When an adjacent block is a Rebar fluid container (tank / fluid buffer), the detector also fires one extra pulse the moment the fluid becomes full. Pulse and cooldown mechanics match the normal BUD.
  - Recipe: Block of Redstone ×4 + Stone ×4 + Block Update Detector ×1 (`SBS / BDB / SBS`)
- **Redstone Clock**: A faithful port of the ExU `BlockTimer` state machine: outputs its first 1-game-tick pulse 19 game ticks after placement, then every 20 game ticks (1 second). Pauses while redstone power is applied to a side; restarts 20 ticks after the signal disappears. Multiple redstone clocks sharing a redstone line interfere with each other and speed up (same as vanilla). Interaction follows Utilitarian's redstone clock: right-click empty-handed to adjust frequency (+1, sneak +10, wraps to the minimum above the max of 100; default 5, configurable), left-click to view the current frequency, with action bar feedback. Frequency changes take effect immediately and persist.
  - Recipe: Stone ×4 + Redstone Torch ×1 + Redstone Dust ×2 (`RSR / STS / RSR`)
- **TPS Meter**: Ported from Utilitarian's TPS Meter. Every 100 game ticks (5 seconds), computes TPS from Paper's rolling average of the last 100 ticks and emits `floor(15 * TPS / 20)` strength on all six faces (15 at 20 TPS, 0 at 0 TPS). Paper API does not expose per-dimension tick times, so the server-wide rolling window is used (same sample length and refresh interval as the original).
  - Recipe: Comparator ×4 + Obsidian ×1 (` C  / CVC /  C `)
- **Scanner**: When the block adjacent to its front face (the red "face") matches the configured target block, it emits a strength-15 redstone signal on **all six faces**; otherwise it outputs nothing. The front face places like a vanilla observer: it points along the player's look direction when placed (away from the player, toward the scanned block), and the back face (the redstone dot) faces the player. With the resource pack, the whole block model rotates with the exposed `facing` property (without the pack the vanilla Target Block shows).
  - Sneak + right-click the front face holding a block item: set that block as the target (not consumed or placed); sneak + empty-hand right-click the front face: clear the target; empty-hand right-click (not sneaking): show the current target on the action bar.
  - Recipe: Dropper ×1 + Redstone Dust ×1 + Spider Eye ×1 (shapeless)

### Tools

- **Golden Lasso**: Right-click a passive animal or villager to capture it in the lasso; right-click a block while holding a loaded lasso to release it on the outside of the clicked face. Renameable in an anvil; an unnamed lasso placed alone in a crafting table gets a random name (per client language, 24 Chinese / 24 English names); once named it cannot be randomized again. Releasing in Creative returns an empty lasso; in other modes the lasso empties in place.
  - Recipe: Gold Nugget ×4 + String ×4 + Ender Pearl ×1 (`GSG / SPS / GSG`)
- **Cursed Lasso**: Right-click a hostile mob to capture it (its current health must be ≤ `clamp(maxHealth / 4, 4, 10)`; bosses and already-released mobs cannot be captured; Creative ignores these limits). Right-click a block while loaded to release; cannot release in Peaceful difficulty; releasing in Creative returns an empty lasso, otherwise the lasso empties in place.
  - Souls: killing a hostile mob (non-boss) stores its soul in the first empty Cursed Lasso in the hotbar; a soul lasso cannot release a mob and can only be cleared by sneak + right-click.
  - Recipes: empty Golden Lasso + Wither Skeleton Skull / Drop of Evil (shapeless, two recipes)
- **Glass Cutter**: Breaking glass, stained glass, tinted glass, glass panes and similar glass blocks drops them directly (no Silk Touch needed); cutting is free — the cutter is not consumed, but each cut costs 1 durability (250 total; breaks when depleted).
  - Recipe: Iron Ingot ×3 + Stick ×1 (`  i /  si / i  `)
- **Trowel**: A shovel with built-in Silk Touch: breaking `#minecraft:mineable/shovel` blocks (grass, dirt, sand, gravel, clay, snow, etc.) drops the block itself; mining speed 4 on those blocks, like bare hands on others; 250 durability, repairable with iron ingots in an anvil, and enchantable as usual.
  - Recipe: Iron Ingot ×1 + Stone Button ×1 + Stick ×1 (`  I /  B / S  `)

### Trading

- **Trading Post**: Recreates the ExU Trading Post. Right-click to open a GUI that aggregates the buy / sell offers of all vanilla tradeable villagers within a 16-block radius (adult, with a profession, not a nitwit), 45 entries per page with pagination.
  - Each entry shows the villager and profession level, the cost (including discounts), remaining / max uses, and the current item info. Left-click to trade directly without walking up to the villager (trading from more than 8 blocks away reports too far); Shift+left-click to repeat the trade until materials run out, the trade sells out, or the offer changes, with the trade count shown on the action bar; right-click to show only items matching what the entry currently displays (result item or first required material, depending on the "Entry icon" button), and a button with that filtered item appears on the bottom row to clear it. Sold-out entries have their name and info text shown in red.
  - Trades settle by vanilla rules: reputation and Hero of the Village discounts, demand price increases, use consumption, villager XP and level-ups (including health regeneration and XP orbs on level-up), sounds / particles, the `TRADED_WITH_VILLAGER` statistic, and firing `PlayerTradeEvent` for other plugins.
  - Bottom-row buttons: **Sort** (default: item type → price → stock (remaining uses) → villager distance; can switch to Price first / Stock first / Distance first / Villager level first (higher level, then more experience)), **Filter** (All / Hide sold out / Sold out only), **Refresh** (rescan villagers and stock), **Icon toggle** (show the result item or the first required material; when showing required material the result is listed in the lore), plus paging and an overview.
  - The order is fixed when the GUI is opened or when you manually change sorting / refresh; trading only updates prices, uses, and levels in place without reordering. New trades unlocked by leveling up are appended to the end. Trades that become unavailable after opening (villager died, changed profession, left the range, or offer replaced) are not removed or reordered: they stay in place as barrier placeholders showing the original trade item, and clicking reports unavailable; they become usable again automatically if the villager returns.
  - Open GUIs stay up to date: villager death, profession or trade changes, restocking, conversion (zapped into a witch / cured), and any player trading with a villager trigger a merged refresh on the next tick; price changes from reputation, demand, and Hero of the Village expiry sync periodically every `refresh-interval-ticks` (default 10 ticks); the GUI is not redrawn when nothing materially changed.
  - Performance: within the same tick, the villager scan and offer snapshot for a Trading Post are shared by all viewers; reputation and hero discounts are computed once per villager; trades locate the villager directly by UUID; scanning is bounded by `radius` and `max-villagers`.
  - Each player has an independent GUI session (sort / filter / page state are isolated); the GUI closes automatically when the block is broken or unloaded.
  - Recipe: Oak Planks ×6 + Block of Emerald ×1 + Jukebox ×1 + Birch Planks ×1 (`OEO / OJO / BOO`)

### Trader Carpets

- **Trader Carpet / Trapped Trader Carpet**: Ported from Utilitarian's No Soliciting module, 16 dye colors × normal / trapped = 32 placeable carpets using matching vanilla wool carpets as their appearance, with a central top badge (an emerald coin for normal carpets, a red badge with a pale crossed mark for trapped ones; visible on placed carpets). Wandering traders (and their trader llamas) spawning within the configured 6-chunk radius (96 blocks) are teleported onto the nearest trader carpet; trapped carpets kill them instantly. Only newly spawned traders are affected; existing / disk-loaded traders are not redirected.
  - Recipe: Matching vanilla carpet ×1 + any small flower ×1 → matching Trader Carpet (shapeless); Trader Carpet ×1 + Tripwire Hook ×1 → matching Trapped Trader Carpet (shapeless).
  - Tune search radius and trapped-kill behavior in `trader_carpet.yml`, or toggle the normal / trapped groups in `enabled.yml`.

## Research Categories

| Category | Unlocks |
|---|---|
| Building (building) | Angel Block |
| Farming (farming) | Snad, Red Snad, Soul Snad |
| Environment Control (environment) | Sound Muffler, Rain Muffler (No Rain) |
| Compressed Blocks (compressed) | All 40 compressed blocks |
| Logistics (logistics) | Trash Can, Trash Can (Fluids), Trash Can (Energy) |
| Defense (defense) | 6 Spike types, Magnum Torch |
| Cursed Earth (cursed) | Cursed Earth, Drop of Evil |
| Castle Door (castle) | Castle Door Frame |
| Division Sigil & Unstable Ingot (unstable) | Division Sigil, Unstable Ingot / Nugget / Mobius Ingot, the 5 tools, 4 Mobius tool variants and Kikoku |
| Bedrock & Bedrockium (bedrockium) | Bedrock, Bedrockium Ingot, Block of Bedrockium |
| Redstone (redstone) | Block Update Detector, Block Update Detector (Advanced), Redstone Clock, TPS Meter, Scanner |
| Tools (tools) | Golden Lasso, Cursed Lasso, Glass Cutter, Trowel |
| Trading (trading) | Trading Post |
| Trader Carpets (trader_carpets) | All 32 trader carpets (16 colors × normal / trapped) |

## Differences from ExU / Unimplemented Content

- Not implemented: paint brushes, generators, pipes; items that heavily rely on client-side implementation; Sonar Goggles, Glowing Glass / pure-color light screens, Building Wand, Ethereal Glass.
- The Watering Can is implemented by Pylon and is not included in this addon.
- Division Sigil simplifications: at most 24 ritual mobs alive at once, spawned in batches; tool recipes require every metal slot to hold the same ingot type (all Unstable Ingots for the normal version, all Mobius Ingots for the upgraded version; mixing is not handled).
- Redstone devices: BUD / Advanced BUD / Redstone Clock / TPS Meter / Scanner all use the vanilla Target Block as their base; the Scanner is changed as requested to "detect the configured block at the front → output redstone on all six faces" (the original emits to the front) and its placement follows the vanilla Observer (detecting face along the look direction).
- The Drop of Evil does not implement the original "Re-formation spawner" feature.

## Configuration

Config files are located in `plugins/Rebar/settings/verymanyutilities/`. Restart or reload the server after editing.

`enabled.yml` is the central item toggle file: it lists items by their Rebar registry key (compressed blocks are grouped by material, trader carpets by normal / trapped variant). Setting an entry to `false` skips registering that item along with its block, recipes, research unlock, and guide entry on startup; recipes depending on a disabled item are skipped as well. Missing entries default to enabled and are added automatically.

| File | Main options |
|---|---|
| `enabled.yml` | 53 switches (covering all 118 items; compressed blocks grouped by material, trader carpets by normal / trapped variant; all `true` by default) |
| `angel_block.yml` | `reach` (default 5.0), `sneak-reach` (3.0) |
| `sound_muffler.yml` | `radius` (8.0), `shape` (`cube`, or `sphere`), `reduction` (0.99), `falloff` (`none`, or `linear`) |
| `rain_muffler.yml` | `radius` (64.0) |
| `snad.yml` | Shared by all three Snad variants: extra growth steps per random tick `growth-ticks` (5, 0–20), extra height `extra-height` (3, 0–16; Snad / Red Snad can reach 3 + extra-height blocks, Bamboo and Nether Wart are unaffected), per-tick success cap `max-growth-per-tick` (0 = unlimited) |
| `spikes.yml` | `damage` per type |
| `cursed_earth.yml` | Light threshold, decay time and damage, fire / spread chance, per-biome spawn toggles, fallback mob list |
| `magnum_torch.yml` | `horizontal-radius` (64.0), `vertical-radius` (32.0), `shape` (ellipsoid) |
| `unstable.yml` | Explosion countdown, explosion power, sigil drop rates, use count, ritual thresholds, etc. |
| `bedrockium.yml` | Inventory weight: Slowness level `slowness-amplifier` (3 = Slowness IV), duration `slowness-duration-ticks` (40), noise chance `noise-chance` (0.05), volume / pitch `noise-volume` (0.8) / `noise-pitch` (0.8); Pickaxe of Destruction bedrock mining time `bedrock-break-ticks` (188, about 9.4 seconds) |
| `bud.yml` | `pulse-ticks` (1 game tick), `cooldown-ticks` (3 game ticks) for the normal / advanced Block Update Detector |
| `redstone_clock.yml` | Minimum adjustable frequency `min-rate` (5, clamped to 2–100) |
| `trading_post.yml` | Trading Post search radius `radius` (16.0, clamped to 1–64), maximum aggregated villagers `max-villagers` (32, clamped to 1–512), GUI auto-sync interval `refresh-interval-ticks` (10, clamped to 1–200) |
| `trader_carpet.yml` | Trader carpet search radius `chunk-range` (6 chunks = 96 blocks, clamped to 1–64), whether trapped carpets kill traders `kill-on-trapped` (true) |
| `drop_of_evil.yml` | Wither skeleton drop chance `drop-chance` (0.1), per-Looting bonus `looting-bonus` (0.1), player-kill-only drops `require-player-kill` (true), corruption range `convert-radius` (1) / `convert-vertical-up` (2) / `convert-vertical-down` (2), open-above requirement `require-open-above` (true) |
| `cursed_lasso.yml` | Capture health threshold `capture-max-health` (-1 = `clamp(maxHealth/4, 4, 10)` formula), soul capture on kill `soul-capture` (true) |

## Building & Local Testing

```bash
./gradlew build        # Output: build/libs/VeryManyUtilities-<version>.jar
./gradlew runServer    # Local test server (create run/eula.txt with eula=true first)
```

## Optional Resource Pack

By default the plugin uses the vanilla carrier block / item textures; with the companion resource pack installed, inventory icons and placed-block visuals switch to dedicated models and textures matching the original ExU look.

- **Generate**: `python assets/generate_resource_pack.py` (requires Pillow). Outputs:
  - `assets/build/VeryManyUtilitiesPack.zip`: installable pack (zip root is the pack root)
  - `assets/build/pack/`: unpacked tree for inspection
  - `assets/build/preview.png`: contact sheet of every texture
- **Install**: drop the zip into the client's `resourcepacks/` and enable it; no server changes needed.
- **How it works**:
  - Items: keep their vanilla base item and route by `custom_model_data[0] = verymanyutilities:<key>` to the pack's models; without the pack they fall back to the normal vanilla item model.
  - Block visuals: rendered by Rebar's packet-based block texture entity (requires `custom-block-textures.enabled=true` in server `config.yml`, on by default, and the player enabling custom block textures). The pack overrides `assets/minecraft/items/air.json` to map block keys (plus block state properties such as spike / scanner `apex=` / `facing=...` orientation and redstone clock `clock=on|disabled`) to models. Without the pack the texture entity stays invisible: most blocks still render as their vanilla carrier material; barrier-carrier blocks (spikes, Magnum Torch, trash cans) fall back to this plugin's vanilla-material display entities (matching the pack model's shape, visibility toggled per player based on each player's custom block texture setting — changes in the guide's "Resource Pack" settings page take effect within seconds).
  - The placed appearance of spikes, Magnum Torch and trash cans is provided by resource pack models (see the feature sections); they no longer use physical display entities. The castle door overlays a red / lime concentric-square badge on the carrier block via the `overlay=red|lime|none` texture property (lime while active, nothing while vanished); filled door items keep going through the filled block's own item definition and show the original block icon.
- **Coverage**: 97 placeable block keys (including 40 compressed blocks, 32 trader carpets, 6 facings each for spikes and the scanner), 118 item keys / 120 item states (the three Division Sigil states map to paper / clock / end crystal), 55 vanilla item definitions, 18 2D item icons; includes the Glass Cutter, Trowel, Drop of Evil, Cursed Lasso, Scanner and Bedrockium Ingot (the Cursed Lasso uses ExU2's original `dark_lasso` sprite, clearly distinct from the Golden Lasso; Bedrockium Ingot reuses the original ExU 1.7.10 `bedrockiumIngot` sprite).
- **Texture provenance**:
  - Original **Extra Utilities 1.7.10 by RWTema** block / item textures are reused verbatim where available and vendored under `assets/exu_textures/`; some items and blocks use the dedicated **Extra Utilities 2 1.10.2** sprites instead (golden lasso, cursed lasso, glass cutter, trowel, drop of evil, scanner, unstable ingot / nugget, all six spike types, trash can tops / bottoms, redstone clock animated face and static stopped face; vendored under `assets/exu_textures/exu2/`).
  - Compressed blocks: the base pixels are the original vanilla cobblestone / dirt / gravel / sand / netherrack textures (vendored under `assets/vanilla_textures/`) fed through ExU2 1.10.2's own `SpriteCompressed` algorithm to produce levels 1–8 (darkening, matching the original ExU2 look).
  - Cursed earth: the model references `minecraft:block/dirt` directly for the dirt body and layers only the purple grass part on top (original cursed earth top texture on the top face, a transparent grass-fringe mask extracted from the original side texture on the sides).
  - Snad blocks ship no custom textures: their models reference the vanilla `sand` / `red_sand` / `soul_sand` textures directly.
  - Redstone clock: uses ExU2's 20-frame animated face (`redstone_clock_on`) and static stopped face (`redstone_clock_off`). The block exposes the texture property `clock=<rate>` / `clock=disabled`; the pack generates per-rate frame timings (rates 2–100) so one full revolution lasts exactly the `2 × rate` game-tick period, and switches to the static face while disabled by an external signal.
  - Trader carpets, TPS meter, Mobius ingot, Kikoku, Block of Bedrockium and other items without an ExU original remain procedural (the bedrockium block is a dark alloy texture with a raised square ring).
  - Original mod assets remain the property of their author and vanilla assets belong to Mojang; verify permission before redistributing the pack publicly. This repository references them only for compatibility and credits the author in the generator headers.
