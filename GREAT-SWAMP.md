# Great Swamp field guide

Look for the habitat name above your party count. Ride north to the lake and farm fields or south to the swamp and winding brooks. Watch for a flash of gold where Bumblegill school in the ponds. Listen for a hit and check HP before throwing again. **If a creature reaches 0 HP, it drops meat and is gone permanently.**

## Your first catch

1. Combine **one redstone dust** with **one copper, iron or gold ingot, or one diamond** in any crafting slots. Select the resulting named snowball. Aim from a few blocks away and right-click to throw.
2. Press **P**. Select a party portrait, then **Call** or **Recall**. Calling another returns the previous one to its slot. Stand on clear ground or at the water’s edge for a swimmer. Use **/creatures** for the chest-style controls.
3. Right-click the glowing counter in Frost Mart to heal the entire living party for free. For field use, buy a **+30** or **+80** tonic for **$15** or **$40** at the General Store. Select the matching tonic on a companion’s page.
4. Use **/assets** to return to any deed. Open the special Ender Chest at the center. Click the top row to deposit, or a lower row to withdraw. Every deed opens the same personal sanctuary. Each form can occupy three stored slots, separate from your three traveling slots. Ordinary items cannot enter this chest.

| Ball | Full HP common | Half HP common |
| --- | ---: | ---: |
| Copper | 45% | 84.375% |
| Iron | 65% | 100% |
| Gold | 85% | 100% |
| Diamond | 100% | 100% |

Wild creatures take **10× damage**. A normal one-point punch drops a wild creature from 120 to 110 HP. Captured companions take normal damage. Check HP before hitting again.

A miss costs a ball. A full party prevents a throw. For stronger cards, divide the uncapped chance by 1 + 0.25 × rarity tier + HP above 80 ÷ 200, then cap at 100%. Missing HP increases the base chance by up to 175% of its original value.

## Main Street and the journal

Use `/spawn` in the settlement to face the General Store. Turn right to head north. From north to south the shops are the Farm, Sawmill, Butcher, Land Office, Frost Mart with the Clinic, Mining Guild, Armory, Valley Diner and General Store. The tracks are on the right. Click the nearer track for the lake and the farther one for the swamp. Press Space to get off or stay aboard to the end.

Frost Mart sells Copper, Iron, Gold and Diamond Balls at $6, $12, $24 and $48. Buy a $15 blue raspberry ice to drink it immediately. This doubles the final catch chance for 60 real seconds up to 100%. Another cup refreshes the timer. Storage and defeated creatures are excluded from counter healing.

Aim at a form within 24 blocks to see its name, level and HP. Nearby forms you look toward also enter **P → Field guide**. A species stays recorded after defeat. Unowned entries show base values, equivalent to level 5. Diet is field lore. No feeding is required.

Wild forms start at level 5 plus one level per 32 horizontal blocks from spawn, up to level 30 at 800 blocks. Catching preserves that level. Damage gains 4% of base per level above 5 and doubles at 30. HP remains the card maximum. A successful companion attack against a form, monster or opposing player earns 3 XP plus one per three opponent levels. A knockout adds 6 plus the opponent’s level. Ordinary mobs and players count as level 5 for XP. The first level costs 19 XP. Cumulative thresholds use round(180 × (exp((level − 5) / 10) − 1)), giving logarithmic level growth. Old companions start at level 5.

## Battles and travel

* Left-click your companion. Within six seconds, aim at a mob or opponent and click again. The server traces up to 24 blocks, checks sight and pursues for up to seven seconds. A close attack needs four blocks, a ranged move fourteen. Another order is needed for each attack.
* One move is available at a time. Every third attack becomes the fraction move. Card HP and basic power apply to creature battles. Fraction hits use the target’s maximum HP and cap at 90 before the level bonus. Vanilla targets take at most eight direct damage before that bonus. Some moves trade damage for healing, concealment, debuffs or quicker recovery.
* Wild predators hunt in the wilderness, defensive forms retaliate and shy ones flee. Player battles require wilderness beyond the settlement square, X and Z from −192 through 191. The game checks the trainers, attackers and targets again before resolving a hit. Town vendors and defenders are protected.
* Call a mount, stay near it and right-click it or select Ride in P. **WASD** moves relative to your view. Use **Space** to jump on land or climb in flight, **Left Ctrl** to descend, **R** to aim while riding and **Shift** or **/dismount** to leave. Land before dismounting. Swimmers need water and return to your party if you travel inland.
* The ten habitats are a playable interpretation of the Pawling valley. The terrain uses the eight planned habitat types plus rocky ridges and freshwater marsh. It is a procedural landscape, with a raised town center, dry landings on the twenty deeds, and underground galleries for mining.

## Card translation

The December 16 master list contains 60 named, nonzero-HP entries across 103 pages. Placeholder-only pages were skipped. Repeated names get separate habitat or element forms because their stats differ. The two unfinished Bumblegill cards use Buzz Fin and Current Dart. Rodrigo uses Golden Dart. Granola’s unnamed follow-through is Renew. Incomplete habitat or parent notes are inferred from related cards. Capitals and spacing are normalized for display.

