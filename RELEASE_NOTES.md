**Dungeon Routes v0.2.0**, an add-on for [Devonian](https://modrinth.com/mod/devonian) 1.38.9.

Download the jar for your Minecraft version (`mc26.3` or `mc26.2`) and put it in your `mods` folder next to Devonian, Fabric API and Fabric Language Kotlin.

### Changes since v0.1.0
- **Routes show on Devonian's own map.** Rooms are tinted with the colour of the class that clears them and labelled with the class (your rooms get your step number too). The separate route map is gone. Turn it on in `/dv` → Dungeon Map → Markers → **Class Routes On Map**.
- **Plan is ready when the run starts.** The mod now checks doors between rooms itself, so it no longer waits for wither and blood doors to be explored before it can build the route.

Not yet tested in a live run. Routes use the full scanned map, including unopened rooms, so use at your own risk.
