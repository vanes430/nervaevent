[← README](../README.md) | [Architecture & EventCore API](architecture.md) | [PvPBattleground](pvpbattleground.md) | **RisingLava** | [Commands & Permissions](commands-and-permissions.md) | [Development & Release](development-and-release.md)

---

# RisingLava

`RisingLava` is the solo survival minigame of the **Nerva Event** suite. Players get a short **Phase 1** to gather resources with basic wooden tools while **Haste** speeds up mining, then **Phase 2** alternates **rising lava** and **shrinking border** stages on a live countdown. Anyone caught below the next lava level is warned and then eliminated instantly when the lava rises; the last player standing wins a top-3 podium with chat, title, action bar, and lobby fireworks.

- **Plugin name:** `RisingLava` (`plugin.yml`)
- **Main class:** `com.github.vanes430.risinglava.RisingLavaPlugin`
- **Dependencies:** `depend: [EventCore]`, `softdepend: [TAB]`
- **Commands:** none of its own — the event is driven by `/admineventcore` and players register with `/event daftar` (see [Commands & Permissions](commands-and-permissions.md))

## Gameplay Loop

```mermaid
flowchart TD
    A["Admin: /admineventcore openpendaftaran risinglava"] --> B["Players: /event daftar"]
    B --> C["Admin: closependaftaran then start"]
    C --> D["Start handler: recreate world + random arena center"]
    D --> E["Chunky pre-generation + location queue (1 per player + reserve)"]
    E --> F["EventCore 10s countdown (frozen at 3 until isArenaReady)"]
    F --> G["Phase 1: 300s gathering, Haste, wooden tools, starter kit"]
    G --> H["60s warning, then 5-4-3-2-1 countdown"]
    H --> I["Phase 1 end: anyone below lavaStartY is eliminated (LAVA)"]
    I --> J["Transition: 5s"]
    J --> K["Phase 2: alternating stages every 10s"]
    K --> L["Lava stage: FAWE fills square arena up to next Y; below = instant elimination"]
    K --> M["Border stage: world border shrinks one step"]
    L --> K
    M --> K
    K --> N{"All lava and border steps done"}
    N --> O["Sudden death: lava +1 block per stage, ends after grace-seconds"]
    N --> P{"1 player alive"}
    P --> Q["Winner: top-3 podium, winners.yml, fireworks, action bar"]
    O --> Q
```

### Match preparation (before the countdown)

When the admin starts the event, `RisingLavaPlugin.prepareRisingLavaWorld()` runs as the `EventCore` start handler:

1. **Fresh world** — the previous `world.name` world is deleted and recreated as a `WorldKind.NORMAL` world (`eventcore:flat_forest` preset from EventCore).
2. **Random arena center** — `arena.center-min`..`arena.center-max` (default `2000`..`3000`).
3. **Arena world setup** — `EventCore.configureArenaWorld(...)` applies the initial border size, warning distance/time, and arena rules (difficulty `NORMAL`, PvP enabled, natural regeneration enabled, `keepInventory` off, vanilla border damage disabled).
4. **Chunky pre-generation** — a `square` region of radius `arena.radius` (default 300) is generated in the background.
5. **Location queue** — one spawn location per online registered player, plus a reserve of `LOCATION_RESERVE_SIZE = 10` extra locations, is queued (`queueMin = onlineRegisteredPlayers`). The reserve feeds revives after the initial spawns are consumed.
6. `world.created` is broadcast.

The `EventCore` 10-second countdown pauses at **3** until `isArenaReady()` returns true: Chunky is finished and the location queue holds at least `onlineRegisteredPlayers` locations.

### Session start (countdown reaches 0)

`RisingLavaSession.start(players)`:

- Sets state to `PHASE1`, resets scoreboard/respawn/hazard/registry state, and registers all players.
- Computes `lavaStartY` once, before polling the queue: the lowest queued location's Y (or the highest block at the arena center + 1), minus `lava.start-offset-below-pool` (default 3), clamped to `[world.getMinHeight(), lava.max-y]`.
- Broadcasts `game.phase1.started-chat` with `<minutes>` (`phase1-seconds / 60`), shows scoreboards, and teleports each player to a polled location with the starter kit.
- Prepares each player: `SURVIVAL`, potion effects cleared, health/food/saturation full, fire/fall reset, and **Haste** (`buffs.haste-amplifier` 1, `buffs.haste-duration-ticks` 1200, ambient/particles off, icon on). A renewal task re-applies Haste every `buffs.haste-renew-ticks` (default 800 ticks = 40s).
- If the location queue is empty, that player is eliminated with cause `OTHER`; if `teleportAsync` fails, the player is eliminated with cause `OTHER`.
- Plays `sounds.phase1-start`, starts the Phase 1 timer, buff renewal, hazard damage tasks, and `scheduleEndCheck()`.

