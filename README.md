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
    /specialty combine <s1> <s2>            any two mastered (Level 5) specialties - no need to master all six
    /specialty withdraw <style> [amount]    turn points into tradeable items (right-click to redeem; not while combat tagged)
    /specialty assign <player> <style>      (admin) choose a player's starting specialty for their first join (name can be someone who hasn't joined yet)
    /specialty elytra                       (Elytra L5) open the elytra slot menu
    /specialty list [page]                  everyone's levels (online players in green, gold = mastered)
    /specialty check <player>               one player's levels and selection
    /specialty split [style]                leave combo, keep one
    /specialty ultimate [style]             activate (specify the style when in a combo)
    /specialty add <player> <style> <n>     admin (permission level: game master)
    /specialty remove <player> <style> <n>  admin

Ultimates by gesture: crouch + left-click while holding the weapon (TNT minecart item for Cart).
Spear: crouch + left-click OR crouch + right-click while holding a spear.
Spear Lunge (Spear L2+): a normal left-click jab with a Lunge spear launches you along your full aim, so aiming up or down lunges up or down. Tune `spearLungeSpeed`.
Elytra: crouch while airborne. Aim at a player, or at the ground/a block if nobody is in your sights.

Admin-only extras:

    /specialty kit <style> set       save YOUR current inventory (enchantments kept) as that specialty's starter kit
    /specialty kit <style> show      list what the kit contains
    /specialty kit <style> give [p]  give the kit to yourself or another player
    /specialty kit <style> reset     go back to the simple list in config/specialtysmp.json
    /specialty grace                 (everyone) show the grace status
    /specialty grace start [minutes] start a grace period now (default length from the config)
    /specialty grace stop            end it immediately
    /specialty grace set <minutes>   change the default grace length (saved to the config; 0 = no grace on a fresh world)

During grace: players cannot hit each other, no kill points, no damaging ultimates, and (with
`lockNetherDuringGrace`, on by default) nobody can enter the Nether; players already there are sent back.
When it ends, everyone gets a chat announcement.

Custom kits are stored in `config/specialtysmp-kits.json`.

## Design decisions and limits you should know about

- Trident removed as requested. Numbers: 1 Sword, 2 Axe, 3 Cart, 4 Mace, 5 Spear, 6 Elytra.
- Perks are cumulative: level 3 includes the level 1 and 2 perks.
- Ultimate cooldowns use your level table (360/300/240/180/120/60 s). Your perk text gives the same numbers for levels 1-5.
- Dive Bomb breaks blocks and creates fire, as you asked; this overrides the earlier "ultimates must not damage blocks" rule for that one ultimate only. Radius is charged-creeper size (power 6) and is configurable.
- Cart perk "stack TNT minecarts to 2": implemented by giving the stacks in your inventory a per-stack max size of 2 while the perk is active.
- Elytra L5 elytra slot: vanilla's inventory screen can't get a new slot without a client mod, so `/specialty elytra` opens a one-slot menu instead. Put an elytra in it (only elytra fit). Jump in the air wearing a chestplate and the stored elytra is swapped on for the glide and the chestplate is parked in the slot, then swapped back when you land. It is saved with your data, survives logout/death, and falls back to an elytra in your inventory if the slot is empty.
- Cart L5 "Flame crossbow": the crossbow you hold really gets the Flame enchantment (shown on the item), and arrows are also ignited as a backup. It is removed again when you put it away or lose the perk.
- Cart attribution (who exploded a minecart) is best effort: flint and steel / punching is tracked exactly; burning-arrow explosions credit the most recent shooter nearby.
- Enchantment perks are **real enchantments**, visible in the item's tooltip: Sword/Axe level 4 (+1 Sharpness, max VI), Mace level 1 (+1 Density, max VI), Mace level 5 (Density and Breach together) and Cart level 4 (leggings get Protection II and Blast Protection IV; higher levels you already have are kept). They are applied to the item you hold (leggings: worn) and taken off again when you stop holding it, open a chest/anvil, log out, die or drop it, so they can never be kept or combined into an item. Mace level 5: whichever of Density/Breach your mace lacks is added at a matching level (Density max V, Breach max IV), because vanilla enchanting never allows both on one item.
- Elytra L5 armored glide: the server swaps your chestplate with an elytra from your inventory when you press jump midair, and swaps back on landing. While gliding you receive half the chestplate's armor.
- Elytra speed multipliers are approximations (slightly reduced air drag). Tune with `elytraSpeedL2-L4`.
- Combat tag: 30 s after hitting or being hit by another player (`combatTagSeconds`) - melee swings, spear jabs, arrows and ultimates all count. While tagged, everyone can hold at most 8 fireworks; players with Elytra selected can hold 16 (24 at Elytra level 3+, 32 at level 5). Every player also has a 5 second cooldown between firework uses (`fireworkCooldownSeconds`); extra fireworks are dropped with a pickup delay and you cannot restock. Disable with `enforceElytraFireworkCap`.
- **Please check this rule:** you wrote that during combat "non elytra users can use elytra". I read it as "can't": while combat tagged, players who do not have Elytra selected cannot glide. If you meant the opposite, set `blockElytraForNonUsersInCombat` to `false` in the config.
- Spear left-click: the spear's jab is a separate packet in 1.21.11, which is now also detected, so crouch + left-click works with spears (crouch + right-click still works too). The level 1 double-jump dash now pushes for several ticks and, with a Lunge spear at level 2, follows your aim up or down.
- Spear ultimate is now **Explosion Dash**: a blast at your feet launches you forward, you hit everything you touch (4 hearts, Slowness III 20 s), and a second explosion at the end of the dash hits everyone nearby. Explosions never break blocks. Tune `lancer*` in the config.
- Blade Flurry hits everyone in a cone; the "spin" is shown with sweep particles (the camera cannot be rotated smoothly from the server).
- Crouch + left-click is ignored when aiming at a block with no creature in front of you, so chopping or mining with a weapon does not waste ultimates. `/specialty ultimate` always works.
- Kill credit: Elytra within 15 s overrides the final hit's style. Arrow kills have no style and award nothing.
- Grace timer counts only while the server runs and is saved every 10 seconds.
- Cooldowns use real time and keep counting while the server is off.
