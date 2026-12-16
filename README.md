# Stagecraft

A Fabric mod for Minecraft 1.21.1 for making scripted videos: simulated players, Actor recording and
playback, factions and battles, cameras, and a timeline. Original code; BBS, Carpet, Carpet PvP, VexBot
and HeroBot were used only as feature references.

## Install

| | |
|---|---|
| Minecraft | 1.21.1 |
| Fabric Loader | 0.16.14 or newer |
| Fabric API | 0.116.19+1.21.1 |
| Java | 21 |

Put the Stagecraft JAR and Fabric API in `mods/`. **The server and every player both need the mod**
(it adds an item and its own screens). Single-player and LAN hosts just install it once.
Everything that edits a scene needs operator level 2 (in single-player: cheats on).
For fights between characters the server needs `pvp=true`; `/start` warns you if it is off.

## Get filming in five minutes

1. `/stage egg`, then right-click the ground. The character appears in the tab list and stays idle.
2. Sneak + right-click it to open its screen. Set **Mode: ACTOR**.
3. Press **Record**. You are now that character. Walk, fight, use items, press **G** for emotes and lines.
4. Sneak + swap-hands (Shift+F) stops. You get your own inventory back with `/stage release`.
5. `/start` counts down 3, 2, 1 and replays it. `/stage reset` returns everyone for another take.

To add a second Actor, record them the same way: the first one performs while you record.

## The screens

- **Cast**: search, spawn (name and count), and one row per character with Act, Rec and Preview. Click a name for its tabs: Identity, Combat, Tags, Status, Actions.
- **Groups**: create factions and squads, battle calls on each row; click a name for Rules, Formation and Orders.
- **Scene**: playback tools, takes and scenes, cues and markers.
- **Cameras**: shots, free camera, markers. **Timeline**: Transport, Clip, Keys and Library tabs.
- **Settings**: safety, recording and what happens on stop, leave or death. Click the left end of a "< value >" control to go back one value.

## Keys

| Key | Does |
|---|---|
| K | Director panel. One header on every screen: page tabs (Cast, Groups, Scene, Cameras, Timeline, Settings) and playback buttons (Start, Pause, Stop, Reset, Stop REC) |
| J | Timeline |
| G | Emotes and dialogue lines for the character you are playing |
| Sneak + swap-hands | Stop recording (follows your swap-hands key; swapping is normal when not recording) |
| unbound | Optional extra "stop recording" key, under Controls > Stagecraft |

The pause menu also shows a **Stop recording** button, and `/stage record stop` always works.

## Commands

`/stage help` prints this in game. `<sel>` is a name, `Prefix*`, `all`, `npc`, `actor`, `tag:x`,
`faction:x` or `squad:x`.

| Area | Commands |
|---|---|
| Characters | `egg`, `spawn <prefix> [count] [template] [seed]`, `copy <name> <prefix> <count> [vary]`, `duplicate`, `template save|names|skins|kits`, `remove`, `list`, `status` |
| Skins | PNG skins: open a character, press **Choose a skin PNG...** on the Identity tab, pick a file from `.minecraft/stagecraft_skins/` or drop a 64x64 .png onto the screen. On a server you can also put PNGs in `<world>/stagecraft/skins/` and use `set <who> skin file:<name>`. `skins` lists them. Name a file `..._slim.png` for slim arms. A player name still works as a skin. |
| Settings | `set <sel> <key> <value>` with mode, temperament, capability, difficulty, mood, intensity, style, role, faction, squad, tag, target, skin, name, health, damage, defense, speed, courage, personality, goals, relationship, dialogue, death, respawndelay, targetlost, outofbounds, custom.reaction/aim/strafe/block/crit/retreat |
| Kits | `kit save|apply|delete`, `menu <name>` (edit inventory) |
| Groups | `group <name> faction|squad`, `group <name> set leader|enemy|ally|tag|kit|style|difficulty|mood|morale|weight|onbroken|reactionspeed|order|plan|formation|objective|death` |
| Orders | `order <sel> <ORDER>`, `call charge|hold|fall_back|protect|regroup|attack|stop <sel>`, `tagrule <tag> <ORDER>` |
| Recording | `control`, `release`, `record start|stop|preview`, `track ...`, `clip save|apply|append`, `undo`, `redo` |
| Playback | `/start`, `pause`, `resume`, `stop`, `restart`, `reset`, `setstart`, `seek`, `speed` |
| Direction | `cue`, `script`, `phase`, `mark`, `zone`, `wave`, `combo`, `react`, `gesture`, `disarm`, `handoff`, `look`, `say`, `mood`, `subtitle`, `music`, `reveal`, `slowmo` |
| Cameras | `camera key|orbit|follow|lookat|play|stop|free`, `cut`, `markers`, `rehearse` |
| Saving | `scene save|load|list`, `take save|load|list <name> [note]`, `continuity`, `cleanup` |
| World | `config friendlyfire|cinematic|blockdamage|onstop|onleave|ondeath|death|targetlost|outofbounds|duringrecording|stopkey|maxbots`, `bounds`, `captureblocks` |