## Phase 1 — Gathering

- **Duration:** `game.phase1-seconds` (default **300s** = 5 minutes), tracked by `RisingLavaPhaseController.startPhase1Timer()`.
- **Boss bar (Bar 1):** `game.bossbar.phase1` countdown in `bossbar.phase1-color` (default `YELLOW`), via `EventCore.showTabCountdownBossBar(..., "phase1", ...)` when `tab.enabled && tab.bossbar-enabled`, otherwise `EventCore.showCountdownBossBar(...)`.
- **60-second warning:** at 60s remaining, each online participant receives chat `game.phase1.minute-warning`, title `game.phase1.minute-warning-title` / `game.phase1.minute-warning-subtitle`, and the `sounds.phase1-warning` sound.
- **Final 5 seconds:** at 5, 4, 3, 2, 1 seconds, chat `game.phase1.countdown-chat` (`<seconds>`), title `game.phase1.countdown-title` / `game.phase1.countdown-subtitle`, and `sounds.phase1-countdown` at pitch `1.0 / 1.1 / 1.2 / 1.35 / 1.5`.
- **Starter kit:** `starter-kit.items` given with `EventCore.giveStarterKit(player, items, false)` — inventory cleared, **no** auto-armor:

| Item | Amount |
| --- | --- |
| `OAK_PLANKS` | 64 |
| `BREAD` | 64 |
| `WOODEN_SWORD` | 1 |
| `WOODEN_PICKAXE` | 1 |
| `WOODEN_AXE` | 1 |
| `WOODEN_SHOVEL` | 1 |

- **Furnace speed:** `FurnaceStartSmeltEvent` in the arena world for a normal `FURNACE` sets `totalCookTime` to `furnace.total-cook-time-ticks` (default **20** ticks = 1 second), making smelting effectively instant.
- **Portals:** `PlayerPortalEvent` is cancelled inside the arena world.

### End of Phase 1

When the timer hits 0, `startPhase1EndCheck()` runs on the main thread. Every online participant with `location.y < lavaStartY` is eliminated with cause `LAVA` (and announced). Then `beginTransition()`:

- State becomes `TRANSITION`, scoreboards update, and Bar 1 is removed.
- Living players receive title `game.transition.title` / `game.transition.subtitle` with `<seconds>` and the `BLOCK_BELL_USE` sound (0.7f / 1.0f).
- After `game.transition-seconds` (default **5s**; `0` starts Phase 2 immediately), `beginPhase2()` runs.

## Phase 2 — Alternating Lava & Border Stages

`beginPhase2()` sets state to `PHASE2`, updates scoreboards, broadcasts `game.phase2.started-chat`, shows title `game.phase2.started-title` / `game.phase2.started-subtitle`, and plays `sounds.phase2-start`.

### Step math

The stage interval is `stageSeconds = max(1, game.stage-seconds)` (default **10s**). Lava and border steps **alternate** every stage, so each element's steps are `2 × stageSeconds` apart:

```
lavaSteps   = max(1, lava.rise-seconds     / (2 × stageSeconds))   // 600 / 20 = 30
borderSteps = max(1, arena.border-shrink-seconds / (2 × stageSeconds)) // 600 / 20 = 30
```

With defaults there are **30 lava steps** and **30 border steps**, alternating for `(30 + 30) × 10s = 600s` of Phase 2.

### Boss bars (`PhaseBossBarService`)

| Bar | Key | Color | Behavior |
| --- | --- | --- | --- |
| Bar 1 (Phase 1) | `game.bossbar.phase1` | `bossbar.phase1-color` (YELLOW) | Countdown for Phase 1 |
| Bar 2 (Phase 2 running) | `game.bossbar.phase2-running` | `bossbar.phase2-color` (RED) | Static full bar for the whole of Phase 2 |
| Bar 3 (Lava countdown) | `game.bossbar.phase2-lava` | always `RED` | Counts down `stage-seconds` before a lava step |
| Bar 4 (Border countdown) | `game.bossbar.phase2-border` | always `YELLOW` | Counts down `stage-seconds` before a border step |

