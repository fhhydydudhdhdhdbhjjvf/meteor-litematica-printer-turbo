# Meteor Litematica Printer — Turbo Fork (Minecraft 1.21.1)

A high-speed Meteor Client addon for Litematica schematic printing, ported to **Minecraft 1.21.1 / Fabric** with:

- **30+ blocks per second** default speed (tunable up to ~120+ b/s)
- **Air-place bug fixes** — the previous version sent an invalid `interactBlock` packet when placing into air with no adjacent block, which servers silently rejected. Fixed now.
- **Turbo mode** — multiple placement passes per tick.
- **Live blocks/second HUD** — shown as the module's info string (`XX.X b/s`).

## Requirements

- Minecraft **1.21.1** (Fabric)
- Fabric Loader `>= 0.16.5`
- [Meteor Client](https://meteorclient.com/) `0.5.8` (the 1.21.1 build)
- [Litematica](https://github.com/sakura-ryoko/litematica) (Sakura Ryoko 1.21 port) + [MaLiLib](https://github.com/sakura-ryoko/malilib)
- Fabric API

## Installation

1. Download `meteor-litematica-printer-1.5.0-speed.jar` from the [Releases](../../releases) page.
2. Drop it into your `.minecraft/mods/` folder alongside Meteor Client, Fabric API, Litematica and MaLiLib.
3. Launch Minecraft with the Fabric 1.21.1 profile.
4. In Meteor, open the **Printer** category and enable `litematica-printer`.

## How to hit 30+ blocks/second

Default settings already target 30+ b/s. If your server or client is slower:

| Setting | Recommended | Effect |
|---|---|---|
| `blocks-per-tick` | 6 – 20 | Direct multiplier of placement rate |
| `printing-delay` | 0 | Run every game tick |
| `turbo-mode` | ✅ on | Enables multi-pass scheduling |
| `render-passes` | 3 – 8 | Multiplies placements per tick again |
| `printing-range` | 5 – 6 | More candidate blocks visible per iteration |

At 20 TPS: `blocks-per-tick × 20` = theoretical maximum blocks/second. Actual rate depends on server anti-cheat, ping and item availability.

## What was fixed vs. the original 1.21 code

1. **Air-place logic**: `MyUtils.place()` now checks whether a valid neighbour exists for the wanted side. If yes → normal server-safe placement against the neighbour. If no → client-side ghost placement (creative or hacked servers only). Previously it always faked a hit on the target block itself, which vanilla servers rejected.
2. **Placement decision tree**: the ambiguous `airPlace && placeThroughWall || ...` chain in `Printer.onTick` has been rewritten with explicit `if / else if` branches — no more operator-precedence surprises.
3. **Budget-based placement**: instead of hardcoded `bpt` breaking out, we compute `bpt × render-passes` per tick.
4. **Live BPS counter** exposed as `getInfoString()`.
5. **Ported to 1.21.1** — updated Yarn mappings, Loader, Java 21, `expand` inputs in `processResources`, Meteor 0.5.8 release dep.

## Building locally

```bash
./gradlew build
```

Output: `build/libs/meteor-litematica-printer-1.5.0-speed.jar`

## License

MIT — same as the upstream project.
