# Dungeon Routes (Devonian addon)

Tells every player in a Catacombs run which rooms to clear, based on their class.

## Install
1. Have [Devonian](https://modrinth.com/mod/devonian) 1.38.9 + Fabric API + Fabric Language Kotlin.
2. Drop `release/dungeonroutes-mc26.3-0.1.0.jar` (or the `mc26.2` one) into your `mods` folder.
3. Settings are in `/dv`: **Dungeons → HUD → Class Route Guide / Class Route Map**, and
   **PartyFinder → Route Guide Mod Check**. They are off by default and marked red (use at your own risk).

## What it does
- **Blood rush**: the run type decides who rushes. Auto picks by floor:
  M7 = Mage + Archer + Healer, M1-M6 = Mage + Archer, normal floors and Entrance = Mage.
  The Mage opens and clears Blood; the other rushers then help clear rooms.
- **Room split**: every other room is split between the rest of the party in connected areas, balanced by
  room size, secrets and room type (puzzle/trap/miniboss count extra). Tank/Healer lean to puzzles,
  Berserk/Archer to miniboss and trap rooms.
- **HUD**: your next room with an arrow, finished rooms ticked off, and one line per teammate.
- **Route map**: rooms coloured by the class that clears them; your rooms numbered in order; blood path outlined in red.
- **Plan code** (`#1A2B`): everyone with the same map, party and run type gets the same code. If codes differ, someone has different settings.

## Commands
- `/dv routes` print everyone's route in your chat
- `/dv routes recalc` recompute (e.g. after someone leaves or dies)
- `/dv routes announce` post the routes in party chat for players without the mod
- `/dv routes mode <auto|m|ma|mah>` set the run type. If you're party leader, it's shared with the party's mods through party chat.
- `/dv routescheck` ask everyone in the party whether they have the mod

## Party Finder mod check
When someone joins your party, their mod says a short `[Routes] ✔ ...` line in party chat. If a joiner stays silent
for the wait time (default 8 s), you get a warning, and with **Auto Kick Players Without Mod** on (and you're leader)
they're kicked with `/p kick`.

## Build
`./gradlew build` (JDK 25). For MC 26.2: `./gradlew build -Pminecraft_version=26.2 -Pfabric_version=0.153.0+26.2 -Pdevonian_version=1.38.9-26.2`
