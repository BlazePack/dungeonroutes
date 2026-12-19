**Dungeon Routes v0.3.0**, an add-on for [Devonian](https://modrinth.com/mod/devonian) 1.38.9.

Download the jar for your Minecraft version (`mc26.3` or `mc26.2`) and put it in your `mods` folder next to Devonian, Fabric API and Fabric Language Kotlin. Remove the old Dungeon Routes jar.

### Changes since v0.2.0
- **`/dungeonroutes update`**: downloads the newest release and applies it while the game runs, no restart. The jar in `mods/` is replaced when you close the game. Updates that change settings or mixins download and install on the next restart instead. `/dungeonroutes update check` only checks.
- **`/dungeonroutes` command** with tab completion: `show`, `recalc`, `announce`, `mode`, `check`, `version`. The `/dv routes` commands still work.
- On the first world join each launch, the mod tells you when a newer version is out (turn off with `checkOnJoin` in `config/dungeonroutes-update.json`).

This is the last version you need to install by hand.
