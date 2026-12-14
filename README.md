# Stagecraft 0.1.0 (Minecraft Java 1.21.1, Fabric)

**Status: not yet compiled against Minecraft and never run in game.** The workspace it was written in
could not reach Mojang or Fabric servers. Only the plain-Java core (`src/main/java/dev/stagecraft/core`)
was compiled and tested. Treat the first build as the first test: it may report errors.

## Build the JAR
**On a computer:** install a Java 21 JDK, open a terminal in this folder, run `./gradlew build`
(Windows: `gradlew.bat build`). The JAR appears in `build/libs/` (use the one without `-sources`).

**Without installing anything:** create a GitHub repository, upload the *contents* of this folder
(including the hidden `.github` folder), open the Actions tab, open the finished "build" run and
download `stagecraft-jar`. If the run fails, copy the error text back to Claude to get it fixed.

## Install
Put the JAR and Fabric API (1.21.1) in `mods/`, with Fabric Loader 0.16.14 or newer and Java 21.
Needed on the **server only** (or on the host for single-player/LAN). Joining clients can be vanilla.
You must be an operator. In single-player, enable cheats. Try it in a copy of your world first.

## Basics
1. `/stage egg`, then use the egg on a block. The character spawns idle.
2. Sneak + right-click it for the menu.
3. Act: `/stage control Actor1` (F5 for third person), `/stage release` to leave.
4. Record: menu > Record, or `/stage record start Actor1`. Stop with **Shift + your swap-hands key**
   (follows your key binding), the menu, or `/stage record stop`. Then `/stage release`.
5. `/stage setstart` stores positions and equipment. `/start` counts 3-2-1 and plays. `/stage reset` retakes.

`/stage help` lists every command. Times in `camera key` and `cue ... TIME` are seconds;
`track trim/offset/key` use ticks (20 per second).

**Order priority:** low-health retreat tag > individual order > squad order > faction order > tag rules
(individual override beats shared rule) > idle.

## Example: 6 v 6 battle
Stand on flat ground, facing where the other army will be.
```
/stage spawn Red 6
(walk ~12 blocks forward, turn around)
/stage spawn Blue 6
/stage set Red* faction red
/stage set Blue* faction blue
/stage group red set enemy blue
/stage set all tag attack-enemy-team
/stage set all tag retreat-at-low-health
(put a sword, shield and armour on yourself)
/stage kit save soldier
/stage kit apply soldier all
/stage group red set leader Red1
/stage group blue set leader Blue1
/stage cue fall LEADER_DOWN red : stage say Red2 The captain is down!
/stage cue slow LEADER_DOWN red : tick rate 8
/stage setstart
/start
```
The second cue slows time when the red leader falls. Restore normal speed with `/tick rate 20`.

Recording a duel: record `Hero` alone, release, then record `Villain` while Hero's track plays.
To capture two AI fighters at once: `/stage set Hero autonomous on`, same for Villain, give them
targets (`/stage order Hero ATTACK bot:Villain`), then `/stage record start all` (or a shared name prefix such as `Duel*`).

Cinematic: `/stage config cinematic on`. Camera: `/stage camera key intro 0`, move,
`/stage camera key intro 4`, `/stage camera play intro` (sneak exits).

## Spec status
"Written" means code exists but is **unverified in game**.

| Spec section | Written | Not included |
|---|---|---|
| 3 Simulated players | Server-side players, tab list, selectors, egg, unique names, save, death, skins by name | Egg is a tagged villager egg, not a new item. Duplicate names are refused |
| 4 NPC / Actor | Both modes, shared tag rules, overrides, priority | |
| 5 Menu | Mode, control, record, inventory, style, difficulty, strength, temperament, mood, role, flags, template | Scripts, name, target, faction and kit are command-only |
| 6 Play as Actor | Move, look, sneak, sprint, attack, use, drop, swap, block use/break | Camera is your own F5. Entity right-clicks and container edits are not replayed. Emotes limited |
| 7 Recording | REC indicator, sneak + swap-hands, command, menu | No on-screen button (needs a client mod) |
| 8 Multi-Actor | Tracks, shared clock, trim, speed, offset, move, keys, copy, undo | One human drives one Actor at a time |
| 9 Personality | 10 temperaments, 4 strengths, difficulty, moods, intensity, wave spread | No menu for custom difficulty numbers |
| 10 Combat / kits | Sword, axe+shield, trident, bow, crossbow, mace, targets, kits | Simple AI. Modded weapons work only if they extend vanilla weapon classes. Mace has no smash-jump tactics |
| 11 Armies | Factions, squads, leaders, allies, enemies, batch spawn, variation | Variation does not change names or skins |
| 12 Formations | All six shapes, pathfinding, morale, objectives | Medics do not heal others. Escort is the same as escape |
| 13 Choreography | Cues running any command, calls, reactions | No phase editor or combo library (use cues and copied tracks) |
| 14 Safety / environment | Friendly fire, cinematic damage, block restore inside bounds, cues for doors/TNT/fire | Entities (dropped items, mobs, TNT) are not cleaned on reset |
| 15 Crowds | WANDER, CHEER, KNEEL, SCATTER, wave reactions | No zone objects or timed arrival points (use TIME cues with spawn/order) |
| 16 Editor | Command-based editing, path/mark particles, rehearsal check, path/orbit/follow/look-at cameras | **No graphical timeline, scrubbing or clip editor.** No music sync. Slow motion via vanilla `/tick rate` |
| 17 Retakes | Reset, named scenes and takes with notes | Scene load resets to start; no live mid-battle continuity |
| 18 Settings | Death, stop, leave, target-lost, out-of-bounds policies | Commands rather than a settings menu. Policies are world-wide or per character, not per group |
| 19 /start | Chat countdown, synchronized start | Retakes of AI fights vary; only recorded tracks repeat closely |
| 20 Performance | Character limit (default 200), refused batches are reported | In-game limits unmeasured |

## Reference mods and compatibility
Nothing was tested together with Stagecraft. No code or assets were copied.
- **BBS 2.5-1.21.1** (your file): right game version. Uses its own animation system; no integration.
- **Carpet** (your file is 1.21.11): will not load on 1.21.1. Carpet 1.4.147 is the 1.21 / 1.21.1 line.
- **VexBot 3.2.34** (your file is 1.21.11): will not load on 1.21.1.
- **Carpet PvP**: the archived "Carpet PVP" lists 1.21-1.21.1; newer "Carpet PvP" builds seen were 1.21.11.
- **HeroBot**: only 1.21.11 builds were seen; 1.21.1 support not confirmed.

## Performance
Core logic only (track sampling + order resolution, 1200 ticks), **not an in-game benchmark**:
10 characters about 0.01 ms per tick, 200 about 0.05 ms, 1000 about 0.3 ms.
Real cost will be dominated by Minecraft's player entities and networking. Start with 20 and watch `/tick query`.

## First-run checklist (none done yet)
- [ ] Builds; server starts with the mod
- [ ] Egg spawns an idle character; second player sees it in world and tab list; `/data get entity Actor1` works
- [ ] Menu opens; inventory edit saves
- [ ] Control, record, Shift+F stop, replay
- [ ] Record a second Actor while the first plays
- [ ] Two teams fight; leader death drops morale and fires the cue
- [ ] `/start`, `/stage reset`, replay again
- [ ] Restart the server: characters and tracks return
- [ ] Disconnect while controlling: your own inventory comes back on rejoin