`PhaseBossBarService` owns the Phase 1 bar, the `RisingLavaPhase2BossBars` group, and the Phase 2 countdown task list. Each bar prefers `EventCore.showTabCountdownBossBar` / `showTabStaticBossBar` (TAB roles `"phase1"`, `"phase2-running"`, `"phase2-countdown"`) when `tab.enabled && tab.bossbar-enabled`, and falls back to EventCore's Bukkit boss bars otherwise. Players who rejoin are added to all active bars (`addPlayerToBossBars`); quits remove them (`removePlayerFromBossBars`).

### Stage cycle

`startPhase2Countdowns(...)` runs a repeating task every `stageTicks`:

1. Hide the previous countdown bar (`hidePhase2Countdown()`).
2. **If the stage is lava:**
   - First, `showPhase2Countdown(true, stageSeconds)` warns every living player with `y < lavaRiser.getNextLavaY()`: chat `game.phase2.climb-warning` (`<y>`), title `game.phase2.climb-warning-title` / `game.phase2.climb-warning-subtitle`, and `BLOCK_BELL_USE` (0.8f / 1.2f). Then Bar 3 is shown and `sounds.lava-countdown` plays.
   - At the end of the stage, `lavaRiser.stepLava()` queues the FAWE fill; if accepted, `eliminatePlayersBelowCurrentLava()` eliminates living players with `y < lavaRiser.getCurrentLavaY()` (cause `LAVA`, announced) and `sounds.lava-rise` plays.
3. **If the stage is border:**
   - `showPhase2Countdown(false, stageSeconds)` shows Bar 4 and plays `sounds.border-countdown`.
   - At the end of the stage, `arenaService.stepBorderShrink(world, borderStep, borderSteps)` sets the border radius linearly from `border-initial-size / 2` to `border-final-size / 2` (default 600 → 100 diameter, 30 steps) and `sounds.border-shrink` plays.
4. `nextPhase2Element(prefer, lavaRemaining, borderRemaining)` picks the next element (alternating, skipping any element whose steps are exhausted). While a stage countdown runs, `EventCore.scheduleCountdownTicks(..., stageSeconds, 3, BLOCK_NOTE_BLOCK_PLING, 0.45f, guard)` plays the last 3 seconds and the bar progress advances.

### Rising lava (`RisingLavaLavaRiser`)

- **Region:** a square from `center ± arena.radius` (`minX..maxX`, `minZ..maxZ`), filled with `Material.LAVA` via `EventCore.fillRegion(cornerA, cornerB, Material.LAVA)` (FAWE `//set`).
- **Start level:** `startY = lavaStartY`; `filledY` starts at `startY - 1`. Each step's target is `startY + floor((maxY - startY) × step / totalSteps)` (linear over `lava.rise-seconds`), capped at `lava.max-y` (default 200).
- **One fill at a time:** a step requested while a fill is still running increments `pendingSteps`; when the running fill completes, the accumulated range is filled in one larger region. A fill busy longer than `FILL_TIMEOUT_MILLIS = 10_000 ms` is abandoned by a watchdog so the lava never stalls permanently.
- **Sudden death:** after all scheduled steps, `stepLavaSuddenDeath()` raises the lava **one block per lava stage** above `lava.max-y` up to `world.getMaxHeight() - 1` (`suddenDeathMaxY`). `canStepSuddenDeath()` reports whether more steps remain.
- **Shutdown:** `stop()` marks the riser stopped; `whenIdle()` exposes the in-flight fill future so the world is only deleted after the fill finishes.

### Climb warning & instant elimination

- **Before a lava step:** every living player below the next lava Y gets the climb warning (chat, title, bell sound) described above.
- **After a lava step:** every living player below the new `currentLavaY` is eliminated immediately with cause `LAVA` (no revive in Phase 2) and announced through the killfeed.
- **At the end of Phase 1:** the same check runs against `lavaStartY`, so anyone still underground when Phase 1 ends is eliminated with cause `LAVA`.

## Revive & Spectator Mode

### One revive in Phase 1 / Transition

`RisingLavaRespawnService.handlePlayerDeath` cancels the death event, stores the death location, and resolves the cause (`PLAYER` if a killer exists, otherwise the tracked damage cause `LAVA` / `BORDER` / `OTHER`). A killer increments its kill count. If `effects.killfeed` is true, `EventCore.broadcastKillFeed(...)` broadcasts the death with the matching EventCore key (`player`, `lava`, `border`, `other`). If a killer exists, `EventCore.playKillEffects(deathLocation, killer, true, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.9f, 1.3f)` runs (see below). `EventCore.resetPlayerOnCancelledDeath(player, deathLocation)` resets the player.

`handleDeathOutcome`:

