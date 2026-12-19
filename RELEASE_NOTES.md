**Dungeon Routes v0.4.1**: fixes the broken dungeon map from v0.4.0.

Download the `mc26.3` jar and put it in your `mods` folder in place of the old one, or run `/dungeonroutes update` in game (this update applies live).

### Fixes
- **The map looks like Devonian's again.** In v0.4.0 every slider setting was loaded before it knew its own range, so it was saved as 0 from the second launch on. Room size, door size, padding, border, icon size and text size were all 0, so rooms were drawn as thin lines with no names, checkmarks or player heads. Sliders now load correctly, and the broken saved values from v0.4.0 are reset to the defaults once.
- **Routes show up before Blood opens.** The map scan only learns the Blood room's name once it opens. Routes now find Blood from the red blood door as soon as it is in range, and before that use the most likely room (a dead end furthest from the Entrance), marked "best guess" in the Route Guide. The plan only locks once Blood is known for sure.
