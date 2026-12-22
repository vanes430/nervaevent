[← README](../README.md) | [Architecture & EventCore API](architecture.md) | **PvPBattleground** | [RisingLava](risinglava.md) | [Commands & Permissions](commands-and-permissions.md) | [Development & Release](development-and-release.md)

---

# PvPBattleground

`PvPBattleground` is the team-based PvP minigame of the **Nerva Event** suite. Registered players are formed into teams (default size **3**, minimum **9** online players), dropped into a freshly generated arena with a stone-tier starter kit and full chainmail armor, and fight while a world border shrinks in discrete steps. Every player has **one automatic revive** with a 3-second spectator countdown and a totem pop, teammates glow through walls via PacketEvents, and the last team standing is recorded on a top-3 podium.

- **Plugin name:** `PvPBattleGround` (`plugin.yml`)
- **Main class:** `com.github.vanes430.pvpbattleground.PvPBattleGroundPlugin`
- **Dependencies:** `depend: [EventCore, packetevents]`, `softdepend: [Floodgate, TAB]`
- **Commands:** none of its own — it contributes the `/event team` and `/event spectator` subcommands through `EventCore` (see [Commands & Permissions](commands-and-permissions.md))

## Gameplay Loop

```mermaid
flowchart TD
    A["Admin: /admineventcore openpendaftaran pvpbattleground"] --> B["Players: /event daftar"]
    B --> C["Voluntary teams: /event team open | join | leave | list"]
    C --> D["Admin: closependaftaran then start"]
    D --> E["Start handler: formTeams + recreate world + random arena center"]
    E --> F["Chunky pre-generation + location queue (1 spawn per team)"]
    F --> G["EventCore 10s countdown (frozen at 3 until isArenaReady)"]
    G --> H["Session start: teleport teams, starter kit, 3s spawn invulnerability"]
    H --> I["Border shrinks 500 to 50 over 300s in 30 steps (10s per step)"]
    I --> J["PvP + friendly fire off + teammate glow + border damage"]
    J --> K{"Player dies"}
    K -->|"first death and revive enabled"| L["3s spectator revive + totem pop near living teammate"]
    L --> J
    K -->|"revive used or disabled"| M["Permanent elimination (spectator mode)"]
    M --> N{"Team has 0 alive and no pending revive?"}
    N -->|"yes"| O["Team eliminated: ENTITY_ENDER_DRAGON_GROWL + broadcast"]
    O --> P{"Teams left"}
    P -->|"1"| Q["Winner: top-3 podium, winners.yml, fireworks in lobby"]
    P -->|"0"| R["Event failed: reset registration"]
```

### Match preparation (before the countdown)

When the admin starts the event, `PvPBattleGroundPlugin.preparePvPBattlegroundWorld()` runs as the `EventCore` start handler:

1. **Team formation** — `PvPBattlegroundTeamService.formTeams(onlineRegistered)` locks teams and builds the final roster: voluntary teams are topped up with unassigned registered players, and any remaining players are grouped into random teams of `team.size`. Team names are sequential numbers (`1`, `2`, `3`, …) reused as teams disband; each team gets the next color from the 8-color palette (`RED`, `BLUE`, `GREEN`, `YELLOW`, `AQUA`, `LIGHT_PURPLE`, `GOLD`, `DARK_GREEN`).
2. **Fresh world** — the previous `world.name` world is deleted and recreated as a `WorldKind.NORMAL` world (the `eventcore:flat_forest` preset provided by EventCore).
3. **Random arena center** — `arena.center-min`..`arena.center-max` (default `2000`..`3000`) picks `centerX` and `centerZ`.
4. **Arena world setup** — `EventCore.configureArenaWorld(...)` applies the initial border size, warning distance/time, and arena rules (difficulty `NORMAL`, PvP enabled, natural regeneration enabled, `keepInventory` off, vanilla border damage disabled so `border.damage` is authoritative).
5. **Chunky pre-generation** — a `square` region of radius `arena.radius` is generated in the background (`region` pattern).
6. **Location queue** — one spawn location per team is queued (`queueMin = 0`, target size = team count) and `world.created` is broadcast.

The `EventCore` 10-second countdown pauses at **3** until `isArenaReady()` returns true: the world is loaded, Chunky is finished (`EventCore.isChunkGenerationRunning` is false), and the location queue holds at least one location per team.

