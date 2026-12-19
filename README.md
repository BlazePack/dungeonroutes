# Dungeon Routes (Devonian addon)

Tells every player in a Catacombs run which rooms to clear, based on their class.

## Install
1. Have [Devonian](https://modrinth.com/mod/devonian) 1.38.9 + Fabric API + Fabric Language Kotlin.
2. Drop the jar for your MC version from the [latest release](https://github.com/BlazePack/dungeonroutes/releases/latest) into your `mods` folder.
3. Settings are in `/dv`: **Dungeons → HUD → Class Route Guide**, **Dungeon Map → Markers → Class Routes On Map**, and
   **PartyFinder → Route Guide Mod Check**. They are off by default and marked red (use at your own risk).

## What it does
- **Blood rush**: the run type decides who rushes. Auto picks by floor:
  M7 = Mage + Archer + Healer, M1-M6 = Mage + Archer, normal floors and Entrance = Mage.
  The Mage opens and clears Blood; the other rushers then help clear rooms.
- **Room split**: every other room is split between the rest of the party in connected areas, balanced by
  room size, secrets and room type (puzzle/trap/miniboss count extra). Tank/Healer lean to puzzles,
  Berserk/Archer to miniboss and trap rooms.
- **HUD**: your next room with an arrow, finished rooms ticked off, and one line per teammate.
- **On Devonian's map**: every room is tinted with the colour of the class that clears it and labelled with that class under the room info (your rooms also get your step number, e.g. `Bers 3`). The blood rush path gets a red frame. Choose tint, label or both in the settings.
- **Ready at run start**: the plan is built from Devonian's world scan (plus its own door check) as soon as the map loads, not as rooms get explored.
- **Plan code** (`#1A2B`): everyone with the same map, party and run type gets the same code. If codes differ, someone has different settings.

## Commands
Everything works as `/dungeonroutes <command>` (with tab completion) and the old `/dv routes ...` forms still work.
- `/dungeonroutes show` or `/dv routes` print everyone's route in your chat
- `/dungeonroutes recalc` recompute (e.g. after someone leaves or dies)
- `/dungeonroutes announce` post the routes in party chat for players without the mod
- `/dungeonroutes mode <auto|m|ma|mah>` set the run type. If you're party leader, it's shared with the party's mods through party chat.
- `/dungeonroutes check` or `/dv routescheck` ask everyone in the party whether they have the mod
- `/dungeonroutes update` download the newest release and apply it (see below)
- `/dungeonroutes update check` only say whether a newer release is out
- `/dungeonroutes version`

## Updating in game
`/dungeonroutes update` downloads the newest [release](https://github.com/BlazePack/dungeonroutes/releases) for your
Minecraft version and swaps the mod's code in **while the game runs**, so the new version works straight away. When you
close the game, the jar in `mods/` is replaced with the new one (Fabric never sees two copies).

- Most updates (routes, map, HUD, chat and command changes) apply live. Updates that change settings, mixins or the
  updater itself can't be swapped in a running game: the mod downloads them and tells you to restart, and they install
  when you close the game.
- A live update starts the route fresh, so update between runs, not mid-run. The party's run type and the mod check
  results carry over.
- On the first world join each launch the mod says when a newer version is out.
- Config: `config/dungeonroutes-update.json`
  - `repo` (default `BlazePack/dungeonroutes`)
  - `githubToken` only needed if the repo is private (a fine-grained token with read access to its contents)
  - `checkOnJoin` (default `true`)
- Install log: `<game folder>/dungeonroutes/updates/install.log`
- v0.2.0 and older have no updater: install v0.3.0 by hand once.

## Publishing a release
On GitHub: **Releases → Draft a new release → Choose a tag →** type a new tag such as `v0.3.1` (higher than the
installed version) **→ Target:** the branch with the code **→ Publish release**. The Release workflow builds both jars
with that version and attaches them in a minute or two; then `/dungeonroutes update` picks them up.

## Party Finder mod check
When someone joins your party, their mod says a short `[Routes] ✔ ...` line in party chat. If a joiner stays silent
for the wait time (default 8 s), you get a warning, and with **Auto Kick Players Without Mod** on (and you're leader)
they're kicked with `/p kick`.

## Build
The mod is split in two: the loader (`boot` package and the mixins), which registers everything with Fabric and
Devonian once, and the module (everything else), which the loader can replace live.

`./gradlew build` (JDK 25). For MC 26.2: `./gradlew build -Pminecraft_version=26.2 -Pfabric_version=0.153.0+26.2 -Pdevonian_version=1.38.9-26.2`
