# Specialty SMP (Fabric 1.21.11)

**Status: never compiled or run in Minecraft.** Only the point rules were tested. Expect some build errors.

## Build
Upload this folder to a GitHub repository (include the hidden `.github` folder), open the Actions tab,
and download the `specialty-smp-jar` artifact. Or, with JDK 21 and Gradle 9.2.1: `gradle build`.
If the build fails, send the error log back.

## Install
Fabric server 1.21.11, Fabric Loader 0.18.1+, Fabric API, then the jar in `mods/`. Players need no client mod.
Data is saved in `<world>/specialtysmp.json`.

## Commands
Operator:
- `/specialty start` - start the season (5 minute grace)
- `/specialty add <player> <specialty> <1-5>`
- `/specialty remove <player> <specialty> <1-5>`
- `/specialty relic give <player> <relic>` - each relic is issued once
- `/specialty relic reset <relic>` - allow a lost relic to be issued again

Players:
- `/specialty info`
- `/specialty fuse <a> <b>` and `/specialty choose <specialty>`
- `/specialty trident <effect>` (permanent; one slot at Trident 4, one at 5)
- `/specialty infuse` - Mace 5: Density mace in hand, Breach book in off hand

## Known limits
- Elytra flight speed is a server-side nudge and may feel jerky. A smooth version needs a client mod.
- Cart perks count only for carts you placed by clicking a rail. Dispenser carts have no owner.
- The 10-minute pair limit, cooldowns and grace timer reset on server restart.
- Stormstep kills move no points (armor is not a specialty).
- God gear house rules (weekly events, location reveals) are not automated.