### Session start (countdown reaches 0)

`PvPBattlegroundSession.start(players)`:

- Sets state to `RUNNING`, resets scoreboard/combat/spectator state, and registers every online registered member of each team (empty teams are marked eliminated up front).
- Applies `[Team] Name` colored display names and broadcasts `game.started.chat`, `game.started.title` / `game.started.subtitle`, and the `sounds.start` cue.
- Polls one queued spawn location per team and spreads members around it with `TEAM_SPAWN_OFFSETS` (9 offsets: `(0,0)`, `(±2,0)`, `(0,±2)`, `(±2,±2)`) so a 3-player team never stacks on one block.
- Teleports each player asynchronously, prepares them (`SURVIVAL`, health 20, food 20, fire/fall reset), gives the starter kit, and grants `game.respawn-invulnerability-seconds` (default **3s**) of invulnerability via `EventInvulnerabilityTracker`.
- Starts `BorderController`, `PvPBattlegroundCombatService` (spectate task every 10 ticks + border damage task), `PvPBattlegroundTeamGlowService`, and `PvPBattlegroundScoreboardService`.

## Registration & Teams

- **Register:** `/event daftar` while registration is open (`registration.open.*` messages).
- **Team commands** (registered by `PvPBattlegroundTeamCommandService` under `/event team`; player-only, registration required):
  - `/event team open` — creates a new team with the smallest free numeric name; you become the leader.
  - `/event team join <team number>` — joins an existing team if it has room (`team.size`).
  - `/event team leave` — leaves your team; if you were the leader, leadership passes to another member (`team.leader-changed`), and an empty team is disbanded.
  - `/event team list` — lists all teams with `(size/max)` and member names, plus the count of registered players without a team.
- **Locking:** teams are locked as soon as preparation begins (`team.locked` for any later team command).
- **Auto-fill:** at preparation, voluntary teams that are not full are filled randomly from unassigned registered players; the rest are grouped into random teams of `team.size`.
- **Quit during registration:** `PvPBattlegroundListener.onPlayerQuit` removes the player from their team and hands leadership to an online member if needed.
- **Offline members:** members who are offline at start are skipped; if a team ends up with no online participants it is marked eliminated immediately.

## Starter Kit

Configured under `starter-kit.items` and given with `EventCore.giveStarterKit(player, items, true)` — the inventory is cleared first and armor pieces are **auto-equipped** (`true`). Default loadout:

| Category | Items |
| --- | --- |
| Stone tools | `STONE_SWORD` ×1, `STONE_PICKAXE` ×1, `STONE_AXE` ×1, `STONE_SHOVEL` ×1 |
| Chainmail armor (auto-equipped) | `CHAINMAIL_HELMET` ×1, `CHAINMAIL_CHESTPLATE` ×1, `CHAINMAIL_LEGGINGS` ×1, `CHAINMAIL_BOOTS` ×1 |
| Survival logistics | `BREAD` ×16, `OAK_PLANKS` ×64, `COBBLESTONE` ×64, `TORCH` ×16 |

The same kit is re-given on every automatic revive (`session.plugin().giveStarterKit(player)`), after restoring health and food to full.

## Teammate-Only Glowing (PacketEvents)

`PvPBattlegroundTeamGlowService` makes living teammates visible through walls **only to each other**, without ever sending a real glowing state to enemies or spectators.

- **Mechanism:** a `PacketListenerAbstract` at `PacketListenerPriority.NORMAL` hooks `PacketType.Play.Server.ENTITY_METADATA` (`onPacketSend`). It looks up the target entity ID in `targetsByEntityId` (entity ID ↔ UUID tracking) and the viewer's `GlowState`.
- **Rule:** `teammate = viewer != target && viewer.online && viewer.alive && target.online && target.alive && viewer.team == target.team`. For teammates, the entity flags byte (metadata index `0`) gets the `GLOWING` bit (`0x40`) set; for everyone else, the bit is stripped. Modified packets are re-encoded with `event.markForReEncode(true)`.
- **Lifecycle:** `start()` registers the listener and calls `refreshAll()`; `refreshPlayer(player)` updates one player's state; `clearPlayerGlow(player)` removes glow when a player dies, is eliminated, or quits (`handlePlayerQuit`); `stop()` unregisters and clears state on session end/abort.
- **Fallback:** if `PacketEvents.getAPI()` is unavailable (plugin missing or failed), the service logs a warning and disables glow for the session — the game still runs normally.
- **Requirement:** `packetevents` is a hard `depend` in `plugin.yml`, so the plugin will not enable without it.

