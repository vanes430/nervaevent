[← README](../README.md) | [Architecture & EventCore API](architecture.md) | [PvPBattleground](pvpbattleground.md) | [RisingLava](risinglava.md) | **Commands & Permissions** | [Development & Release](development-and-release.md)

---

# Commands & Permissions

All commands in **Nerva Event** are registered programmatically through `EventCore`'s `CommandManager` (Paper Brigadier). No plugin ships a `commands:` block in its `plugin.yml`.

- `/admineventcore` is owned by `EventCore` and requires the `eventcore.admin` permission.
- `/event` is owned by `EventCore` and is available to all players; minigames contribute subcommands via `EventCore.registerEventSubcommand(...)`.
- `RisingLava` registers no standalone commands.
- `PvPBattleground` contributes the `/event team` and `/event spectator` subcommands.

## `/admineventcore`

**Permission:** `eventcore.admin`  
**Description:** EventCore admin command  
**Aliases:** none

| Subcommand | Usage | Description | Tab Completion |
| --- | --- | --- | --- |
| `openpendaftaran` | `/admineventcore openpendaftaran <minigame>` | Opens registration for the given minigame and announces it | Installed minigame names: `risinglava`, `pacman`, `capturetheflag`, `pvpbattleground` |
| `closependaftaran` | `/admineventcore closependaftaran` | Closes open registration | — |
| `start` | `/admineventcore start` | Starts the event. Requires registration to be closed, registered players online, and minimum players met. Runs the minigame start handler, then the 10-second countdown (frozen at 3s until ready) | — |
| `resetpendaftaran` | `/admineventcore resetpendaftaran` | Resets registration like a fresh restart: cancels countdown, clears active minigame/players, removes boss bars/scoreboards, and calls the minigame reset handler | — |
| `winners` | `/admineventcore winners <minigame>` | Lists recorded winners grouped by match for the given minigame, capped to the latest **10 matches** (chronological order, newest last) with a `winners.limited` note when older matches exist | Minigame command names: `risinglava`, `pacman`, `capturetheflag`, `pvpbattleground` |

Usage note for `winners`: the `<minigame>` argument uses the minigame command name (`risinglava`, `pacman`, `capturetheflag`, `pvpbattleground`). Invalid usage returns `/admineventcore winners <minigame>`.

## `/event`

**Permission:** none (all players)  
**Description:** EventCore player command  
**Aliases:** none

| Subcommand | Usage | Description | Player-only | Tab Completion |
| --- | --- | --- | --- | --- |
| `daftar` | `/event daftar` | Registers for the currently open event. Sends `registration.daftar-success`, `registration.not-open`, or `registration.already-registered` | Yes | — |
| `help` | `/event help` | Shows the help list (event status, player status, sections for registration/team/spectator/other) | No | — |
| `team` | `/event team <open\|join\|leave\|list>` | Team management contributed by `PvPBattleground` | Yes | `open`, `join`, `leave`, `list`; team numbers for `join` |
| `spectator` | `/event spectator [join\|leave]` | Outer spectator mode contributed by `PvPBattleground` | Yes | `join`, `leave` |

### `/event team` (contributed by `PvPBattleground`)

| Subcommand | Usage | Description |
| --- | --- | --- |
| `open` | `/event team open` | Creates a new team using the smallest unused team number; creator becomes leader |
| `join` | `/event team join <nomor tim>` | Joins an existing team (max `team.size`, default 3) |
| `leave` | `/event team leave` | Leaves the current team; leader is transferred if needed |
| `list` | `/event team list` | Lists all teams with members and unassigned count |

### `/event spectator` (contributed by `PvPBattleground`)

Availability is gated by `!spectator.require-floodgate || Floodgate available`.

| Subcommand | Usage | Description |
| --- | --- | --- |
| `join` (or no argument) | `/event spectator` / `/event spectator join` | Joins as an outer spectator: random alive target, `SPECTATOR` mode, async teleport |
| `leave` | `/event spectator leave` | Leaves spectator mode and returns to the lobby |

## Permissions

| Permission | Default | Grants | Notes |
| --- | --- | --- | --- |
| `eventcore.admin` | Not explicitly set in code (assign via your permissions plugin; typically OP) | `/admineventcore` and all subcommands | Checked via `hasPermission("eventcore.admin")` |
| *(none)* | Everyone | `/event`, `/event daftar`, `/event help`, `/event team *`, `/event spectator *` | Player-only checks apply to `daftar`, `team`, and `spectator`; `help` is console-safe |

## Message Keys

Command feedback uses `command-messages.yml` in `EventCore`:

- `command.no-permission`
- `command.player-only`
- `command.usage`
- `command.unknown-subcommand`
- `command.invalid-number`
- `command.player-not-found`
- `command.cooldown`

Minigame-specific responses use each plugin's `messages.yml` (MiniMessage, key-only) and internal placeholders such as `%eventcore_time_wib%`, `%eventcore_player_name%`, `%eventcore_active_event%`, and `%eventcore_registered_count%`.

---

[← README](../README.md) | [Architecture & EventCore API](architecture.md) | [PvPBattleground](pvpbattleground.md) | [RisingLava](risinglava.md) | **Commands & Permissions** | [Development & Release](development-and-release.md)
