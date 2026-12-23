# Nerva Event

[![Release](https://github.com/vanes430/nervaevent/actions/workflows/release.yml/badge.svg)](https://github.com/vanes430/nervaevent/actions/workflows/release.yml)
![Java 21](https://img.shields.io/badge/Java-21-orange)
![Paper 1.21.11](https://img.shields.io/badge/Paper-1.21.11-blue)

**Nerva Event** is a Minecraft **Paper 1.21.11** minigame suite built as a multi-module Gradle project. A shared core library plugin (`EventCore`) provides the event lifecycle, world management, registration flow, UI/audio services, and winner persistence, while individual minigame plugins plug into it as first-class game modules.

## Overview

- **Shared core (`EventCore`)** — single supported API surface (`com.github.vanes430.eventcore.EventCore`) for registration, countdowns, world lifecycle, borders, boss bars, scoreboards, titles, sounds, killfeed, spectator revive, chunk generation, location queues, firework shows, and winner tracking.
- **Modular minigames** — `PvPBattleground`, `RisingLava`, `CaptureTheFlag`, and `Pacman` each register handlers with `EventCore` and ship as independent plugin JARs.
- **Event lifecycle** — admins open registration for a minigame, players register with `/event daftar`, admins close registration and start the event, and `EventCore` runs a 10-second start countdown (frozen at 3 seconds until the minigame reports ready) before handing control to the minigame.
- **Automated releases** — every push to `main` touching `.java`, `.kts`, or `.yml` files triggers the GitHub Actions `Release` workflow, which builds all modules and publishes `dist/*.jar` as a versioned GitHub Release (`v0.1.0-build.<N>`).

## Architecture

```mermaid
flowchart TD
    EC["EventCore<br/>Core Library Plugin"]

    PB["PvPBattleground<br/>Team PvP Minigame"]
    RL["RisingLava<br/>Solo Survival Minigame"]
    CTF["CaptureTheFlag<br/>Team Flag Minigame"]
    PM["Pacman<br/>Solo Arcade Minigame"]

    EC --> PB
    EC --> RL
    EC --> CTF
    EC --> PM

    subgraph EXT["Required Server Plugins"]
        W["Worlds"]
        FAWE["FastAsyncWorldEdit"]
        PAPI["PlaceholderAPI"]
        CH["Chunky"]
        TAB["TAB"]
    end

    subgraph EXT2["Minigame Dependencies"]
        PE["packetevents"]
        FG["Floodgate (optional)"]
    end

    W --> EC
    FAWE --> EC
    PAPI --> EC
    CH --> EC
    TAB --> EC
    PE --> PB
    PE --> PM
    PE --> CTF
    FG -. "softdepend" .-> PB
```

## Modules

| Module | Plugin Name | Role | Highlights | Dependencies |
| --- | --- | --- | --- | --- |
| `eventcore` | `EventCore` | Shared core library | Event lifecycle, `WorldManager`, `RegistrationManager`, `EventEffectsService`, `EventDeathReviveService`, `EventTabBossBar`, `EventTabScoreboardService`, `WinnerService`, config parsers | `Worlds`, `FastAsyncWorldEdit`, `PlaceholderAPI`, `Chunky`, `TAB` |
| `pvpbattleground` | `PvPBattleGround` | Team PvP minigame | 3-player teams, chainmail starter kit, shrinking border, 1x revive with 3s spectator countdown, PacketEvents teammate glow, Floodgate spectator support | `EventCore`, `packetevents` (`Floodgate`, `TAB` softdepend) |
| `risinglava` | `RisingLava` | Solo survival minigame | Phase 1 gathering, Phase 2 alternating lava/border stages, 1x revive, sudden death, centralized killfeed | `EventCore` (`TAB` softdepend) |
| `capturetheflag` | `CaptureTheFlag` | Team flag-capture minigame | Teams of 3, full Diamond PvP Kit, 3 flag sessions (`3×3×4` zone) with 30-frame waving `TextDisplay` hologram, manual loot drops, 2x revive, PacketEvents teammate glow | `EventCore`, `packetevents` |
| `pacman` | `Pacman` | Solo Slither.io-style minigame | Template arena (`arena-template`), `SNOWBALL` pellets (150–300), Slither.io `mass -> SCALE` curve, PDC eater stick, 2x revive, PacketEvents per-viewer RED edible glow + Top 5 glow, vanilla sprint trail, TAB scoreboard | `EventCore`, `packetevents` |

## Requirements

- **Java 21** (toolchain enforced by Gradle)
- **Paper 1.21.11** (`paper-api 1.21.11-R0.1-SNAPSHOT`)
- **Required server plugins**
  - `Worlds` (3.12.x)
  - `FastAsyncWorldEdit` (FAWE 2.16.x)
  - `PlaceholderAPI` (2.11.x)
  - `Chunky` (1.4.x)
  - `TAB` (6.3.x API)
  - `packetevents` (required by `PvPBattleground`, `Pacman`, and `CaptureTheFlag`)
- **Optional**
  - `Floodgate` (soft dependency for `PvPBattleground` spectators)
  - `EssentialsX` (`plugins/Essentials/spawn.yml` is read for lobby spawn fallback when present)

## Quick Build

```bash
./gradlew build --no-daemon --console=plain
```

Built plugin JARs are collected into `dist/`:

- `dist/EventCore-*.jar`
- `dist/PvPBattleGround-*.jar`
- `dist/RisingLava-*.jar`
- `dist/Pacman-*.jar`
- `dist/CaptureTheFlag-*.jar`

Pass `-PpluginVersion=0.1.0-build.<N>` to stamp a specific release version into the JAR names and `plugin.yml` files.

## CI/CD & Releases

The `.github/workflows/release.yml` workflow runs on:

- **Push to `main`** when any `**.java`, `**.kts`, or `**.yml` file changes
- **Manual dispatch** with an optional `base_version` input (default `0.1.0`)

It computes the next build number from existing `v<base_version>-build.*` tags, builds with `./gradlew build -PpluginVersion=0.1.0-build.<N>`, and creates a GitHub Release tagged `v0.1.0-build.<N>` containing all `dist/*.jar` artifacts.

## Event Lifecycle (at a glance)

1. `/admineventcore openpendaftaran <minigame>` — opens registration and announces it.
2. `/event daftar` — players register for the active event.
3. `/admineventcore closependaftaran` — closes registration.
4. `/admineventcore start` — validates registered players, runs the minigame's start handler, and starts the 10-second countdown (frozen at 3 until the minigame reports ready).
5. Minigame runs; winners are recorded to `plugins/EventCore/winners.yml`.
6. `/admineventcore resetpendaftaran` — resets state, clears UI, and invokes the minigame reset handler.

## Documentation Navigation

| Document | Description |
| --- | --- |
| [Architecture & EventCore API](docs/architecture.md) | Shared services, static facades, lifecycle, config, and message keys |
| [PvPBattleground Guide](docs/pvpbattleground.md) | Full gameplay, team, border, revive, glow, audio, and config guide |
| [RisingLava Guide](docs/risinglava.md) | Full phase, lava/border, revive, killfeed, and config guide |
| [Pacman Guide](docs/pacman.md) | Full Slither.io-style mass/scale, food pellets, eating combat, PacketEvents glow, and config guide |
| [Capture The Flag Guide](docs/capturetheflag.md) | Full teams-of-3, Diamond PvP Kit, 3-session flag zone, animated hologram, and config guide |
| [Commands & Permissions](docs/commands-and-permissions.md) | Every command, subcommand, usage, permission, and tab completion |
| [Development & Release CI/CD](docs/development-and-release.md) | Local builds, Javadocs, versioning, and GitHub Actions release workflow |
