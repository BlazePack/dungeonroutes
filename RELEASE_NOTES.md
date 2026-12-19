**Dungeon Routes v0.4.0**: now a standalone mod with its own dungeon map. Devonian is no longer needed.

Download the `mc26.3` jar and put it in your `mods` folder next to Fabric API and Fabric Language Kotlin. Remove the old Dungeon Routes jar. The [Hypixel Mod API](https://modrinth.com/mod/hypixel-mod-api) mod is optional but recommended (better party detection).

### Changes since v0.3.0
- **Own dungeon map**, copied from Devonian's map (GPL-3.0): same scanner, room names, secret counts, checkmarks, player heads and markers, every style setting and the presets (Default, Doc, Leg, Hypixel/LegalMap/BetterMap/Catlas colours, import/export).
- **Whole map before the run starts** ("Render Hidden Rooms", on by default).
- **Routes are drawn inside our map** while it's painted (class tint, class label, your step number, red blood rush path), so they always show up.
- **Settings screen**: `/dungeonroutes` (or `/dungeonroutes settings`). **HUD editor**: `/dungeonroutes gui` (drag to move, scroll to resize, R to reset).
- Settings are saved in `config/dungeonroutes.json`. Your old settings from Devonian's `/dv` menu don't carry over.
- Built for Minecraft 26.3 only.
- If you still have Devonian installed, turn its dungeon map off so you don't get two maps.

This version changes the loader, so `/dungeonroutes update` from v0.3.0 downloads it and installs it when you close the game.
