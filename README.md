# TigerCraft Settlement 0.5.0

Use **/jobs** to choose a profession or switch. Select a different job and click the emerald to confirm. Only your current job grants perks. Wallets, land, daily counts and inventory carry over. Visit town for guild trades.

- **Mining Guild** — Right-click the lodestone or its sign. Stay close while the guild checks for a dark, two-block-high opening on stone or deepslate. It searches the closest columns first within 64 blocks horizontally, at least 10 blocks below town, outside the commons, roads and owned plots. It leaves you in town if it cannot find a suitable spot. Use **/spawn** to return.
- **Armory** — Warriors can right-click the crying obsidian or its sign to reach the wilderness outpost. PvP and inventory loss apply there. Use **/armory** to return.
- **Riding** — Left Shift dismounts in the updated browser client. **/dismount** also works.
- **Navigation** — X and Z refresh every second in the sidebar. The Land Office wall fills in after the initial 384 × 384 terrain survey. Returning to the office resends the nine tiles.
- **Slow connections** — Above 500 ms, the server limits that player's chunk send distance to three if it was higher. Ten consecutive one-second samples at 1–400 ms restore the previous setting.

The matching TigerCraft build contains the inventory, map renderer and mounted input fixes. Existing towns get the travel blocks during setup. The notes below describe earlier playtests.

# Minecraft Economy — Playtest 2: Settlement & Wilderness

## Goal
To succeed, players:
1. **Work / sell goods to earn money.**
2. **Buy property.**
3. **Build a house.**

This is an early civilization simulation for Math Lab: survey land using coordinates, compare prices and areas, gather resources, manufacture goods and use your earnings to settle. No real money, commands, prefab homes or formal jobs/contracts yet.

## First launch
Use a dedicated, backed-up world and run `CLASSROOM_PLUGINS=economy bash startup.sh` in the TigerCraft server. Use /js/ in the browser. The Paper 1.21.11 / Java 21 target and declared plugin version 0.1.0 remain unchanged for the classroom selector. No identity-reviewed edit, manual setup or extra restart. Offline usernames are not authenticated; restrict access, remove operator permissions and use a disposable classroom test environment.

**Important migration:** The new town deliberately rebuilds the original protected 25×25 commons (never private parcels); it sets world spawn inside the new town. Back up world/player data and plugin data together before updating. Schema 1 wallets and exact purchased plot boundaries are retained, with a ledger-v1-backup.yml and persisted schema 2 rectangles. Unpurchased legacy lots are replaced. A legacy town/deed outside the new economy square stops initialization rather than silently relocating ownership. For a fresh map with town at (0,0), use a new test world. Do not delete an existing ledger to fix an error.

## Town and land
- Land office: a wooden room with a north-up, 3×3 wall of locked filled maps, surveying actual terrain in batches. Each unzoomed map covers 128×128 blocks; total 384×384, X/Z −192 through 191 inclusive. The first survey may take several minutes and temporarily show blank portions; cached on disk after completion. Parcel markers and initial walls populate after surveying to avoid synchronous generation spikes. Maps are a static survey, not live building updates. The map wall uses standard item frames for legacy-client compatibility.
- General store: one building, separate buy/sell signs, shared crafting tables and furnaces. Furnaces are shared, so do not leave valuable items unattended. Town is protected against block edits.
- New parcels are varied rectangular lots, none more than 64 blocks per side; purchased legacy squares are grandfathered. Listing shows only area and center X/Z; price on confirmation. No teleport, terrain description or resource preview. Simulated scale is 3 ft per block, 9 ft² per footprint block; land $0.25/ft² by default.
- Four corners receive fence-post signs. On purchase, cobblestone walls appear along the border in batches, without charging for them. The owner can remove them free; completed walls are not rebuilt on restart. Natural terrain is not flattened. Obstructions/steep terrain can leave gaps and markers may be on elevated surfaces; live terrain tests are required.
- Owner can excavate free and outsiders cannot edit private property. Unowned land in the economy has excavation rules. Wilderness is outside the square.

## Regional rules
| Rule | Economy square | Wilderness |
|---|---|---|
| PvP | Blocked (including cross-border direct/projectile attacks) | Enabled |
| Death | Keep inventory and XP | Drop inventory and normal XP |
| Hostile mobs | Spiders only, 25% HP and damage; other hostiles removed | 2× HP and attack damage; extra daylight creepers/spiders |
| Building | First 5/day free; $5, $7, $9... thereafter | Free |
| Excavating | $10 per ordinary unowned block, except exempt resources/vegetation | Free |
| Lumber | 64 harvested log/wood blocks per player per Minecraft day, across both regions | Same |
| Hunting | 3 distinct food animals attacked/day | Unrestricted |
Flowers, foliage, grass, saplings, crops and ores are exempt from excavation fines. No money means an unaffordable action is canceled. Existing starting balance $100 and land rate are retained; the new fine values live in settlement-v2 config keys. A day remains 24,000 world ticks, sleep disabled. Portals remain disabled. Indirect environmental damage, potion effects and boundary interactions need live testing; not a general anti-cheat.

## Store and labor
Prices are cents internally. Sell logs $3, coal $15, raw copper $10, raw iron $25, diamond $5,000. Diamonds may not be accessible in the stable 1.12 browser client; the price does not add diamond deposits. Copper and other post-1.12 item icons depend on protocol mapping. Native item icons replace paper except land deeds. Large catalogs have page arrows.

Crafted goods use a curated recipe cost plus 50% labor divided by output quantity (round down to cents). Smelted iron is $30, including a $5 fuel/processing allowance; a bucket costs 3×$30 = $90 in inputs, plus $45 labor = **$135** resale. The allowance models one $15 coal across those three ingots; actual vanilla fuel usage can differ. Many tools, armor, weapons, processed building goods and foods are supported; not every Minecraft recipe is priced. Retail has a markup; avoid compression/decompression price loops and cheap ingredient resale. Only plain undamaged/unenchanted goods match the shop. Shop price table is in Market.java; old config sell-cents/packs entries are ignored. No formal employment yet.

## Tests and maintenance
- `mvn -B clean verify` runs arithmetic, geometry, startup and quota regression tests. GitHub Actions publishes dist/MinecraftEconomy.jar only after main builds pass.
- Live playtest: check shop icons and pagination, map orientation/coverage on /js/, corner signs, walls on steep land, migration, PvP in both directions, projectile boundary, death drops, monster HP/damage and day spawning, 64-log reset, crafting and smelting resale, full inventory and simultaneous purchases. Check day transitions, crash recovery and server tick time with Spark.
- Shared furnace contents, indirect griefing, taming, potion/projectile edge cases and arbitrary recipe arbitrage are not fully secured. The ledger is atomic but not transactional with world/inventory saves. Keep paired backups; do not use public unauthenticated identities.
- `economy setup` is a console-only repair/initialization retry; `economy credit NAME DOLLARS` is console-only teacher assistance.
