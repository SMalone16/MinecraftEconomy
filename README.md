# Settlement 0.10.0 • Valley and Great Swamp

**Press P** for your party. Start by crafting one redstone dust with a copper ingot. [Find the 60 forms, ball odds, controls and combat rules](GREAT-SWAMP.md).

Choose Economy (14) in a **fresh TigerCraft session** with the matching client. The launcher selects the Great Swamp overworld generator before Paper starts. For standalone Paper, set `worlds.world.generator` in `bukkit.yml` to `MinecraftEconomy` before first world creation. Standard clients see the underlying scaled mob and can use /creatures. Custom geometry, steering and click targeting require TigerCraft.


**TigerCraft • Paper 1.21.11 • Java 21**

Start with **/assets**. Your wallet, last transaction, profession, daily allowances and property deeds are all there. Use **/jobs** to compare jobs. Your first job is free.

## South end of Main Street

Use `/spawn` inside the settlement to face the General Store at Z 36. The yellow awning next door at Z 27 marks Valley Diner. Pick a meal to buy one serving. Hold a tool or weapon to see remaining durability on the sidebar.

Sales update the wallet and remove sold-out buttons in place. Clicks in the same tick settle together. Wait for the sale confirmation before closing the menu.

## Find your land

1. Buy from a parcel sign or visit the Land Office near spawn. Each listing shows the area, boundaries, center and price. The emerald confirms the purchase.
2. Follow the sidebar toward the center. Positive X is east and positive Z is south. The directions change to **Arrived** when you cross the property line. No teleport is needed.
3. Use **/assets** or **/properties** from anywhere in the settlement world to select a deed again or stop tracking. Each paper shows the inclusive X and Z boundaries. Land value uses the current price per square foot. Inventory items stay in the inventory.
4. Build for free inside the boundary, including directly above and below the lot. The block you place determines ownership. A bed or door that extends across the boundary can still be blocked or charged.

One block spans three simulated feet. A 7 × 17 lot measures 21 × 51 feet, or 1,071 ft². At $0.25 per ft² the purchase costs $267.75.

| Location | Building and water |
| --- | --- |
| Your land | Free placement and excavation. Collect and pour water. |
| Open or unowned land | Five free placements per day by default. The next costs $5 and each additional placement costs $2 more. Ordinary excavation costs $1 per block. Collect water here. |
| Town, roads and other players’ properties | Protected. Use town vendors and workstations, and fill buckets at the well just east of spawn. |
| Wilderness | Building is unrestricted. PvP and inventory loss apply. Lava pouring is allowed here. |

Aim at a **source** block with an empty bucket and right-click. Pour water onto your own plot. Water cannot flow from your lot onto neighboring settlement land. Sneak to place blocks against usable furniture. Sleep and portals remain disabled.

## Shop

The first row of the general supply shop has buckets and pickaxes. Hover for prices. Left-click to buy a pack or right-click for one unit. Single tools always cost the displayed price. The sell stall lists plain matching goods you carry. Left-click sells one, right-click up to eight and shift-click up to 32. Named, enchanted, damaged and filled storage items stay in your inventory.

| Pickaxe | General store | Mining Guild |
| --- | ---: | ---: |
| Wooden | $13.44 | $10.76 |
| Stone | $14.62 | $11.70 |
| Copper | $21.36 | $17.09 |
| Iron | $48.36 | $38.69 |
| Golden | $93.36 | $74.69 |
| Diamond | $903.36 | $722.69 |
| Netherite | $4,323.36 | $3,458.69 |

The starting wallet is $100. A bucket costs $45, so a player can buy both a bucket and an iron pickaxe with $6.64 left. Material resale values include $1.50 for raw copper, $4 for raw iron, $5 for an iron ingot, $10 for a gold ingot and $100 for a diamond. Upgrading diamond gear to netherite includes a $440 ingot and a $700 template in the ingredient cost. Gear resale adds 50% labor, rounded up to the cent. Regular retail is twice that resale value. Other recipes use the least expensive known inputs, output counts and a cooking allowance. See Market.java and RecipeMarket.java for the full catalog.

## Professions

**/jobs** lets you join, switch directly, or quit. Choose your current job to leave it, or type **/quitjob**. Confirming a quit or switch costs exactly **$5**. Joining while unemployed is free. A wallet below $5 keeps its current profession. Switching preserves deeds, items and daily counters.

| Job | Perks |
| --- | --- |
| Farmer | Use the community farm. |
| Lumberjack | Lift the daily logging cap and boost sapling growth. |
| Hunter | Lift the animal quota and increase arrow damage. |
| Miner | Mine deep stone without ordinary excavation fines. Use the Mining Guild lodestone to search for a cave within 64 blocks. |
| Warrior | Earn hostile mob bounties. Use the Armory crying obsidian or /wilderness for the outpost. Return with /armory. |

Guild trades are available in town. Matching goods get 20% more on sale and 20% off purchases, with discounts rounded down to whole cents. Use **/spawn** inside the settlement. Press Left Shift or use **/dismount** to leave a horse.

## Running a class

Start a fresh session with the matching [TigerCraft launcher](https://github.com/SMalone16/mc-web-client2026/blob/tigercraft/docs/VALLEY.md) using `bash startup.sh --lab 14`. At the end of class, ask everyone to finish trading and close their menus. Type `save` in the Paper console, wait for **Saved class.tcsave**, then type `stop`. The command briefly pauses play to save inventories, sync active pets and drain the storage queue. It requires the launcher and runs only from the console. Normal local persistence continues without it. Stopping alone never exports a class sheet.

Download the private `class.tcsave` from the client repository root. Upload it to the root of a fresh Codespace, run `bash startup.sh --load lab class.tcsave` once, then `bash startup.sh --lab 14`. Use a new label if `lab` already exists. Give each returning student only their own one-use code from `.tigercraft/named-sessions/lab/economy/private-codes.txt`. Never commit student files. The sheet carries balances, jobs, inventory, captured companions and journal discoveries. Deeds, terrain and placed blocks stay with the old world.

On Main Street the storefronts are west of the road. Click the east-side tracks at X 9 for the northern fields and lake, or X 13 for the southern swamp. Press Space to get off. Right-click a rideable companion to mount, left-click to aim on foot or press R to aim while riding.

The Land Office keeps a full-resolution 384 × 384 survey. The survey prioritizes the rail corridor and yields to busy ticks. Run `economy perf` in the console to check server tick time, ping, survey progress, AI path requests, creature traffic and storage. The ordered writer replaces pending versions of each file with the latest snapshot and drains at shutdown. A clean stop is essential. A process crash can lose pending writes, and the world and ledger are saved independently.

Teacher console commands include `economy credit NAME DOLLARS` and `economy setup`. Keep guest sessions restricted and operator-free. Back up world and ledger together. A ledger write is atomic, while a world save and inventory update can occur separately.

[Read the interface plan and 1.21.11 audit](UI-AND-AUDIT.md). Run `mvn -B clean verify` with Java 21 before releasing.