- **Phase 1 or Transition and revive not used:** marks `reviveUsed = true` and `respawnPending = true`, clears pending causes, updates scoreboards, and starts the revive countdown via `EventCore.executeSpectatorRevive(...)`:
  - Countdown: `game.respawn-countdown-seconds` (default **3s**; falls back to `EventCore.getDefaultReviveCountdownSeconds()` if `<= 0`).
  - Titles: `game.respawn.countdown-title` / `game.respawn.countdown-subtitle` (`<seconds>`), then `game.respawn.revived-title` / `game.respawn.revived-subtitle`.
  - Totem pop: `EntityEffect.PROTECTED_FROM_DEATH` plus `sounds.revived` (`ITEM_TOTEM_USE`).
  - Revive location: the next queued location raised **+10 blocks** (so the player does not land inside lava or blocks), or the arena center fallback if the queue is empty.
  - On completion: cancels the task, clears the killfeed flag, gives a fresh starter kit, calls `prepareAlivePlayer` (survival, vitals reset, Haste), grants `game.respawn-invulnerability-seconds` (default **3s**) invulnerability, sends `game.respawn.revived-chat`, and updates scoreboards.
  - On failure: logs a warning and eliminates the player with cause `OTHER`.
- **Phase 2, or revive already used:** eliminated immediately.

### Elimination

`eliminate(...)` marks the participant eliminated, records the elimination order, cancels any pending revive task, and clears invulnerability. If the player is online: stores the last known location, plays `effectsService.playEliminationEffects(loc)` (cosmetic lightning, explosion, soul ring) and `applyEliminationNausea` (NAUSEA 40 ticks) when the cause is not `OTHER`, switches to `SPECTATOR`, removes Haste, and sends `game.eliminated.chat`. If `announce` is true, `RisingLavaAudienceService.broadcastElimination` broadcasts the killfeed (if `effects.killfeed` is enabled and not already broadcast) or falls back to `game.eliminated.broadcast` (`<player>`). `sounds.eliminated` plays, scoreboards update, and `scheduleEndCheck()` runs.

- **Quit during a session:** `handleQuitElimination` cancels the revive task and eliminates the player with cause `OTHER` (no death message).
- **Rejoin after elimination:** `RisingLavaParticipantRegistry.handlePlayerJoin` puts the player in `SPECTATOR` mode at their last known location, restores the scoreboard, and adds them to active boss bars.
- **Spectator mode:** eliminated players remain in the arena world in `SPECTATOR` mode; the scoreboard and boss bars keep updating.

## PvP-Only Kill Lightning & Centralized Killfeed

- **PvP-only lightning:** in `handlePlayerDeath`, lightning is played **only when a killer exists** (`killer != null`) — `EventCore.playKillEffects(deathLocation, killer, true, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.9f, 1.3f)`. Non-PvP deaths (lava, border, fall, etc.) never trigger kill lightning or the kill sound. In contrast, elimination effects (`playEliminationEffects`) are cosmetic and run for any non-`OTHER` elimination cause.
- **Centralized killfeed:** all death/elimination messages go through `EventCore.broadcastKillFeed(audience, victimName, killer, causeKey)` so the wording lives in one place — EventCore `messages.yml`:

| Cause key | EventCore message |
| --- | --- |
| `player` | `<victim> dibunuh oleh <killer>` |
| `lava` | `<victim> terjatuh ke dalam lava` |
| `border` | `<victim> mati terkena border` |
| `other` | `<victim> telah mati` |

`RisingLavaAudienceService.broadcastElimination` avoids double-broadcasting: if the death already broadcast a `PLAYER` / `LAVA` / `BORDER` killfeed entry, the later elimination skips it; otherwise it resolves the killer by name (`Bukkit.getPlayerExact`) or uses the cause key, falling back to `game.eliminated.broadcast` when killfeed is disabled.

## Hazards & Buffs