## Border Shrink (`BorderController`)

The arena border shrinks from `arena.border-initial-size` (default **500**) to `arena.border-final-size` (default **50**) over `arena.border-shrink-seconds` (default **300s**) in `arena.border-steps` (default **30**) **instant steps**.

- **Step timing:** `stepTicks = max(1, shrinkSeconds * 20 / borderSteps)` → with defaults `300 × 20 / 30 = 200 ticks` = **10 seconds per step**. Each step calls `PvPBattlegroundArenaService.stepBorderShrink(world, centerX, centerZ, completedSteps, borderSteps)`, which sets the border radius linearly from `initial/2` to `final/2` (with defaults each step shrinks the diameter by 15 blocks: 500 → 485 → … → 50).
- **Boss bar:** each step shows the `game.bossbar.border` countdown bar for `stepSeconds` via `EventCore.showTabCountdownBossBar(..., "border", ...)` when `tab.enabled && tab.bossbar-enabled`, otherwise `EventCore.showCountdownBossBar(...)` (Bukkit fallback). The bar is hidden during the step application and re-shown for the next step.
- **Countdown ticks:** `EventCore.scheduleCountdownTicks(..., stepSeconds, 3, Sound.BLOCK_NOTE_BLOCK_PLING, 0.45f, session::isRunning)` plays the last 3 seconds of each step. The step start plays `sounds.border-countdown` (`BLOCK_NOTE_BLOCK_HAT`, 0.7f / 1.1f) and each applied step plays `sounds.border-shrink` (`BLOCK_BEACON_DEACTIVATE`, 0.6f / 0.85f).
- **Final border:** a task at `totalTicks` applies the exact final size (`applyFinalBorderSize`), removes the bar, broadcasts `game.border.final` with `<size>`, and plays `sounds.border-final` (`BLOCK_ANVIL_LAND`, 0.65f / 0.9f). If `border-shrink-seconds` is `0`, the final size is applied immediately and the final broadcast fires right away.
- **Border damage:** `PvPBattlegroundCombatService` runs `applyBorderDamage` every `border.damage-interval-ticks` (default 20 ticks). Living participants outside `world.getWorldBorder().isInside(...)` receive the action bar `game.border.outside` and `border.damage` (default **4.0**) damage, recorded with cause `BORDER` for the killfeed. Vanilla `WORLD_BORDER` damage events are cancelled so the configured number is the only border damage.
- **Border values are diameters:** `border-initial-size` / `border-final-size` are WorldBorder sizes (diameter), so the effective radius is half (`500 → 250`, `50 → 25`). `arena.radius` is clamped to `border-initial-size / 2` for pre-generation and the location queue.

## Revive & Spectating

### One automatic revive per player

`PvPBattlegroundCombatService.handlePlayerDeath` cancels the death event, resets the player (`EventCore.resetPlayerOnCancelledDeath`), records the death location, credits the killer's kill count, plays kill effects (`EventCore.playKillEffects` with `sounds.kill` and optional `effects.lightning-on-kill`), marks the participant dead, clears their glow, and broadcasts the killfeed (`effects.killfeed`, via `EventCore.broadcastKillFeed` with cause keys `player` / `border` / `other`).

If `revive.enabled` is true and the player has not used their revive yet:

1. `markReviveUsed` and `startAutoReviveCountdown` put the player into `SPECTATOR` mode and begin spectating a random living teammate.
2. `EventCore.executeSpectatorRevive(...)` runs the countdown for `EventCore.getDefaultReviveCountdownSeconds()` (default **3 seconds**, from EventCore `config.yml` `revive.countdown-seconds`):
   - Titles `game.revive.countdown-title` / `game.revive.countdown-subtitle` with `<seconds>`.
   - Totem pop: `EntityEffect.PROTECTED_FROM_DEATH` plus the `sounds.respawned` sound (`ITEM_TOTEM_USE`) when the countdown completes.
   - Countdown ticks via EventCore's `scheduleCountdownTicks` (note block pling with rising pitch).
