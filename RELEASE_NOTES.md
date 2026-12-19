First release of **Dungeon Routes**, an add-on for [Devonian](https://modrinth.com/mod/devonian) 1.38.9.

**Download the jar for your Minecraft version** and put it in your `mods` folder next to Devonian, Fabric API and Fabric Language Kotlin:
- `dungeonroutes-mc26.3-0.1.0.jar` for MC 26.3
- `dungeonroutes-mc26.2-0.1.0.jar` for MC 26.2

Then turn it on in `/dv`: Dungeons → HUD → **Class Route Guide** / **Class Route Map**, and PartyFinder → **Route Guide Mod Check**.

### What's in it
- Per-class routes. Blood rushers come from the run type (auto: M7 = Mage + Archer + Healer, M1-M6 = Mage + Archer, other floors = Mage). Everyone else gets an ordered, balanced list of rooms.
- A HUD showing your next room and ticking rooms off, plus a route minimap coloured by class.
- `/dv routes mode <auto|m|ma|mah>`: when the party leader sets it, the choice syncs to the party's mods.
- Party Finder mod check, with optional auto-kick for joiners without the mod.

Not yet tested in a live run. Routes use the full scanned map, including unopened rooms, so use at your own risk.
