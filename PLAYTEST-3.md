# Playtest 3 — guilds and economy

This version targets the existing Paper 1.21.11 / Java 21 server. Test the new JAR in a **copy** of your world and plugin data before replacing a classroom server.

## Player guide
- The Land Office lists twenty properties; right-click a parcel marker to buy in the field. Land ownership and balances persist.
- Right-click the green SELL GOODS stall or blue BUY GOODS stall (sign or villager). The sell menu lists eligible items in your inventory. Left-click sells one, right-click up to eight, shift-click up to 32. The buy menu is alphabetical and paginated. Left-click buys a pack (up to 16), right-click one.
- Select one permanent profession by right-clicking the guild's sign. Guild buys and sells get 20% better prices. General trade remains open to all.
- Farm: exclusive community plot; farm goods and tools.
- Sawmill: unlimited logging and extra growth attempts on planted saplings (every 340 active ticks by default; stochastic rather than a guaranteed growth timer).
- Butcher: unlimited hunting, 50% arrow damage bonus and food/ranged equipment trade.
- Mining Guild: no excavation fine on stone variants at least 10 blocks below the town floor, on otherwise unprotected land; furnaces and fuel.
- Armory: armor, weapons and base potion items; grindstones for vanilla repair/disenchanting. /wilderness travels to a wilderness outpost, /armory returns, and player kills of hostile mobs yield $1 in the safe zone (spiders only) or $12 in the wilderness.
- /spawn works only within the settlement; the beacon marks the town origin. Spiders cannot attack players in the safe zone.

## Economy choices
Excavation fine $1 (old $10); placement fines unchanged. The vanilla recipe catalog (shaped, shapeless, cooking, stonecutting and smithing) supplies ingredients and output counts. Resource anchors start from the previous catalog, fallback materials use category estimates, recipe costs use the cheapest known inputs and a cooking allowance, and non-reversible crafted products get a 50% premium on their cost basis. Reversible pairs do not earn a premium. The spread is designed to keep guild-to-guild resale and modeled recipe conversion unattractive. It is not a proof against all game transformations (Fortune, renewable crops, trading, fuel remainders, special recipes and item metadata need additional playtesting).
Creative/operator-only blocks and spawn eggs are excluded. Items with plugin metadata, damage or contents in storage items are not bought by the store. Potion sales/purchases are material-level rather than a complete list of potion variants.

## Migration and live checks
Schema 3 preserves all owned deeds and chooses nearby existing lots to fill twenty slots; it creates a ledger-v2-backup.yml. More than twenty existing deeds requires teacher intervention. Fresh worlds use a new twenty-lot layout. Removed unowned markers are queued for cleanup; existing structures and purchased walls are not demolished. Roads are queued after the terrain survey and avoid deeds; steep terrain, water and old constructions may need manual correction. The old map mosaic is not automatically resurveyed.
- Back up the world, ledger and player data together.
- Confirm twenty active properties, road access, both stores, guild signs, farmers-only crops, and purchase from both land office and field.
- Confirm beacon and teleport destinations, no safe-zone spider damage, golem patrols and warrior bounty.
- Verify via the actual Eaglercraft client, not only Paper server-side unit tests; the older client may not render newer blocks/items as expected.
- Compare anchor prices and test cross-guild and recipe conversions, especially ore, nugget/block compression, containers, fuel and processing. Test 20 players before deployment.