3. On completion, `resolveAutoReviveLocation` picks a safe spot: near a random living teammate within `revive.spawn-radius` (default 3, clamped 1–8) when `revive.spawn-near-teammate` is true, otherwise the team's spawn location or a safe arena location; the result is validated against the current border and snapped to the highest safe block.
4. The player is healed to 20 health / 20 food, receives a fresh starter kit, is marked revived, has glow refreshed, gets `game.respawn-invulnerability-seconds` of invulnerability, receives `game.revive.used`, and scoreboards update.
5. If the revive fails or is cancelled (session ended, player offline, or teleport failure), the player is eliminated permanently.

If revive is disabled or already used, the player is eliminated permanently. A team is eliminated when it has **0 alive members and no pending auto-revive** (`hasPendingAutoRevive`); the team elimination broadcasts `game.eliminated.team-broadcast` (`<team>`, `<teams_left>`) and plays `sounds.eliminated` (`ENTITY_ENDER_DRAGON_GROWL`) to all online players.

### Spectating while dead or eliminated

When `spectate.enabled` is true, `updateSpectators()` runs every 10 ticks: dead (pending revive) and eliminated players are held in `SPECTATOR` mode and follow a random living teammate (`player.setSpectatorTarget(target)`). The action bar shows `game.spectate.target` (`<player>`, `<x>`, `<y>`, `<z>` of the target) or `game.spectate.self` with their own coordinates when no living teammate exists. Eliminated players who rejoin mid-match are put into spectator mode and teleported back to their last known location.

### Outer spectators (`/event spectator`)

`SpectatorManager` and `PvPBattlegroundSpectatorCommandService` implement `/event spectator [join|leave]` for non-participants:

- Requires a running session, `spectator.enabled: true`, and a free slot under `spectator.max-count` (default **10**).
- Participants and registered players cannot spectate (`game.spectator.already-in-event`).
- On join, the spectator is placed in `SPECTATOR` mode and teleported to a random living participant (`game.spectator.joined`, `game.spectator.target`).
- **Floodgate/Bedrock:** `spectator.allow-floodgate` (default `false`) denies Bedrock players; `spectator.require-floodgate` (default `true`) disables `/event spectator` entirely when Floodgate is absent or its API fails (`game.spectator.floodgate-required`, and the subcommand is hidden from `/event`).
- `/event spectator leave` returns the spectator to the lobby (`game.spectator.left`).

## Audio Design