- **Lava damage:** `RisingLavaHazardService` runs `applyLavaDamage` every `lava.damage-interval-ticks` (default 20 ticks). Living, non-invulnerable players in lava take `lava.damage` (default **10.0**) with a cooldown of `max(50, damage-interval-ticks × 50)` ms. Vanilla `LAVA` damage events are cancelled and replaced by `damageFromLava`, which records cause `LAVA` and shows a floating damage number. This applies to any lava in the arena world (natural or rising).
- **Border damage:** `applyBorderDamage` runs every `border.damage-interval-ticks` (default 20 ticks). Living players outside `world.getWorldBorder().isInside(...)` take `border.damage` (default **10.0**) with cause `BORDER` and a floating damage number. Vanilla `WORLD_BORDER` damage events are cancelled.
- **Invulnerability:** `PlayerBuffService` wraps `EventInvulnerabilityTracker` and blocks all damage during the spawn/revive window (`game.respawn-invulnerability-seconds`, default 3s); `RisingLavaRespawnService` delegates `markInvulnerable` / `isInvulnerable` / `clear` / `clearAll` to it.
- **Haste:** `PlayerBuffService` applies Haste on spawn and revive (`buffs.haste-amplifier` 1 = Haste II, `buffs.haste-duration-ticks` 1200, no particles/ambient), renews it every `buffs.haste-renew-ticks` (default 800 ticks) for all living players via `startBuffRenewal` / `stopBuffRenewal`, and `RisingLavaRespawnService` removes it on elimination and at lobby finalization.
- **Furnace speed:** normal furnaces in the arena world smelt in `furnace.total-cook-time-ticks` (default **20** ticks).
- **Portals:** cancelled in the arena world.

## Visual Effects (`RisingLavaEffectsService`)

All effects are cosmetic and gated by `effects.*`. Particles are only spawned within **32 blocks** of an online participant.

| Feature | Config | Behavior |
| --- | --- | --- |
| Ambient particles | `effects.ambient-particles` | Every 5 ticks in Phase 2: `FLAME` / `SMALL_FLAME` on random lava surface points, `ASH` along border edges, and a 10% chance of a `LAVA` particle; count scaled by `effects.particle-density` |
| Border particles | `effects.border-particles` | Every 10 ticks in Phase 2: `END_ROD` particles along the border edges near participants |
| Fog | `effects.fog` | Every 20 ticks in Phase 2: `DARKNESS` (60 ticks) to living non-spectator participants |
| Storm | `effects.storm` | Sets storm/thunder on the arena world for the Phase 2 duration and clears it on stop (off by default) |
| Elimination effects | `effects.elimination-effects` | Cosmetic lightning, `EXPLOSION_EMITTER`, a 10-particle `SOUL` ring, and 40 ticks of `NAUSEA` |
| Damage numbers | `effects.damage-numbers` | Floating `TextDisplay` above the player (`game.damage-number.lava` / `game.damage-number.border` with `<damage>`), removed after 20 ticks |
| Live scoreboard | `effects.live-scoreboard` | Refreshes scoreboard placeholders every second |

## Scoreboard & Placeholders

`RisingLavaScoreboardService` renders a per-player sidebar through `EventTabScoreboardService` (TAB API) when `tab.enabled && tab.scoreboard-enabled` and TAB is available, otherwise through EventCore's Bukkit scoreboard.

- **Title:** `game.scoreboard.title`.
- **Lines:** `game.scoreboard.line-1` … `line-7` with placeholders `<alive>`, `<eliminated>`, `<revive>` (`Bisa` / `Tidak bisa` from `game.revive.available` / `game.revive.unavailable`), `<kills>`, `<time_to_lava>`, `<time_to_border>`, plus EventCore's `%eventcore_time_wib%`.
- **Time estimates:** `time_to_lava` and `time_to_border` are formatted `m:ss` (or `-` when no steps remain). In Phase 1 they count down to `phase1-seconds + transition-seconds` (+ one or two stages); in Phase 2 they reflect the next lava/border stage (`phase2NextStageAtMillis` and `phase2NextIsLava`).
- **Updates:** event-driven (`updateGameScoreboards()` on phase changes, deaths, revives, eliminations) plus a 1-second task when `effects.live-scoreboard` is true.

## Winner Podium & Match Recording

`scheduleEndCheck()` ends the match when **1 player is alive** (`endSuccess(buildRanking())`) or **0 are alive** (`endFailed()`). `buildRanking()` orders living players by kills descending, then eliminated players from the most recent elimination backwards.

`endSuccess(ranking)`:

1. State becomes `ENDED`, session tasks stop, and `matchId = EventCore.newMatchId()`.
2. **Recording:** `recordWinners(ranking)` records the top 3 via `EventCore.recordWinner(EventMinigame.RISINGLAVA, uuid, name, rank, "solo", matchId, "")`. Records persist in EventCore's `winners.yml` and are listed with `/admineventcore winners risinglava`.
3. **Chat podium:** `game.winner.chat` with `<winner>`, `<second>`, `<third>` (`-` when fewer than 3 players).
4. **Title:** `game.winner.title` / `game.winner.subtitle` with `<winner>`.
5. **Sound:** `sounds.win` (`UI_TOAST_CHALLENGE_COMPLETE`).
6. **Cleanup:** `finishAndCleanup()` teleports all arena-world players to the lobby asynchronously, finalizes them (survival, Haste removed, fire/fall 0, health/food 20, inventory cleared), deletes the arena world after lava fills finish (`phaseController.whenIdle()`) and teleports complete, and calls `EventCore.resetRegistration()`.
7. **Fireworks:** `RisingLavaFireworkService` starts a lobby show via `EventCore.startFireworkShow(...)` using `fireworks.*`.
8. **Action bar podium:** `RisingLavaAudienceService.startWinnerDisplay` sends `game.winner.actionbar` every `winner-display.interval-ticks` (default 20) for `winner-display.duration-seconds` (default 30s) when `winner-display.enabled` is true.