**When orders conflict**, the first that applies wins: low-health retreat tag, then the character's own
order, squad order, faction order, crowd zone, tag rules, idle.

**Reset** restores the positions, items, moods, orders, targets, tags and group settings from your last
`setstart`, or from the last `/start`. Blocks are restored only inside `bounds` after `captureblocks`
(or `setstart`), and that block snapshot lasts until the server stops.

## Example scenes

`examples/duel.txt` and `examples/gate-battle.txt`. Type each line with a `/`. Both are run by the
automated tests.

## What has been tested

Run automatically on every change, on a real 1.21.1 server or client (GitHub Actions):

- Egg spawn stays idle; the character is a real player in the player list; `data`, `tp` and `@a` work on it.
- Two factions fight after `/start`; cues fire; reset brings everyone back healed.
- Record an Actor, move, change inventory, emote and speak; stop with sneak + swap; replay.
- Record a second Actor while the first plays; take save and load; same end point on a retake.
- Track editing, keyframes, clips; cues, scripts, zones, combos; explosion block protection.
- 50 characters recorded at once; respawn and remove on death; reset after removal; save and reload of project data.
- A real client loads the **built JAR**, opens every screen and tab and presses their buttons with no rejected commands.

### Other mods

| Mod | Version tested | Result |
|---|---|---|
| Carpet | 1.4.147 | Loads together; screen self-test passes |
| Carpet PvP | 1.2.0 | Loads together; screen self-test passes (its mod id is `carpet`, so do not install it alongside Carpet) |
| BBS | 2.5-1.21.1 (identical to the supplied file) | Loads together; screen self-test passes |
| HeroBot | none | No 1.21.1 Fabric build on Modrinth; not tested |
| VexBot | none | No 1.21.1 Fabric build on Modrinth; not tested |

The supplied Carpet and VexBot files are for 1.21.11 and will not load on 1.21.1.
"Loads together" does not mean their features were exercised with Stagecraft's: for example, Carpet's
`/player` bots were not mixed into a scene, and Stagecraft does not read or write BBS films.

### Performance (GitHub's build machine, flat world, no other players)

| Load | Average server tick |
|---|---|
| 10 active characters | 0.5 to 2.4 ms |
| 50 | 1.5 to 5 ms |
| 100 | 2.4 to 8 ms |
| 200 | 2.9 to 11 ms |
| Recording 50 at once | about 2 to 2.5 ms |
| Playing back 50 tracks | about 1 ms |

A tick has 50 ms. These are short runs (under 10 seconds each) and do not include the cost of drawing the
characters on your computer, which will likely be the real limit. The default cap is 200
(`config maxbots`); a batch over the cap is refused with a message and nothing is spawned.
200 was the largest tested.

## Not tested yet

Check these yourself before relying on them in a shoot:

- Two or more real people connected at once, over LAN or to a dedicated server.
- How fights, emotes, camera paths, orbit and follow shots **look**. Tests check state, not appearance.
- Bow, crossbow, trident, mace and shield styles individually, and items from other mods.
- Nether and End scenes.
- Player-name skins (they need the server to reach Mojang). PNG skins were tested in one client only.
- Morale, objectives and battle plans during a live battle (the rules themselves are unit tested).
- The disconnect and server-shutdown hooks themselves (the leave handling they call is tested).

## Limits

- Recorded Actors follow their recorded path exactly. They do not steer around new obstacles; use
  `/stage rehearse` to find blocked paths.
- Replayed attacks and block use act on the world as it is now, so a changed scene can play out differently.
- Fights run by NPC behaviour include chance and will not repeat shot for shot. Record them if you need that.
- Sitting, custom poses and custom animations are not included: emotes are vanilla-style head, arm,
  crouch and pose movements.
- The timeline shows one row per recorded track, the first two groups, cues and camera cuts.

## Build

`./gradlew build` produces `build/libs/`. `./gradlew runGametest` runs the server tests.