The art uses original voxel silhouettes based on the field notes. Card fractions, move names, base damage and HP drive real-time combat. Effects that depend on hands, decks, energy or teams are interpreted as immediate abilities. For example, Fish Hugger binds a fish instead of transferring its ownership. Color, sizes, mounts, tactics, ranges, cooldowns, tonic prices and school sizes are playtest choices. Rarity uses HP plus twice the basic power. The encounter sampler uses that score, group size and a tier gate. It examines loaded terrain around players, leaves plots clear and caps the world at 96 bodies for spawning.

## All forms

![Great Swamp field plate with rideable forms in gold](Great-Swamp-Forms.png)

### Forest brook

| Form | HP | First move | Third move | Behavior | Mount | Group |
| --- | ---: | --- | --- | --- | --- | --- |
| PossaBear | 80 | Scratch · 20 | Fury Swipe · 1/4 | Defensive | Land | Solo |
| Torrentialus | 120 | Water Shuriken · 0 | Flood Surge · 1/2 | Predator | Water | Solo |
| Miretalon | 140 | Slimy Talon · 50 | Current Claw · 1/2 | Predator | Land | Solo |
| Bumblegill · Deep | 100 | Current Dart · 30 | Honey Tide · 1/6 | Defensive | — | 2–3 |
| Fish Hugger · River | 60 | Leech · 20 | Hug · 1/3 | Predator | — | Solo |

### Pond and small lake

| Form | HP | First move | Third move | Behavior | Mount | Group |
| --- | ---: | --- | --- | --- | --- | --- |
| Frake | 60 | Fly Trap · 30 | Poison Tongue · 1/4 | Defensive | — | Solo |
| Tigley | 40 | Wing Splash · 10 | Energy Peck · 1/5 | Shy | — | 2–4 |
| Coyoswan | 80 | Bite · 20 | Leaping Slash · 1/3 | Defensive | Land | Pair |
| Jawsnapper | 100 | Snap Attack · 30 | Snap Wrap · 1/3 | Predator | Water | Solo |
| Hybird | 220 | Ripple Strike · 80 | Tide Pulse · 3/4 | Predator | Flight | Solo |
| Ducksting | 200 | Duck Sting · 80 | Headbutt · 6/7 | Defensive | Flight | Pair |
| Tat | 80 | Sticky Slash · 20 | Bite · 1/3 | Defensive | — | Solo |
| Bumblegill · Pond | 60 | Buzz Fin · 30 | Ripple · 1/6 | Shy | — | 2–4 |
| Tortalily | 80 | Whirlpool · 20 | Blinding Sun · 1/3 | Shy | Water | Solo |
| MeadowLeaf | 80 | Sunbeam · 30 | Golden Flare · 1/3 | Shy | — | 2–3 |
| Ignitishell | 100 | Fire Blast · 30 | Skull Bash · 1/2 | Defensive | Water | Solo |

### Vernal pool

| Form | HP | First move | Third move | Behavior | Mount | Group |
| --- | ---: | --- | --- | --- | --- | --- |
| Poudy | 60 | Muddy Pounce · 20 | Shell Spin · 1/3 | Shy | — | Pair |
| Fish Hugger · Pool | 40 | Bite · 30 | Draining Hug · 1/5 | Defensive | — | Solo |
| Greengi | 40 | Leaf Slap · 10 | Mega Leaf · 1/4 | Shy | — | 2–3 |

### Red maple swamp

| Form | HP | First move | Third move | Behavior | Mount | Group |
| --- | ---: | --- | --- | --- | --- | --- |
| Snapjay | 80 | Snap Attack · 20 | Feather Weather · 1/4 | Defensive | — | Solo |
| Toadage | 60 | Stinky Attack · 20 | Fly Eater · 1/4 | Shy | — | Solo |
| Mystery Snake | 120 | Deep Peck · 60 | Tail Whoop · 1/2 | Defensive | — | Solo |
| Arachnipede · Plant | 100 | Bind · 20 | Drain · 1/3 | Defensive | — | Solo |
| Admanefern | 200 | Poison Cannon · 50 | Fern Slash · 2/3 | Predator | Flight | Solo |

### Shrub swamp

| Form | HP | First move | Third move | Behavior | Mount | Group |
| --- | ---: | --- | --- | --- | --- | --- |
| Arachnipede · Dirt | 100 | Bite · 30 | Drain · 1/3 | Predator | — | Solo |
| MockMamba | 100 | Strawberry Spray · 30 | Wrap · 1/4 | Defensive | — | Solo |
| MessMaker | 160 | Burrow · 0 | Floodjaw · 1/2 | Defensive | Land | Solo |
| TortaBerry | 60 | Chomp · 20 | Berry Blast · 1/4 | Defensive | — | Solo |

### Floodplain forest

