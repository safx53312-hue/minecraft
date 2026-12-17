# Specialty SMP (Fabric 1.21.11)

Six specialties (Sword, Axe, Cart, Mace, Spear, Elytra) with levels 0-5, ultimates, perks,
combos, kill credit, grace period and a cooldown action bar. Trident and bow are not included.

**Status:** compiles and builds on GitHub Actions (branch `specialty-smp-v2`; the jar is published under the release tag `specialty-smp-v2-latest`). It has not been tested in a live game yet, so please report anything that misbehaves.

## Build

Requirements: JDK 21, Gradle 9.2+ (or let IntelliJ import the project), internet access.

    cd specialty-smp
    gradle wrapper --gradle-version 9.2.0     # once, creates ./gradlew
    ./gradlew build                            # Windows: gradlew.bat build

The jar appears in `build/libs/specialty-smp-1.0.0.jar` (not the `-sources` jar).

Versions used: Minecraft 1.21.11, Fabric Loader 0.18.1, Fabric API 0.141.3+1.21.11, Loom 1.14, Mojang mappings.

If the build prints compile errors, they will be Minecraft API name differences in 1.21.11. Send me the
error list and I will fix them. Files most likely to need touching: `Perks.java`, `Ultimates.java`,
`SpecialtyCommands.java`, and the three mixins.

## Install

1. Put the jar and Fabric API (0.141.3+1.21.11) in the server's `mods/` folder.
2. Start the server once. `config/specialtysmp.json` is created.
3. Edit the config and restart to change balance values.
4. After startup, search `logs/latest.log` for `specialtysmp` and for `Mixin` warnings. A mixin that
   failed to apply is non-fatal, but its feature (perk damage bonuses, left-click ultimates, Axe recharge) stays off.

Saved data: `<world>/specialtysmp/data.json` (levels, selection, combos, cooldowns, grace timer).
Clients do not need the mod.

## Commands

    /specialty                              status: levels, selection, ultimate cooldowns
    /specialty select <style>               sword|axe|cart|mace|spear|elytra or 1-6
    /specialty combine <s1> <s2>            both must be Level 5
    /specialty split [style]                leave combo, keep one
    /specialty ultimate [style]             activate (specify the style when in a combo)
    /specialty add <player> <style> <n>     admin (permission level: game master)
    /specialty remove <player> <style> <n>  admin

Ultimates by gesture: crouch + left-click while holding the weapon (TNT minecart item for Cart).
Spear: crouch + left-click OR crouch + right-click while holding a spear.
Elytra: crouch while airborne. Aim at a player, or at the ground/a block if nobody is in your sights.

Admin-only extras:

    /specialty kit <style> set       save YOUR current inventory (enchantments kept) as that specialty's starter kit
    /specialty kit <style> show      list what the kit contains
    /specialty kit <style> give [p]  give the kit to yourself or another player
    /specialty kit <style> reset     go back to the simple list in config/specialtysmp.json
    /specialty grace [minutes|off]   show, set or end the PvP grace period (handy for testing)

Custom kits are stored in `config/specialtysmp-kits.json`.

## Design decisions and limits you should know about

- Trident removed as requested. Numbers: 1 Sword, 2 Axe, 3 Cart, 4 Mace, 5 Spear, 6 Elytra.
- Perks are cumulative: level 3 includes the level 1 and 2 perks.
- Ultimate cooldowns use your level table (360/300/240/180/120/60 s). Your perk text gives the same numbers for levels 1-5.
- Dive Bomb breaks blocks and creates fire, as you asked; this overrides the earlier "ultimates must not damage blocks" rule for that one ultimate only. Radius is charged-creeper size (power 6) and is configurable.
- Cart perk "stack TNT minecarts to 2": implemented by giving the stacks in your inventory a per-stack max size of 2 while the perk is active.
- Cart L5 "Flame crossbow": arrows from a held crossbow are ignited, rather than adding a Flame enchantment to the item.
- Cart attribution (who exploded a minecart) is best effort: flint and steel / punching is tracked exactly; burning-arrow explosions credit the most recent shooter nearby.
- Mace L5 (Density + Breach together) cannot be done per player, because enchantment exclusivity is data-driven and global.
  Closest option implemented: on normal hits with a mace that has no Breach, Breach (level in config, default 4) is emulated.
- Elytra L5 armored glide: the server swaps your chestplate with an elytra from your inventory when you press jump midair, and swaps back on landing. While gliding you receive half the chestplate's armor.
- Elytra speed multipliers are approximations (slightly reduced air drag). Tune with `elytraSpeedL2-L4`.
- Elytra firework cap: while combat tagged, fireworks above the cap are dropped with a long pickup delay and you cannot restock. Disable with `enforceElytraFireworkCap`.
- Spear ultimate is now **Explosion Dash**: a blast at your feet launches you forward, you hit everything you touch (4 hearts, Slowness III 20 s), and a second explosion at the end of the dash hits everyone nearby. Explosions never break blocks. Tune `lancer*` in the config.
- Blade Flurry hits everyone in a cone; the "spin" is shown with sweep particles (the camera cannot be rotated smoothly from the server).
- Crouch + left-click is ignored when aiming at a block with no creature in front of you, so chopping or mining with a weapon does not waste ultimates. `/specialty ultimate` always works.
- Kill credit: Elytra within 15 s overrides the final hit's style. Arrow kills have no style and award nothing.
- Grace timer counts only while the server runs and is saved every 10 seconds.
- Cooldowns use real time and keep counting while the server is off.