`endFailed()` broadcasts `game.failed.chat`, titles `game.failed.title` / `game.failed.subtitle`, plays `sounds.lose`, and cleans up without recording winners. `abort()` (plugin disable or `/admineventcore resetpendaftaran`) stops fireworks/winner display, cancels timers, teleports everyone to the lobby, and deletes the world after `whenIdle()`.

### Sudden death

When all lava and border steps are exhausted, `scheduleSuddenDeathEnd()` schedules `session.endWithCurrentRanking()` after `lava.sudden-death.grace-seconds` (default **30s**; `0` ends on the next tick). If `lava.sudden-death.enabled` is true and `lavaRiser.canStepSuddenDeath()` is true, Phase 2 switches to sudden death: each stage raises the lava **1 block** above `lava.max-y` (up to the world build limit), eliminating anyone below, until the grace timer ends the match with the current ranking. If the lava reaches the world limit first, the match ends immediately with the current ranking.

## Configuration Reference (`plugins/RisingLava/config.yml`)

| Key | Default | Description |
| --- | --- | --- |
| `world.name` | `risinglava` | Arena world name (deleted and recreated every start) |
| `minimum-players` | `3` | Minimum online registered players required to start |
| `starter-kit.items` | planks 64, bread 64, wooden sword/pickaxe/axe/shovel | Items given on spawn and revive (inventory cleared, no auto-armor) |
| `registration.bossbar-color` | `YELLOW` | Registration boss bar color |
| `bossbar.phase1-color` | `YELLOW` | Bar 1 color |
| `bossbar.phase2-color` | `RED` | Bar 2 color (Bar 3 is always RED, Bar 4 always YELLOW) |
| `scoreboard.title` / `scoreboard.lines` | `<gold><bold>RisingLava` + time | Base sidebar |
| `game.phase1-seconds` | `300` | Phase 1 gathering duration |
| `game.transition-seconds` | `5` | Transition before Phase 2 |
| `game.stage-seconds` | `10` | Duration of each Phase 2 lava/border stage |
| `game.respawn-countdown-seconds` | `3` | Revive countdown (falls back to EventCore default if `<= 0`) |
| `game.respawn-invulnerability-seconds` | `3` | Invulnerability after spawn/revive |
| `arena.center-min` / `arena.center-max` | `2000` / `3000` | Random arena center range |
| `arena.radius` | `300` | Pre-generation radius, location queue square, and lava square half-size |
| `arena.border-initial-size` | `600` | Initial border diameter |
| `arena.border-final-size` | `100` | Final border diameter |
| `arena.border-shrink-seconds` | `600` | Total border shrink duration (30 steps alternating with lava) |
| `arena.border-warning-distance` | `5` | Vanilla border warning distance |
| `arena.border-warning-time-seconds` | `15` | Vanilla border warning time |
| `lava.rise-seconds` | `600` | Total lava rise duration (30 steps alternating with border) |
| `lava.max-y` | `200` | Maximum Y of the scheduled lava rise |
| `lava.start-offset-below-pool` | `3` | Starting lava Y is this many blocks below the lowest queued spawn |
| `lava.damage` | `10.0` | Lava damage per interval |
| `lava.damage-interval-ticks` | `20` | Lava damage interval |
| `lava.sudden-death.enabled` | `true` | Keep raising lava +1 block per stage after the scheduled steps |
| `lava.sudden-death.grace-seconds` | `30` | Delay before ending the match with the current ranking |
| `border.damage` | `10.0` | Border damage per interval |
| `border.damage-interval-ticks` | `20` | Border damage interval |
| `buffs.haste-amplifier` | `1` | Haste amplifier (1 = Haste II) |
| `buffs.haste-duration-ticks` | `1200` | Haste duration (60s) |
| `buffs.haste-renew-ticks` | `800` | Haste renewal interval (40s) |
| `furnace.total-cook-time-ticks` | `20` | Smelt time for normal furnaces in the arena world |
| `fireworks.*` | `enabled: true`, 30s, 15-tick interval, 2 per spawn, radius 6.0, power 1–2 | Lobby firework show |
| `winner-display.enabled` | `true` | Action bar podium after the match |
| `winner-display.duration-seconds` | `30` | Action bar display duration |
| `winner-display.interval-ticks` | `20` | Action bar resend interval |
| `sounds.phase1-start` | `ENTITY_PLAYER_LEVELUP` | Phase 1 begins |
| `sounds.phase1-warning` | `ENTITY_EXPERIENCE_ORB_PICKUP` | 60s remaining in Phase 1 |
| `sounds.phase1-countdown` | `UI_BUTTON_CLICK` | 5..1 second countdown |
| `sounds.phase2-start` | `BLOCK_PORTAL_TRAVEL` | Phase 2 begins |
| `sounds.lava-countdown` | `BLOCK_FIRE_AMBIENT` | Lava stage countdown starts |
| `sounds.lava-rise` | `ENTITY_GENERIC_EXPLODE` | Lava rises one step |
| `sounds.border-countdown` | `BLOCK_NOTE_BLOCK_BASS` | Border stage countdown starts |
| `sounds.border-shrink` | `BLOCK_ANVIL_LAND` | Border shrinks one step |
| `sounds.eliminated` | `ENTITY_PLAYER_DEATH` | Player eliminated |
| `sounds.revived` | `ITEM_TOTEM_USE` | Revive totem pop |
| `sounds.win` | `UI_TOAST_CHALLENGE_COMPLETE` | Match won |
| `sounds.lose` | `ENTITY_WITHER_DEATH` | Event failed |
| `effects.ambient-particles` | `true` | Lava/ash ambient particles in Phase 2 |
| `effects.border-particles` | `true` | `END_ROD` border particles in Phase 2 |
| `effects.particle-density` | `1.0` | Particle count multiplier (0 = none) |
| `effects.elimination-effects` | `true` | Lightning/explosion/soul ring/nausea on elimination |
| `effects.killfeed` | `true` | Broadcast killfeed on death/elimination |
| `effects.damage-numbers` | `true` | Floating `TextDisplay` damage numbers |
| `effects.live-scoreboard` | `true` | Refresh scoreboard every second |
| `effects.storm` | `false` | Storm/thunder during Phase 2 |
| `effects.fog` | `false` | `DARKNESS` fog for living players in Phase 2 |
| `tab.enabled` | `true` | Use TAB integration when available |
| `tab.scoreboard-enabled` | `true` | Use TAB-API sidebar (falls back to Bukkit) |
| `tab.bossbar-enabled` | `true` | Use TAB-API boss bars (falls back to Bukkit) |

