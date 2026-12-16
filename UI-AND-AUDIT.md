# Settlement interface plan and 1.21.11 audit

## What students see

| Moment | Display | Decision |
| --- | --- | --- |
| Enter the world | Brief welcome with /jobs and /assets | Choose a profession or find a previous purchase. |
| Move between areas | Sidebar with wallet, area, X/Z, owner when known, job, build rule and top three wallets | Check what can be done at the current location. The target block determines actual permission. |
| Review assets | /assets, /properties, /deeds or /wallet | Inspect the latest wallet entry, current land value, daily counters, profession and each deed. |
| Buy or select a deed | Persistent sidebar destination and east/west, north/south distances | Walk to the deed. The arrival message uses the entire rectangle. Select Stop directions in /assets to clear it. |
| Visit a store | Page position, wallet, pack quantity, unit price and guild-adjusted totals | Compare purchases. Buckets and pickaxes come first, followed by alphabetical stock. |
| Leave a job | Explicit $5 fee, current wallet and confirmation | Cancel or pay once. Selecting another job offers the same one-charge switch. |

Keep the sidebar readable while moving. Daily counters and the last transaction stay in the menu. A short action bar message explains a rejected action. Purchases also leave coordinates in chat. The browser style applies only to the Settlement scoreboard. Test at 1366 × 768 with the class Chromebook zoom setting.

## Changes after reviewing the server and client

- The release targets Paper 1.21.11, Java 21 and TigerCraft protocol 774. The descriptor and launcher agree on the patch version. Menu titles, names, lore, sign fronts, welcome title, vendor names and scoreboard headings use Adventure components. Older ledger readers preserve existing player records and parcel boundaries.
- A recipe-derived quote previously replaced the curated retail table. Dynamic smithing could lose the upgrade and fall back to a generic price. The new table takes precedence for equipment, copper gear, spears, horse armor and nautilus armor. Check that the lowest guild buy total exceeds the highest same-item guild resale for every pack. Crafting, loot, Fortune and renewable resources need separate balancing.
- A bare material cannot describe a valid filled map, stored enchantment or specific potion effect. Such listings are excluded. Plain-stack comparison checks item components before selling. The shop does not strip upgrades or container contents.
- Blanket settlement bucket cancellations are gone. Paper checks the actual source or destination. The public well is west of spawn. Owned water is confined at settlement parcel borders. Lava pouring, fire, pistons and explosives remain restricted in town. Food, milk and other personal uses are handled separately from protected block activation.
- Owned placements are excluded from both the fine and the daily placement counter. Multi-block placements check every affected block. The ledger saves the new occupation and wallet together and restores both after a failed write.
- The world uses the server's actual build limits for cave travel. No browser asset translation or numeric legacy item IDs are required. Static terrain tiles still use Paper's deprecated byte palette API, isolated in Town.java. Recheck that API before adopting a newer server line.

## Next classroom test

1. Use two accounts, buy a lot and reconnect. Locate it through /assets. Test all four edges, a doorway across the boundary and a second player trying to build inside.
2. Exhaust the open-land allowance. Confirm blocks inside the deed cost nothing. Check that the sidebar shows the correct rule when crossing the boundary.
3. Buy a bucket, fill it at the well, water your plot and check the neighboring road. Test a chest, crafting table, furnace, food, farm hoe, shield, horse and dismount with the school trackpad.
4. Switch and quit with $5, then retry with $4.99. Check that cancelling or double-clicking cannot produce an extra charge. Verify that remote job management cannot open a guild shop outside town.
5. Compare a fresh world with a copy of the class world. Existing money, deeds and gear keep their identity. Older bargain purchases can be resold at the new prices, so review the leaderboard before treating it as a competition.