| Form | HP | First move | Third move | Behavior | Mount | Group |
| --- | ---: | --- | --- | --- | --- | --- |
| SerScruff | 60 | Claw Attack · 30 | Mud Splash · 1/4 | Predator | — | Solo |
| Arachniclaw | 120 | Thread Swipe · 40 | Web Pounce · 1/2 | Predator | Land | Solo |
| Swolk | 40 | Peck · 10 | Wise Wrap · 1/5 | Defensive | — | Solo |
| Dee | 160 | Sunbeam · 40 | Golden Flare · 1/2 | Defensive | Land | 2–3 |
| Bumbleopard | 220 | Bumble Bash · 50 | Skimmer Surge · 2/3 | Defensive | Flight | Solo |
| East | 80 | Tail Slap · 30 | Trail Guide · 1/4 | Defensive | — | Pair |

### Upland deciduous forest

| Form | HP | First move | Third move | Behavior | Mount | Group |
| --- | ---: | --- | --- | --- | --- | --- |
| Farso | 120 | Bash · 0 | Stone Surge · 1/3 | Defensive | Land | Solo |
| The Bobdeer | 40 | Dust Pound · 20 | Stampede · 1/5 | Shy | — | 2–3 |
| Mury | 200 | Hopperfling · 60 | Flyertack · 1/2 | Defensive | Land | Solo |
| CopperFox | 120 | Tail Whip · 0 | Fire Bite · 2/3 | Predator | Land | Solo |
| Invasor | 40 | Jump Attack · 10 | Swarm · 1/x | Defensive | — | 2–5 |
| Piptails | 120 | Peck · 20 | Root Energy · 1/4 | Defensive | — | Pair |
| Saberleaf | 190 | Canopy Pounce · 50 | Leaf Fang · 3/4 | Predator | Land | Solo |
| BumbleDeer | 100 | Antler Attack · 30 | Poison Sting · 1/4 | Defensive | Land | 2–3 |
| FoxBar | 100 | Bite · 30 | Sunbeam · 1/2 | Predator | — | Solo |

### Meadow and edge thickets

| Form | HP | First move | Third move | Behavior | Mount | Group |
| --- | ---: | --- | --- | --- | --- | --- |
| Fernie | 100 | Antler Attack · 20 | Fern Slap · 1/2 | Shy | Land | 2–4 |
| Skiffy | 40 | Chomp · 20 | Energy Spore · 1/5 | Shy | — | Pair |
| BumbleGill · Field | 40 | Tail Sting · 10 | Absorb · 1/5 | Shy | — | 2–4 |
| Meerark | 80 | Antler Attack · 30 | Flying Kick · 1/4 | Shy | Flight | 2–3 |
| BurrowBeetle | 60 | Dirt Attack · 20 | Split · 1/2 | Defensive | — | Solo |
| Rodrigo | 60 | Golden Dart · 30 | Pollen Veil · 1/4 | Shy | — | 2–3 |
| Sunpeeper | 120 | Shell Spin · 40 | Glow Paint · 1/2 | Defensive | — | Solo |
| Monarcott | 60 | Gust · 20 | Shield Spore · 1/5 | Shy | — | Pair |
| Granola | 60 | Healing Charm · 0 | Renew · 1/3 | Shy | — | 2–3 |

### Freshwater marsh

| Form | HP | First move | Third move | Behavior | Mount | Group |
| --- | ---: | --- | --- | --- | --- | --- |
| LilyPaint | 80 | Spin Slash · 20 | Absorb · 1/3 | Defensive | — | Solo |
| Abysoul | 40 | Ghost Pound · 10 | Bone Hurl · 1/9 | Defensive | — | Solo |
| Snapping Shadow | 120 | Blackwater Slam · 70 | Mudjaw Clamp · 2/3 | Predator | Water | Solo |
| Mudmander | 120 | Tail Slap · 30 | Antenna Power · 1/4 | Defensive | Water | Solo |
| Speron | 100 | Bramble Tap · 30 | Rootburst · 1/2 | Shy | — | Solo |

### Rocky ridge

| Form | HP | First move | Third move | Behavior | Mount | Group |
| --- | ---: | --- | --- | --- | --- | --- |
| Bald Lantern | 140 | Wing Attack · 40 | Light Block · 1/3 | Predator | Flight | Solo |
| BobEE Turtea | 200 | Golden Pulse · 80 | Sun Wing · 1/1 | Predator | Flight | Solo |
| Trouthimitzer | 80 | Spark Jab · 30 | Electric Flash · 1/4 | Defensive | — | Solo |

## For the host

Keep the entire stopped session together, including the player profiles, worlds, ledger and the **companions** folder. The server replaces each player’s collection file atomically. World and inventory saves are separate, so a crash during a transfer or a purchase can leave them at different points in time. Live creatures are temporary and return to the party on disconnect. Broken records stop initialization instead of silently resetting the collection.

The roster is in [swamp.psv](src/main/resources/swamp.psv). Stable IDs connect party saves to the browser models. Regenerate the matching client catalog when editing the roster. Run the Java 21 Maven tests and the TigerCraft tests before updating the pinned jar. Check the console for the Great Swamp form count and the Valley generator on first boot.