> **Note:** `RisingLavaSettings` falls back to `600` seconds if `arena.border-shrink-seconds` or `lava.rise-seconds` is missing from the file, matching the bundled `config.yml`. Both keys are always present in the default file; explicit values win. `stepsFor` guarantees at least 1 step per element.

## Messages (`plugins/RisingLava/messages.yml`)

All text uses MiniMessage. Key groups:

| Group | Keys |
| --- | --- |
| Plugin | `enabled`, `disabled`, `world.created` |
| Registration | `registration.open.*`, `registration.close.*`, `registration.scoreboard.*`, `registration.start.*` |
| Boss bars | `game.bossbar.phase1`, `game.bossbar.phase2-running`, `game.bossbar.phase2-lava`, `game.bossbar.phase2-border` |
| Scoreboard | `game.scoreboard.title`, `line-1` … `line-7`, `game.revive.available`, `game.revive.unavailable` |
| Phase 1 | `game.phase1.started-chat`, `minute-warning`, `minute-warning-title`, `minute-warning-subtitle`, `countdown-chat`, `countdown-title`, `countdown-subtitle` |
| Transition | `game.transition.title`, `game.transition.subtitle` |
| Phase 2 | `game.phase2.started-chat`, `started-title`, `started-subtitle`, `climb-warning`, `climb-warning-title`, `climb-warning-subtitle` |
| Respawn | `game.respawn.countdown-title`, `countdown-subtitle`, `revived-title`, `revived-subtitle`, `revived-chat` |
| Elimination & damage | `game.eliminated.chat`, `game.eliminated.broadcast`, `game.damage-number.lava`, `game.damage-number.border` |
| End | `game.winner.chat`, `game.winner.title`, `game.winner.subtitle`, `game.winner.actionbar`, `game.failed.chat`, `game.failed.title`, `game.failed.subtitle` |
| TAB phase labels | `game.tab.idle`, `phase1`, `transition`, `phase2`, `ended`, `failed` |