All sounds are Bukkit `Sound` enum names configured under `sounds.*` and played through `EventCore.playSound` (which applies EventCore's volume multiplier):

| Config key | Default | When it plays |
| --- | --- | --- |
| `sounds.start` | `ENTITY_PLAYER_LEVELUP` | Match starts |
| `sounds.kill` | `ENTITY_EXPERIENCE_ORB_PICKUP` | Kill effects (`EventCore.playKillEffects`, 0.9f / 1.3f) |
| `sounds.eliminated` | `ENTITY_ENDER_DRAGON_GROWL` | Team elimination (played to all online players, 0.55f / 1.0f) |
| `sounds.respawned` | `ITEM_TOTEM_USE` | Revive totem pop |
| `sounds.border-countdown` | `BLOCK_NOTE_BLOCK_HAT` | Start of each border step countdown (0.7f / 1.1f) |
| `sounds.border-shrink` | `BLOCK_BEACON_DEACTIVATE` | Each applied border step (0.6f / 0.85f) |
| `sounds.border-final` | `BLOCK_ANVIL_LAND` | Border reaches final size (0.65f / 0.9f) |
| `sounds.win` | `UI_TOAST_CHALLENGE_COMPLETE` | Winners on match end (0.9f / 1.0f) |
| `sounds.lose` | `ENTITY_WITHER_DEATH` | Losing teams on match end / event failed (0.5f / 0.9f) |

Additionally, the last 3 seconds of every border countdown play `BLOCK_NOTE_BLOCK_PLING` (EventCore `scheduleCountdownTicks`, pitch curve rising from 1.1 to 1.4), and the revive countdown uses the same tick cue.

## Scoreboard & Placeholders

`PvPBattlegroundScoreboardService` renders a per-player sidebar through `EventTabScoreboardService` (TAB API) when `tab.enabled && tab.scoreboard-enabled` and TAB is available, otherwise through EventCore's Bukkit scoreboard.

- **Title:** `game.scoreboard.title`.
- **Base lines:** `game.scoreboard.line-1` … `line-7` with placeholders `<team>`, `<alive>`, `<teams_left>`, `<kills>`, `<revive>` (`Tersedia (1x)` / `Habis` from `game.revive.available` / `game.revive.unavailable`), `<border>` (current border size rounded up), plus EventCore's `%eventcore_time_wib%`.
- **Team lines:** when `scoreboard.show-teams` is true, up to `scoreboard.max-teams-shown` (1–8, default 8) lines are appended from `game.scoreboard.team-line-1` … `team-line-8`. Each line defaults to `%pvpbattleground_team_line_<n>%`, resolved by a PlaceholderAPI expansion registered under the identifier `pvpbattleground` (`team_line_1`..`team_line_8`). The format comes from `game.scoreboard.team-line` (`<team_color><team_name> <gray>(<alive>/<total> hidup)</gray>`) or `game.scoreboard.team-line-eliminated` (`<team_color><team_name> <red>(gugur)</red>`).
- **Updates:** event-driven (`updateScoreboards()` on death, revive, elimination, team wipe, start, end) plus a periodic refresh task.

## Winner Podium & Match Recording

When `scheduleEndCheck()` sees **1 team left**, `endSuccess(winner)` runs:

1. State becomes `ENDED`, session tasks stop, and a match ID is generated (`EventCore.newMatchId()`).
2. **Ranking** — the winner is 1st; the last eliminated team is 2nd; the second-to-last eliminated team is 3rd (from `registry.getEliminatedTeamOrder()`).
3. **Recording** — `recordWinners(ranking)` calls `EventCore.recordWinner(EventMinigame.PVPBATTLEGROUND, uuid, name, rank, "team", matchId, team.getName())` for **every member** of the top 3 teams, including offline members resolved via `Bukkit.getOfflinePlayer`. Records persist in EventCore's `winners.yml` and are listed with `/admineventcore winners pvpbattleground`.
4. **Announcements** — `game.winner.chat` with `<first>`, `<second>`, `<third>` (`Team (members)`), title `game.winner.title` / `game.winner.subtitle` with `<team>`.
5. **Sounds** — winners hear `sounds.win` (0.9f / 1.0f), everyone else hears `sounds.lose` (0.5f / 0.9f).
6. **Cleanup** — `finishAndCleanup()` teleports all players in the arena world to the lobby asynchronously, finalizes them at the lobby, deletes the arena world after teleports complete, and calls `EventCore.resetRegistration()`.
7. **Fireworks** — `PvPBattlegroundFireworkService` starts a lobby firework show via `EventCore.startFireworkShow(...)` using `fireworks.*` (`enabled`, `duration-seconds`, `interval-ticks`, `count-per-spawn`, `radius`, `min-power`, `max-power`).

If **0 teams remain** (everyone eliminated, e.g. all teams wiped simultaneously), `endFailed()` broadcasts `game.failed.chat`, titles `game.failed.title` / `game.failed.subtitle`, plays `sounds.lose`, and cleans up without recording winners. `abort()` (plugin disable or `/admineventcore resetpendaftaran`) stops tasks, removes boss bars, teleports players to the lobby, and deletes the arena world.

## Configuration Reference (`plugins/PvPBattleGround/config.yml`)

| Key | Default | Description |
| --- | --- | --- |
| `world.name` | `pvpbattleground` | Arena world name (deleted and recreated every start) |
| `minimum-players` | `9` | Minimum online registered players required to start |
| `team.size` | `3` | Players per team |
| `team.max-name-length` | `16` | Legacy compatibility key; team names are numeric |
| `starter-kit.items` | stone tools + chainmail + bread/planks/cobblestone/torches | Items given on spawn and revive (inventory cleared; armor auto-equipped) |
| `registration.bossbar-color` | `GREEN` | Registration boss bar color |
| `bossbar.border-color` | `GREEN` | Border countdown boss bar color |
| `scoreboard.title` | `<green><bold>PvPBattleGround` | Sidebar title (MiniMessage) |
| `scoreboard.lines` | title + `%eventcore_time_wib%` | Base sidebar lines |
| `scoreboard.show-teams` | `true` | Append per-team status lines |
| `scoreboard.max-teams-shown` | `8` | Max team lines (clamped 1–8) |
| `game.respawn-invulnerability-seconds` | `3` | Invulnerability after spawn and revive |
| `revive.enabled` | `true` | One automatic revive per player |
| `revive.spawn-near-teammate` | `true` | Revive near a living teammate |
| `revive.spawn-radius` | `3` | Random offset radius around the teammate (clamped 1–8) |
| `spectate.enabled` | `true` | Dead/eliminated players spectate living teammates |
| `spectator.enabled` | `true` | Allow `/event spectator` for non-participants |
| `spectator.max-count` | `10` | Maximum outer spectators |
| `spectator.allow-floodgate` | `false` | Allow Bedrock (Floodgate) players as spectators |
| `spectator.require-floodgate` | `true` | Disable `/event spectator` when Floodgate is unavailable |
| `arena.center-min` / `arena.center-max` | `2000` / `3000` | Random arena center range |
| `arena.radius` | `250` | Pre-generation radius and location queue square (clamped to `border-initial-size / 2`) |
| `arena.border-initial-size` | `500` | Initial border diameter |
| `arena.border-final-size` | `50` | Final border diameter |
| `arena.border-shrink-seconds` | `300` | Total shrink duration (0 = apply final immediately) |
| `arena.border-steps` | `30` | Number of instant shrink steps (default 10s per step) |
| `arena.border-warning-distance` | `5` | Vanilla border warning distance |
| `arena.border-warning-time-seconds` | `15` | Vanilla border warning time |
| `border.damage` | `4.0` | Damage per interval outside the border |
| `border.damage-interval-ticks` | `20` | Damage interval (20 ticks = 1s) |
| `effects.killfeed` | `true` | Broadcast killfeed messages on death |
| `effects.lightning-on-kill` | `true` | Cosmetic lightning at death location on a kill |
| `sounds.*` | see Audio Design | All sound cues |
| `fireworks.*` | `enabled: true`, 30s, 15-tick interval, 2 per spawn, radius 6.0, power 1–2 | Lobby firework show |
| `tab.enabled` | `true` | Use TAB integration when available |
| `tab.scoreboard-enabled` | `true` | Use TAB-API sidebar (falls back to Bukkit) |
| `tab.bossbar-enabled` | `true` | Use TAB-API boss bar (falls back to Bukkit) |

> **Note:** `revive.spawn-radius` is clamped to `1..8`, `scoreboard.max-teams-shown` to `1..8`, and `arena.radius` to `min(configured, border-initial-size / 2)`. If `border-final-size > border-initial-size`, a warning is logged and the final size is set to the initial size.

## Messages (`plugins/PvPBattleGround/messages.yml`)

All text uses MiniMessage. Key groups:

| Group | Keys |
| --- | --- |
| Plugin | `enabled`, `disabled`, `world.created` |
| Registration | `registration.open.*` (`chat`, `title`, `subtitle`, `bossbar`), `registration.close.*`, `registration.scoreboard.*`, `registration.start.*` |
| Teams | `team.usage`, `team.unknown-subcommand`, `team.not-registered`, `team.locked`, `team.already-in-team`, `team.not-in-team`, `team.team-not-found`, `team.team-full`, `team.created`, `team.joined`, `team.left`, `team.leader-changed`, `team.list.*` |
| Match | `game.started.*`, `game.bossbar.border`, `game.scoreboard.*`, `game.border.outside`, `game.border.final` |
| Revive | `game.revive.countdown-title`, `game.revive.countdown-subtitle`, `game.revive.available`, `game.revive.unavailable`, `game.revive.used`, `game.revive.used-title`, `game.revive.used-subtitle` |
| Spectating | `game.spectate.target`, `game.spectate.self`; `game.spectator.*` (`joined`, `target`, `no-target`, `already-in-event`, `event-not-running`, `left`, `disabled`, `full`, `not-spectating`, `floodgate-denied`, `floodgate-required`, `teleport-failed`, `usage`) |
| Elimination & end | `game.eliminated.chat`, `game.eliminated.team-broadcast`, `game.winner.chat`, `game.winner.title`, `game.winner.subtitle`, `game.failed.chat`, `game.failed.title`, `game.failed.subtitle` |

Killfeed text itself lives in EventCore `messages.yml`: `killfeed.player` (`<victim> dibunuh oleh <killer>`), `killfeed.border` (`<victim> mati terkena border`), `killfeed.other`.

## Architecture & Class Map

All classes live under `com.github.vanes430.pvpbattleground`, grouped by category sub-package (only the entry class stays at the root):

| Package | Class | Responsibility |
| --- | --- | --- |
| root | `PvPBattleGroundPlugin` | Lifecycle, config/messages, EventCore hooks, world preparation, subcommand registration |
| `session/` | `PvPBattlegroundSession` | Match state machine, start/end/abort, cleanup, winner recording, firework trigger |
| `combat/` | `PvPBattlegroundCombatService` | Thin facade over combat, revive/spectate, and damage handling (public delegates keep call sites unchanged) |
| `combat/` | `ReviveSpectateService` | Pending auto-revive task tracking, `executeAutoRevive`, `resolveAutoReviveLocation`, teammate spectate-follow + action bar helpers |
| `combat/` | `DamageHandler` | `handleEntityDamage`, `handleFriendlyFire`, `applyBorderDamage`, `resolveAttacker`, and `prepareAlivePlayer` |
| `combat/` | `PvPBattlegroundTeamGlowService` | PacketEvents `ENTITY_METADATA` listener for teammate-only glow |
| `combat/` | `PvPBattlegroundParticipantRegistry` | Participants, alive/eliminated counts, team elimination order, lobby finalization |
| `arena/` | `BorderController` | Border shrink schedule, boss bars, countdown ticks, final border broadcast |
| `arena/` | `PvPBattlegroundArenaService` | Arena world config, border steps, safe locations, spawn spreading |
| `team/` | `PvPBattlegroundTeamService` / `PvPBattlegroundTeam` | Voluntary teams, auto-fill/random formation, colors, locking |
| `team/` | `PvPBattlegroundTeamCommandService` | `/event team open\|join\|leave\|list` |
| `spectator/` | `PvPBattlegroundSpectatorCommandService` / `SpectatorManager` | `/event spectator [join\|leave]` and Floodgate checks |
| `ui/` | `PvPBattlegroundScoreboardService` | TAB/Bukkit sidebar and `pvpbattleground` team-line PlaceholderAPI expansion |
| `ui/` | `PvPBattlegroundAudienceService` | Sound helpers, killfeed, team elimination broadcast |
| `effects/` | `PvPBattlegroundFireworkService` | Lobby firework show |
| `config/` | `PvPBattlegroundSettings` | Typed config parsing with defaults and warnings |
| `listener/` | `PvPBattlegroundListener` | Bukkit event forwarding to the active session |

## Tips & Troubleshooting

- **Event will not start / countdown stuck at 3:** the world must be loaded, Chunky must finish pre-generation, and the location queue must hold one location per team. Check the console for Chunky or `Worlds` errors and ensure `arena.radius` fits inside `border-initial-size / 2`.
- **No teammate glow:** confirm `packetevents` is installed and enabled; the plugin logs `PacketEvents is unavailable; PvPBattleground team glow is disabled.` if the API cannot be reached.
- **`/event spectator` missing or denied:** with `spectator.require-floodgate: true` (default) the subcommand is hidden unless Floodgate is installed and its API responds. Set `require-floodgate: false` to allow Java-only spectators, and `allow-floodgate: true` if Bedrock players should spectate.
- **Team lines missing on the scoreboard:** they rely on the `pvpbattleground` PlaceholderAPI expansion (`%pvpbattleground_team_line_<n>%`) and `scoreboard.show-teams: true`; with more teams than `max-teams-shown` (max 8), extra teams are not listed.
- **Border feels too fast/slow:** adjust `arena.border-shrink-seconds` and `arena.border-steps` together — step interval is `shrink-seconds / steps` seconds (default `300 / 30 = 10s`). Set `border-shrink-seconds: 0` to start at the final size.
- **TAB not used:** TAB integration only activates when `tab.enabled`, `tab.scoreboard-enabled` / `tab.bossbar-enabled` are true **and** TAB itself is installed with its own scoreboard/bossbar features enabled; otherwise EventCore's Bukkit fallbacks are used automatically.

---

[← README](../README.md) | [Architecture & EventCore API](architecture.md) | **PvPBattleground** | [RisingLava](risinglava.md) | [Commands & Permissions](commands-and-permissions.md) | [Development & Release](development-and-release.md)