Killfeed text lives in EventCore `messages.yml` (`killfeed.player`, `killfeed.lava`, `killfeed.border`, `killfeed.other`).

## Architecture & Class Map

All classes live under `com.github.vanes430.risinglava`, grouped by category sub-package (only the entry class stays at the root):

| Package | Class | Responsibility |
| --- | --- | --- |
| root | `RisingLavaPlugin` | Lifecycle, config/messages, EventCore hooks, world preparation |
| `session/` | `RisingLavaSession` | Match state machine (`PHASE1`, `TRANSITION`, `PHASE2`), start/end/abort, cleanup, winner recording, fireworks |
| `phase/` | `RisingLavaPhaseController` | Phase 1 timer, transition, Phase 2 stage scheduler, sudden death, lava riser lifecycle |
| `phase/` | `PhaseBossBarService` | Phase boss bar lifecycle, Phase 2 bar group, countdown tick scheduling |
| `phase/` | `RisingLavaPhase2BossBars` | Bar 2 static running bar and Bar 3/4 countdown bars (TAB or Bukkit) |
| `phase/` | `RisingLavaLavaRiser` | Stepwise FAWE lava fills, queueing, watchdog, sudden-death stepping |
| `combat/` | `RisingLavaRespawnService` | Death handling, revive countdown, elimination; thin delegates to `PlayerBuffService` |
| `combat/` | `PlayerBuffService` | Haste renewal (`startBuffRenewal` / `stopBuffRenewal` / `applyHaste`), `resetVitals`, `prepareAlivePlayer`, and the `EventInvulnerabilityTracker` wrapper (`markInvulnerable`, `isInvulnerable`, `clear`, `clearAll`) |
| `combat/` | `RisingLavaHazardService` | Lava/border damage tasks, damage event guards, portal cancel, furnace speed |
| `combat/` | `RisingLavaParticipantRegistry` | Participants, elimination order, last known locations, join/quit, lobby finalization |
| `effects/` | `RisingLavaEffectsService` | Ambient/border particles, fog, storm, elimination effects, damage numbers |
| `effects/` | `RisingLavaFireworkService` | Lobby firework show |
| `ui/` | `RisingLavaScoreboardService` | TAB/Bukkit sidebar, kill counts, lava/border time estimates |
| `ui/` | `RisingLavaAudienceService` | Sound helpers, killfeed broadcast, action bar winner display |
| `arena/` | `RisingLavaArenaService` | Arena world config, border step shrink, lobby location |
| `config/` | `RisingLavaSettings` | Typed config parsing with defaults and warnings |
| `listener/` | `RisingLavaListener` | Bukkit event forwarding to the active session |

## Tips & Troubleshooting

- **Event will not start / countdown stuck at 3:** the world must be loaded, Chunky must finish pre-generation, and the location queue must hold at least `onlineRegisteredPlayers` locations. Check the console for Chunky or `Worlds` errors.
- **Lava did not rise:** check the console for FAWE `//set` errors. `RisingLavaLavaRiser` runs one fill at a time and logs `Lava fill failed` or `Lava fill timed out after 10000 ms`; queued steps are merged into the next fill.
- **Lava rises too fast/slow:** total Phase 2 duration is `(lavaSteps + borderSteps) × stage-seconds` where `steps = max(1, totalSeconds / (2 × stage-seconds))`. Keep `lava.rise-seconds` and `arena.border-shrink-seconds` as multiples of `2 × stage-seconds` for even step spacing.
- **Players eliminated while underground:** the climb warning appears before every lava step for anyone below the next lava Y; at the end of Phase 1 anyone below `lavaStartY` is eliminated with cause `LAVA`. Remind players to build above the pool level.
- **No revive in Phase 2:** revives are only available in `PHASE1` and `TRANSITION`; once Phase 2 begins, a death is a permanent elimination.
- **Sudden death never ends:** `lava.sudden-death.grace-seconds` (default 30) ends the match with the current ranking; if `enabled` is false, the match still ends after the grace timer, but lava stops rising.
- **TAB not used:** TAB integration only activates when `tab.enabled`, `tab.scoreboard-enabled` / `tab.bossbar-enabled` are true **and** TAB itself is installed with its own scoreboard/bossbar features enabled; otherwise EventCore's Bukkit fallbacks are used automatically.

---

[← README](../README.md) | [Architecture & EventCore API](architecture.md) | [PvPBattleground](pvpbattleground.md) | **RisingLava** | [Commands & Permissions](commands-and-permissions.md) | [Development & Release](development-and-release.md)
