# AGENTS.md — vanes430 events plugin suite

Multi-module Gradle build producing five Paper plugins for Minecraft **1.21.x**
(Paper API, legacy `plugin.yml`).

## Project layout

```
plugin/                        root project: vanes430-events
├── settings.gradle.kts        include: eventcore, risinglava, pacman,
│                              capturetheflag, pvpbattleground
├── build.gradle.kts           shared: java-library + shadow, compileOnly paper-api
├── gradle/libs.versions.toml  version catalog (all dependency versions)
├── gradle/wrapper/            Gradle 9.9.4 wrapper
└── com/github/vanes430/       AGENTS.md (this file)

<module>/
├── build.gradle.kts           dependencies { compileOnly(project(":eventcore")) }
└── src/main/
    ├── java/com/github/vanes430/<module>/<Module>Plugin.java
    └── resources/plugin.yml + messages.yml
```

## Modules

| Module | plugin.yml name | Main class |
|---|---|---|
| `eventcore` | `EventCore` | `com.github.vanes430.eventcore.EventCorePlugin` |
| `risinglava` | `RisingLava` | `com.github.vanes430.risinglava.RisingLavaPlugin` |
| `pacman` | `Pacman` | `com.github.vanes430.pacman.PacmanPlugin` |
| `capturetheflag` | `CaptureTheFlag` | `com.github.vanes430.capturetheflag.CaptureTheFlagPlugin` |
| `pvpbattleground` | `PvPBattleGround` | `com.github.vanes430.pvpbattleground.PvPBattleGroundPlugin` |

Game plugins declare `depend: [EventCore]` in `plugin.yml` and
`compileOnly(project(":eventcore"))` in `build.gradle.kts`. Artifacts:
`<module>/build/libs/<module>-0.1.0.jar` (`shadowJar` is the artifact; `jar` disabled).

## Toolchain

- Kotlin DSL (`*.gradle.kts`); dependency versions live in
  `gradle/libs.versions.toml` (`libs.versions.*`, `libs.*`, `libs.plugins.*`).
  Inside `configure<T> { }` blocks capture catalog values at script top-level
  (extension receiver shadows the `libs` accessor).
- Paper API `libs.paper.api` → `1.21.11-R0.1-SNAPSHOT`.
- Java toolchain `libs.versions.java` (21); build JDK `/opt/jdk21`
  (`JAVA_HOME=/opt/jdk21`).
- Gradle 9.9.4 wrapper; shadow plugin `com.gradleup.shadow` 9.6.1.
- Repos: mavenCentral, papermc, thenextlvl, enginehub, loohpjames.

## EventCore architecture (no god class)

`eventcore` is the brain; game plugins only call
`com.github.vanes430.eventcore.EventCore` (static facade, delegation only).
New features: add a service class + a delegating method in `EventCore`.

| Class | Responsibility |
|---|---|
| `EventCore` | thin static facade — only allowed API for game plugins |
| `EventCorePlugin` | bootstrap: wires services, resolves `WorldsProvider` |
| `MiniMessageService` | MiniMessage parsing |
| `ConfigService` | Paper config loader gateway |
| `MessageManager` / `MessageFile` | per-plugin message files (multi-file: `messages.yml`, `command-messages.yml`, …), key-only |
| `WorldManager` | Worlds plugin: create/unload/delete + morning/weather lock |
| `WorldEditManager` | FastAsyncWorldEdit: `fillRegion` (//set) |
| `BossBarManager` | Bukkit BossBar to all online players + timer + remove |
| `PlaceholderService` / `EventPlaceholderExpansion` | PlaceholderAPI replacement + custom expansions |
| `ScoreboardManager` | sidebar scoreboard per player + 1s auto-refresh |
| `TitleManager` | title + subtitle per player (vanilla timings 10/70/20 ticks) |
| `TimeService` | current time via `java.time`, zone/format/locale from config.yml |
| `InternalPlaceholderService` | standalone placeholders (no PAPI needed) |
| `CommandManager` | Paper Brigadier commands: simple, subcommand router, pass-through, cooldown |
| `EventCommandContext` / `CommandArguments` | command context (feedback keys, permission, cooldown, async) + typed args |
| `EventCommandExecutor` / `EventCommandSuggestionProvider` / `EventSubcommand` | command interfaces, subcommand entry |
| `RegistrationManager` / `EventMinigame` | event registration state (memory only), open/close/daftar, announcements |
| `EventStartHandler` | minigame hook run before the start countdown (e.g. world creation) |
| `EventCountdownReadyCheck` | minigame gate: countdown freezes at 3 while `isReady()` is false |
| `EventStartedHandler` | minigame hook invoked when countdown reaches 0 (event starts) |
| `ChunkGenerationService` / `ChunkGenerationProgress` / `EventChunkGenerationListener` | Chunky chunk pre-generation + progress events |
| `LocationQueueService` | ready-to-use random location queue (in-memory, background fill, instant poll, lowest queued Y lookup) |
| `EssentialsSpawnService` | reads `plugins/Essentials/spawn.yml` (`spawns.default`) → lobby location |
| `EventResetHandler` / `EventCorePlayerListener` | minigame reset hook (full reset) + quit prune during preparing/countdown |
| `WorldKind`, `BossBarColor` | facade enums |

## EventCore API

- **MiniMessage**: `getMiniMessage()`,
  `parseMiniMessage(str[, key, value | TagResolver...])`.
- **Messages** (per-plugin YAML files, key-only — no hardcoded display text):
  - Files: `plugins/<Plugin>/messages.yml` (default), plus named files via
    `EventCore.getMessages(plugin, "command-messages.yml")` (bundled default
    `/<fileName>` copied on first run). Cached per plugin+file.
  - EventCore: `messages.yml` = core (`enabled`, `disabled`,
    `worlds-provider-missing`) + registration feedback (`registration.*`
    errors/success); `command-messages.yml` = `command.*` framework keys;
    `config.yml` = `time.*` only.
  - Each minigame plugin: `messages.yml` = `enabled`/`disabled` +
    `registration.*` display texts (open/close chat/title/bossbar/scoreboard,
    start countdown/started) in the minigame's accent color (rising gold,
    pacman yellow, capturetheflag red, pvpbattleground green);
    `config.yml` = `registration.bossbar-color` + `scoreboard.*`
    (+ `world.name` on RisingLava).
  - `MessageFile`: `EventCore.getMessages(this)` → `MessageFile` with
  `sendMessage(player|sender, key[, placeholderKey, placeholderValue])`,
  `sendMessage(player, key, Map<String,String>)`,
  `broadcast(key[, placeholderKey, placeholderValue | Map<String,String>])`,
  `sendActionBar(player, key[, Map<String,String>])`,
  `logInfo(key)`, `logWarning(key)`, `getMessage(key)`, `getRawMessage(key)`,
  `reload()`. Multi-placeholder map keys become unparsed MiniMessage tags
  (`<key>`). Missing key → console warning + returns the key. Internal
  exceptions/diagnostics stay in code.
  - `EventCore.reloadMessages(plugin[, fileName])` reloads one cached file;
    `EventCore.reloadAll(plugin)` reloads every cached message file of the
    plugin + its `config.yml`.
- **Config**: `getPluginConfig(plugin)`, `savePluginConfig`,
  `reloadPluginConfig`, `savePluginResource`, `getPluginDataFolder`,
  `loadYamlFile`, `saveYamlFile`.
- **Essentials lobby spawn**: `EventCore.getEssentialsSpawn()` →
  `Location` from `plugins/Essentials/spawn.yml` (`spawns.default`:
  `world-name` / `world` UUID, x, y, z, yaw, pitch), or null when
  unavailable.
- **Worlds** (hard dep `Worlds`, `net.thenextlvl:worlds:3.12.4` — 4.x is for
  Paper 26.x): `createWorld(name, WorldKind[, seed])` →
  `CompletableFuture<World>` (`VOID` = flat `Presets.THE_VOID`, `NORMAL` =
  custom world preset `eventcore:flat_forest` — gentle rolling forest
  terrain, fixed `minecraft:forest`, sea level -64, aquifers off, air
  default fluid → no oceans/water bodies), `unloadWorld`, `deleteWorld`
  (deletes the folder too when the world is not loaded), `getLoadedWorld`,
  `getWorldsProvider`. `unloadWorld(world)` / `deleteWorld(world)` first
  evict every player still inside that world to the lobby spawn (Essentials
  `spawns.default`, fallback main world spawn) via `teleportAsync` and wait
  for the teleports before unloading/deleting. New worlds lock time 1000 +
  `GameRules.ADVANCE_TIME`/`ADVANCE_WEATHER` false.
  - The preset lives in the bundled datapack `eventcore_flat_forest`
    (`eventcore/src/main/resources/datapacks/eventcore_flat_forest/`:
    `data/eventcore/worldgen/world_preset/flat_forest.json` +
    `noise_settings/flat_forest.json` + structure tag
    `data/minecraft/tags/worldgen/biome/has_structure/village_plains.json`
    adding `minecraft:forest` so villages can spawn in the forest arena).
    `EventCorePlugin` syncs missing/changed files into the main world's
    `datapacks/` folder on startup; worldgen only reads datapacks at server
    startup, so an update needs one restart.
    Plain `minecraft:single_biome_surface` is NOT enough: it uses overworld
    noise settings with sea level 63, so low terrain fills with water and
    mountains appear even with a single biome.
  - Terrain is shaped in `noise_settings/flat_forest.json`:
    `noise_router.final_density` = `interpolated(add(y_clamped_gradient
    44→100 (1→-1), mul(noise minecraft:erosion xz_scale 0.25, 0.35) +
    mul(noise minecraft:surface xz_scale 0.25, 0.15)))` → modest mounds /
    rolling forest hills around y≈62–82 (not flat, no big mountains), solid
    underground (no caves); `preliminary_surface_level` = `find_top_surface`
    with the same density so surface rules (grass/dirt) apply at the new
    surface. Biome is `minecraft:forest` (many oak/birch trees via vanilla
    forest features).
- **FAWE** (hard dep `FastAsyncWorldEdit`, `2.16.3`):
  `fillRegion(Location cornerA, Location cornerB, Material block)` →
  `CompletableFuture<Integer>` — programmatic `//set`, async.
- **Chunky** (hard dep `Chunky`, plugin `Chunky-Bukkit-1.4.40`; API
  `org.popcraft:chunky-common:1.4.40` from CodeMC, `ChunkyAPI` resolved via
  Bukkit ServicesManager in `ChunkGenerationService`):
  - `startChunkGeneration(worldName, shape, centerX, centerZ, radiusX,
    radiusZ, pattern)` → boolean; shapes: `circle`, `diamond`, `ellipse`,
    `hexagon`, `pentagon`, `rectangle`, `square`, `star`, `triangle`;
    patterns: `concentric`, `loop`, `spiral`, `csv`, `region`, `world`.
    Works on any loaded world (custom world name), center + radii in blocks.
  - `cancelChunkGeneration(worldName)` → boolean;
    `isChunkGenerationRunning(worldName)` → boolean.
  - `addChunkGenerationListener(EventChunkGenerationListener)` /
    `removeChunkGenerationListener(...)` — `onProgress(ChunkGenerationProgress)`
    and `onComplete(String world)`; record fields: `world`, `chunks`,
    `complete`, `progress` (percent), `hours`, `minutes`, `seconds`, `rate`,
    `x`, `z` (game plugins never touch Chunky types).
- **Location queue** (essence of BetterRTP's queue — in-memory, no DB/safety
  scanning; simple safe worlds):
  - `startLocationQueue(key, worldName, centerX, centerZ, radiusX, radiusZ,
    playerCount, teamCount, queueMin, reserveSize)` — starts/restarts a queue;
    main queue max = `playerCount + teamCount` (1 location per player, 1 per
    team — teaming later; RisingLava passes 0 teams now); `reserveSize` extra
    locations go to a separate internal list (never merged with the main
    queue, no API yet); background task pre-generates one random location per
    step inside the square around the center (chunk loaded via
    `World.getChunkAtAsync`, Y = highest block + 1, stored `x+0.5, y, z+0.5`).
  - `pollNextQueuedLocation(key)` → `Location` (FIFO, instant) or null;
    triggers refill when remaining size `<= queueMin`;
    `getLocationQueueSize(key)`; `getLowestQueuedLocationY(key)` → lowest
    block Y across the main queue + internal reserve list (null when empty);
    `stopLocationQueue(key)`.
  - `LocationQueueService.stopAll()` on eventcore disable.
- **BossBar**: `showBossBar(plugin, messageKey, BossBarColor, seconds)` —
  all online players; `-1` = permanent, `N` = drains over N seconds then
  hides; `removeBossBars()` removes all active (global).
  `showCountdownBossBar(plugin, messageKey, BossBarColor, players, totalSeconds)`
  → returns `EventBossBar` handle: shown only to the given players; message
  key from `messages.yml` with `<time>` replaced by remaining `m:ss` every
  second; progress shrinks over `totalSeconds`; at 0 stays visible at 0
  progress (`0:00`) until `handle.remove()` (or `removeBossBars()`);
  `handle.addPlayer(player)` / `handle.removePlayer(player)`.
- **PlaceholderAPI** (hard dep `PlaceholderAPI`, `me.clip:placeholderapi:2.11.6`):
  `setPlaceholders(player|offlinePlayer, text)`,
  `setBracketPlaceholders(...)`,
  `registerPlaceholderExpansion(plugin, EventPlaceholderExpansion)`.
  Message files are not auto-resolved.
- **Scoreboard (sidebar, right side, per player)**:
  `showScoreboard(plugin, player, titleKey, List<String> lineKeys[, Map<String,String> placeholders])`
  — title + each line read from `plugin`'s `messages.yml` by key; EventCore
  standalone placeholders resolved for the player, then PlaceholderAPI
  placeholders, then MiniMessage with extra `<key>` placeholders from the map;
  line index 0 = top; red score numbers hidden (`NumberFormat.blank()`).
  Auto re-renders every second via Bukkit scheduler (`runTaskTimer`, 20 ticks)
  so the clock ticks; calling again replaces the old bar.
  `updateScoreboardPlaceholders(player, Map)` replaces the extra placeholders
  and re-renders immediately (no-op without active scoreboard).
  `removeScoreboard(player)` cancels the task and restores the main
  scoreboard.
- **Title + subtitle**:
  `showTitle(plugin, player, titleKey, subtitleKey[, placeholderKey,
  placeholderValue])` — both keys read from `plugin`'s `messages.yml`;
  EventCore standalone placeholders then PlaceholderAPI placeholders resolved
  for the player, then MiniMessage (optional one `<placeholderKey>` value);
  vanilla timings (fadeIn 10, stay 70, fadeOut 20 ticks). `MessageFile` has
  no sendTitle — titles go through this helper.
- **Time + standalone placeholders (no PlaceholderAPI)**:
  - eventcore `config.yml` (copied to `plugins/EventCore/config.yml`):
    `time.zone` (`Asia/Jakarta`), `time.format` (`EEEE, HH:mm:ss`),
    `time.locale` (`id-ID`).
  - `TimeService` uses `java.time` (`ZonedDateTime.now(zone).format(...)`).
  - Tokens: `%eventcore_time_wib%` → current time (e.g. `"Sabtu, 14:05:09"`),
    `%eventcore_player_name%` → player name,
    `%eventcore_active_event%` → active/last minigame display name,
    `%eventcore_registered_count%` → registered player count. Resolved
    internally by `InternalPlaceholderService` — no PAPI expansion.
  - `EventCore.resolvePlaceholders(player, text)` public helper;
    `EventCore.getCurrentTime()`; `EventCore.getOnlineRegisteredPlayerCount()`.
  - Auto-resolved in `MessageFile` player-context methods (sendMessage,
    broadcast per-player, action bar), `ScoreboardManager` and
    `TitleManager`; `getRawMessage(key)` stays raw.
  - Game plugins' `config.yml` have `scoreboard.title` + `scoreboard.lines`
    using `%eventcore_time_wib%` (rising = gold, pacman = yellow,
    capturetheflag = red, pvpbattleground = green); not shown in-game yet
    (config only).
  - Registration display texts per minigame use `%eventcore_active_event%`
    and `%eventcore_registered_count%`; start countdown uses the
    `<seconds>` placeholder via `TitleManager`.
- **Event registration (memory only — lost on restart)**:
  - `/admineventcore openpendaftaran <minigame>` — permission
    `eventcore.admin`; opens registration for one of `risinglava`, `pacman`,
    `capturetheflag`, `pvpbattleground` (tab completed). Only ONE registration
    open at a time (opening another is rejected). Announces to all online
    players: chat + title + permanent boss bar (`-1`) + sidebar scoreboard.
  - `/admineventcore closependaftaran` — manual close (no args): removes the
    boss bar, announces chat + title; the scoreboard stays for registered
    players and is removed for everyone else.
  - `/admineventcore start` — starts the event for registered players. First
    prunes offline registered players (treated as not registered), then is
    rejected when registration is still open (`registration-open`), no event
    is registered (`no-event`), nobody registered (`no-players`), fewer
    online registered players than the minigame's minimum
    (`NOT_ENOUGH_PLAYERS` → `registration.start.min-players` with `<min>`;
    set via `EventCore.setMinimumPlayers(minigame, n)`), or a
    start/countdown is already running. First runs the minigame's
    `EventStartHandler` (registered via `EventCore.setStartHandler(minigame,
    handler)` — returns `CompletableFuture<Void>`; countdown starts when it
    completes, failure aborts the start and broadcasts
    `registration.start.failed`). Then shows a 10 second countdown in the
    title to registered players only (`registration.start.countdown-title/
    subtitle` with `<seconds>`), then announces chat + title (`started-chat`,
    `started-title/subtitle`). If the minigame registered an
    `EventCountdownReadyCheck` (`EventCore.setCountdownReadyCheck`) and it is
    not ready when the countdown is about to advance from 3 to 2, the
    countdown freezes at 3 (title not re-shown — vanilla title fades); once
    ready it continues 2, 1, 0. At 0 the `EventStartedHandler`
    (`EventCore.setStartedHandler`) runs right before the announcement.
    Registration is NOT closed by start — close it manually with
    `closependaftaran`.
  - **RisingLava / Pacman minimum players**: `config.yml` → `minimum-players: 3`
    (loaded in `loadConfiguration()`, applied via
    `EventCore.setMinimumPlayers(RISINGLAVA/PACMAN, n)`); checked at start only
    (after pruning offline players, before the world is created).
  - **RisingLava start hook**: always recreates the world fresh before the
    countdown — `EventCore.deleteWorld(world.name)` then
    `EventCore.createWorld(name, WorldKind.NORMAL)` (forest preset +
    morning/clear-weather lock). Picks a random arena center (X/Z in
    `arena.center-min`..`arena.center-max`, default 2000–3000), configures the
    arena world (`RisingLavaArenaService`: difficulty NORMAL, PvP on,
    `IMMEDIATE_RESPAWN`/`NATURAL_HEALTH_REGENERATION` on, `KEEP_INVENTORY`
    off, border center = arena center, initial size `arena.border-initial-size`
    (600), warning distance/time, damage amount 0 — custom border damage
    applies), starts Chunky pre-generation (`square`, radius
    `arena.radius` 300, pattern `region`) and the location queue sized by the
    online registered player count (main queue = 1 per player, teamCount 0,
    queueMin = player count, reserve 10; stopped on disable/reset). If
    `startChunkGeneration` returns false the start is aborted. Broadcasts
    `world.created`.
  - **RisingLava lifecycle** (`RisingLavaSettings`, `RisingLavaSession`,
    `RisingLavaParticipantRegistry`, `RisingLavaPhaseController`,
    `RisingLavaHazardService`, `RisingLavaScoreboardService`,
    `RisingLavaAudienceService`, `RisingLavaRespawnService`,
    `RisingLavaLavaRiser`, `RisingLavaListener`, `RisingLavaEffectsService`;
    config keys under `game.*`, `arena.*`, `lava.*`, `border.*`, `buffs.*`,
    `furnace.*`, `effects.*`):
    - Service split: `RisingLavaSession` is the coordinator/facade (state
      machine, start/abort/end/cleanup, public listener API) delegating to
      `RisingLavaParticipantRegistry` (participants, elimination order, last
      known locations, join/quit, lobby move), `RisingLavaPhaseController`
      (Phase 1 timer, transition, Phase 2 alternating countdowns, bossbars,
      sudden death, lava riser), `RisingLavaHazardService` (lava/border
      damage, entity damage/portal/furnace events), `RisingLavaScoreboardService`
      (scoreboard placeholders, kill counts, lava/border estimates),
      `RisingLavaAudienceService` (sounds, elimination kill feed, winner
      action bar) and `RisingLavaRespawnService` (death/respawn/revive,
      elimination, invulnerability, arena teleport, Haste buff renewal).
    - Countdown gate `isArenaReady()` = Chunky not running AND main queue >=
      online registered target; countdown freezes at 3 until ready.
    - Started handler (`onEventStarted`) creates the session and teleports
      online registered players async from the queue with the starter kit
      (inventory cleared first), then Phase 1 begins (5 min, `game.phase1-seconds`
      300): phase1 chat, Haste II (amplifier 1, duration 1 min, renewed every
      40 s, re-applied on revive), border damage task, PvP FFA.
    - **Boss bars (4-bar sequence)**:
      - **Bar 1** (`bossbar.phase1-color` YELLOW, key
        `game.bossbar.phase1` with `<time>`): Phase 1 material-collection
        countdown (`game.phase1-seconds` 300), shown to all registered
        participants (incl. eliminated spectators) via
        `EventCore.showCountdownBossBar`; removed at transition start.
      - **Bar 2** (`bossbar.phase2-color` RED, key
        `game.bossbar.phase2-running`, static): created at Phase 2 start,
        progress stays full, no timer — indicator that Phase 2 is running;
        stays visible for the entire Phase 2 until `stopSessionTasks`
        (end/fail/abort). Managed with a Bukkit `BossBar` in
        `RisingLavaPhase2BossBars`.
      - **Bar 3** (RED, key `game.bossbar.phase2-lava` with `<time>`):
        `game.stage-seconds` (10 s) countdown shown BEFORE a lava step; when
        it reaches 0 `lavaRiser.stepLava()` runs and the bar is hidden.
      - **Bar 4** (YELLOW, key `game.bossbar.phase2-border` with `<time>`):
        `game.stage-seconds` (10 s) countdown shown BEFORE a border step;
        when it reaches 0 `arenaService.stepBorderShrink` runs and the bar is
        hidden.
      Sequence starts with Bar 3 → lava step → Bar 4 → border step → Bar 3
      → ... alternating until all lava and border steps are done. Each
      element gets `stepsFor(totalSeconds, stageSeconds)` steps =
      `totalSeconds / (2 * stageSeconds)` (defaults: 30 + 30 steps × 10 s =
      600 s). Bar 2 stays after the last step until end/fail/abort.
      Countdown bars use `EventCore.showCountdownBossBar` (`0:10` → `0:01`)
      and are removed when their step executes. Player management: bars use
      an `onlineParticipants()` snapshot; quitting players are removed from
      Bar 1/2/3/4 (`handlePlayerQuit`); rejoining eliminated spectators are
      re-added (`handlePlayerJoin`).
    - **Game scoreboard** (keys `game.scoreboard.title/line-1..7`): title
      RisingLava; lines: Jam (`%eventcore_time_wib%`), `Hidup: <alive>`,
      `Tereliminasi: <eliminated>`, `Revive: <revive>` (per-player:
      `game.revive.available` "Bisa" when Phase 1/transition and revive not
      used yet, otherwise `game.revive.unavailable` "Tidak bisa"), `Kill:
      <kills>` (`line-5`, per-viewer kills tracked in `killCounts`, reset on
      session start), `Lava: <time_to_lava>` (`line-6`) and `Border:
      <time_to_border>` (`line-7`) (estimated `m:ss` until the next
      lava/border step, or `-` when done);
      shown to all participants from session start; placeholders updated
      immediately via `EventCore.updateScoreboardPlaceholders` on
      elimination, revive use and Phase 2 start, and refreshed every second
      by a session task (`effects.live-scoreboard`); rejoining spectators
      get it again; removed by registration reset.
    - **Phase 1 end warnings** (`game.phase1.*`): at 60 s remaining, chat
      `game.phase1.minute-warning` + title `game.phase1.minute-warning-title/subtitle`
      to all online participants ("Phase Gathering tinggal 1 menit lagi! ...
      Player di bawah tanah akan dieliminasi ..."); at 5..1 s remaining, chat
      `game.phase1.countdown-chat` + title `game.phase1.countdown-title/subtitle`
      with `<seconds>` each second. At 0 s, `startPhase1EndCheck` reads all
      online participants' locations on the main thread, then eliminates (via
      `eliminate`) any whose `Y < lavaStartY` before `beginTransition()`.
      `lavaStartY` is resolved once at session start (before location polling)
      and reused for the Phase 1 check and `RisingLavaLavaRiser`.
    - Phase 1 → 5 s transition title (`game.transition.*`, `<seconds>`) →
      Phase 2: broadcast/title `game.phase2.*`, then
      `RisingLavaPhaseController.beginPhase2` creates Bar 2 (static running bar) and
      starts the alternating countdown scheduler (`startPhase2Countdowns`):
      every `game.stage-seconds` the current countdown bar finishes, its
      step runs (`lavaRiser.stepLava()` or
      `arenaService.stepBorderShrink`), that bar hides and the next element's
      countdown bar appears — lava first, then border, alternating until all
      steps are done (an exhausted element is skipped). If
      `lava.rise-seconds` and `arena.border-shrink-seconds` differ, the
      longer sequence continues after the shorter one runs out. Config
      `lava.rise-seconds`/`arena.border-shrink-seconds` are each element's
      total duration (600 s = 30 steps × 2 × stage-seconds). After both
      sequences finish, `scheduleEndCheck()` runs immediately (ending at
      ≤1 survivor), `lava.sudden-death.enabled` keeps raising lava one block
      per stage up to the world build limit via
      `RisingLavaLavaRiser.stepLavaSuddenDeath()`, and
      `lava.sudden-death.grace-seconds` (30 s) later the game ends with
      current survivors ranked (alive sorted by kills, then elimination
      order). Session start calls `scheduleEndCheck()` too: 0 participants →
      failed, 1 participant → solo win; teleport failures and an empty
      location queue eliminate the player immediately; `onlineAlivePlayers()`
      and damage/event handlers require the arena world.
    - **Lava**: `RisingLavaLavaRiser` fills the square `center ± arena.radius`
      (all blocks replaced, `Material.LAVA` via `EventCore.fillRegion`/FAWE)
      in discrete steps — each `stepLava()` fills from the last filled layer
      up to the layer scheduled for that step (linear distribution of
      `startY..maxY` over `totalSteps`) and returns whether the step was
      accepted (the session only decrements `lavaRemaining` on acceptance).
      One FAWE fill at a time; if a fill outruns the stage interval the next
      step is queued (`pendingSteps`) and fills the accumulated range in one
      bigger region when the current fill ends; a fill still busy after 10 s
      is abandoned by the watchdog (generation-tagged so late completions are
      ignored). `RisingLavaLavaRiser.whenIdle()` completes when
      the in-flight fill ends — end/abort wait for it before
      `EventCore.deleteWorld` so FAWE never writes to an already-unloaded
      world.
      Lava damage is active from session start (Phase 1 too — natural/default
      lava in the arena hurts immediately): vanilla LAVA damage cause is
      cancelled and replaced by `lava.damage` (10) with a
      `lava.damage-interval-ticks` (20 → 1 s) cooldown per player; triggered
      immediately when the vanilla LAVA damage event fires (contact) and
      periodically while `player.isInLava()`.
    - **Border**: active from Phase 1 (initial 600); Phase 2 shrinks it in
      discrete `stepBorderShrink` steps — instant `WorldBorder.setSize` to the
      linearly-distributed size for that step (final `arena.border-final-size`
      100). Damage `border.damage` (10) every `border.damage-interval-ticks`
      (20) while outside the border (vanilla border damage disabled/cancelled);
      warning distance/time on.
    - **Death/revive**: world gamerule `doImmediateRespawn=true` (no death
      screen); `PlayerDeathEvent` captures death location, kill cause
      (killer/lava/border) and increments the killer's `killCounts` when the
      killer is an active participant; `PlayerRespawnEvent`
      (listener registered at `EventPriority.HIGHEST`; EssentialsX
      `respawn-listener-priority` set to `lowest` in `plugins/Essentials/config.yml`
      so its Spawn listener does not override the respawn location with the
      lobby spawn) respawns at the death location, next tick sets SPECTATOR (hold at death
      location) and: Phase 1/transition with unused revive → 3 s countdown
      title (`game.respawn.countdown-*`, `<seconds>`) → revive (poll new queue
      location, starter kit full, SURVIVAL, health/food reset, 3 s
      invulnerability vs all damage, Haste re-applied, `game.respawn.revived-chat`);
      otherwise → eliminated (spectator, `game.eliminated.*`). Phase 2 death =
      elimination; all death causes count the same; items drop vanilla; death
      message vanilla; spectators may chat. Eliminations play dramatic
      cosmetic effects (`RisingLavaEffectsService.playEliminationEffects`:
      `world.strikeLightningEffect`, `Particle.EXPLOSION_EMITTER`,
      10-particle `Particle.SOUL` ring radius 1, plus 40-tick NAUSEA on the
      victim) and broadcast a kill feed (`game.eliminated.killfeed-player`
      `<killer> ⚔ <victim>`, `killfeed-lava` `<victim> ☠ lava`,
      `killfeed-border` `<victim> ⛔ border`, generic `killfeed`; fallback
      `game.eliminated.broadcast` when `effects.killfeed` is false or cause
      is a disconnect).
    - **Disconnect/rejoin**: quit while running (incl. during respawn
      countdown) = elimination (counted in ranking); rejoin while running =
      spectator at last known location. Quit before running (preparing/
      countdown) = pruned. Server restart/plugin disable while running =
      abort (lobby teleport + world delete).
    - **Furnace**: normal `Material.FURNACE` only in the event world,
      `FurnaceStartSmeltEvent.setTotalCookTime(furnace.total-cook-time-ticks)`
      (20 ticks = 1 second). Nether/End portals cancelled in the event world.
    - **End**: alive count reaches 1 → winner (last man standing), Juara 2/3
      = last/second-last elimination order (disconnects included); broadcast
      `game.winner.chat` + title `game.winner.title/subtitle`; alive count
      reaches 0 → failed (`game.failed.*`, full registration reset via
      `EventCore.resetRegistration()`). No admin stop command. On end/fail:
      ALL players inside the event world (participants, spectators, admins)
      plus online participants teleported async to Essentials spawn
      (`EventCore.getEssentialsSpawn()`, fallback main world spawn), gamemode
      SURVIVAL, effects cleared, world unloaded + deleted via
      `EventCore.deleteWorld`, registration reset. `RisingLavaSession.abort()`
      handles resetpendaftaran/disable the same way (sync lobby teleport).
      EventCore's `WorldManager.unloadWorld/deleteWorld` also evicts any
      remaining players to spawn as a safety net.
    - Session texts live in `risinglava/messages.yml` under `game.*`.
    - **Sounds**: `risinglava/config.yml` → `sounds.*` (Bukkit `Sound`
      enum names, volume 1.0, pitch 1.0, played to all online participants
      via `RisingLavaAudienceService.playSoundToParticipants`): `phase1-start`
      (`ENTITY_PLAYER_LEVELUP`), `phase1-warning`
      (`ENTITY_EXPERIENCE_ORB_PICKUP`), `phase1-countdown`
      (`UI_BUTTON_CLICK`), `phase2-start` (`BLOCK_PORTAL_TRAVEL`),
      `lava-countdown` (`BLOCK_FIRE_AMBIENT`), `lava-rise`
      (`ENTITY_GENERIC_EXPLODE`), `border-countdown`
      (`BLOCK_NOTE_BLOCK_BASS`), `border-shrink` (`BLOCK_ANVIL_LAND`),
      `eliminated` (`ENTITY_PLAYER_DEATH`), `revived` (`ITEM_TOTEM_USE`),
      `win` (`UI_TOAST_CHALLENGE_COMPLETE`), `lose`
      (`ENTITY_WITHER_DEATH`). Invalid names log a warning and fall back to
      the default sound.
    - **Fireworks**: when a winner is declared (`RisingLavaSession.endSuccess`
      after players are teleported to the lobby), `RisingLavaFireworkService`
      runs a 30-second (600-tick) show at the lobby location from
      `RisingLavaArenaService.getLobbyLocation()` (Essentials spawn, fallback
      main world spawn). Every `fireworks.interval-ticks` it launches
      `fireworks.count-per-spawn` random-color/type `Firework` entities within
      `fireworks.radius` blocks, power `fireworks.min-power`..`max-power`,
      with launch sound. Tunables in `risinglava/config.yml` → `fireworks.*`
      (`enabled`, `duration-seconds: 30`, `interval-ticks: 15`,
      `count-per-spawn: 2`, `radius: 6.0`, `min-power: 1`, `max-power: 2`).
      The task is cancelled on session abort/disable or when duration ends.
    - **Visual effects** (`RisingLavaEffectsService`, all tunable under
      `risinglava/config.yml` → `effects.*`; purely cosmetic, no gameplay
      changes; particles only spawn within 32 blocks of an online
      participant):
      - `effects.ambient-particles` (true): Fase 2 task every 5 ticks spawns
        `Particle.FLAME`/`SMALL_FLAME` at random lava-surface positions
        (arena radius, Y `lavaRiser.startY..maxY`), `Particle.ASH` near the
        border edge, and a rare (10%) `Particle.LAVA`.
      - `effects.border-particles` (true): Fase 2 task every 10 ticks spawns
        `Particle.END_ROD` at random points along the world border
        perimeter (`WorldBorder.getCenter()`/`getSize()`).
      - `effects.particle-density` (1.0): multiplier for particle counts
        (0 disables; fractional densities use probabilistic rounding).
      - `effects.elimination-effects` (true): cosmetic lightning,
        `EXPLOSION_EMITTER`, SOUL ring and victim NAUSEA on elimination.
      - `effects.killfeed` (true): kill feed broadcast texts.
      - `effects.damage-numbers` (true): on lava/border damage spawns a
        `TextDisplay` 2 blocks above the player with
        `game.damage-number.lava` (`<red>-<damage>`) or
        `game.damage-number.border` (`<yellow>-<damage>`), removed after
        20 ticks.
      - `effects.live-scoreboard` (true): 1-second scoreboard refresh task.
      - `effects.storm` (false): optional storm — when enabled,
        `world.setStorm(true)` + `setThundering(true)` +
        `setWeatherDuration`/`setThunderDuration` set to the total Fase 2
        duration at `beginPhase2`; cleared in `stopSessionTasks`
        (end/fail/abort). Disabled by default so the world stays morning +
        clear.
      - `effects.fog` (false): optional DARKNESS potion effect (60 ticks,
        ambient) re-applied every second to alive non-spectator players
        during Fase 2.
    - **Winner display (top 3 action bar)**: started by
      `RisingLavaAudienceService.startWinnerDisplay` from
      `RisingLavaSession.endSuccess` after the fireworks start, Juara 1/2/3
      (winner + elimination order) are
      shown at the bottom of the screen via `MessageFile.sendActionBar`
      (`game.winner.actionbar` with `<winner>`, `<second>`, `<third>`) to all
      online participants every `winner-display.interval-ticks` (default 20)
      for `winner-display.duration-seconds` (default 30 s). Tunables in
      `risinglava/config.yml` → `winner-display.*` (`enabled`,
      `duration-seconds: 30`, `interval-ticks: 20`). Task cancelled on session
      abort/disable or when duration ends.
  - `/admineventcore resetpendaftaran` — resets registration like a freshly
    restarted server: cancels countdown, invokes the active minigame's reset
    handler (`EventCore.setResetHandler(minigame, EventResetHandler)` — abort
    running session + cleanup), clears active minigame, registered players
    and flags, removes the boss bar and removes the scoreboard from every
    online player. `EventCore.resetRegistration()` exposes the same reset
    (used by minigames for full-reset flows).
  - **PvPBattleground minigame** (`PvPBattleGroundPlugin`,
    `PvPBattlegroundSettings`, `PvPBattlegroundTeamService`,
    `PvPBattlegroundTeamCommandService`, `PvPBattlegroundArenaService`,
    `PvPBattlegroundSession`, `PvPBattlegroundParticipantRegistry`,
    `PvPBattlegroundCombatService`, `PvPBattlegroundScoreboardService`,
    `PvPBattlegroundAudienceService`, `PvPBattlegroundFireworkService`,
    `PvPBattlegroundListener`; config keys under `world.*`,
    `minimum-players`, `team.*`, `starter-kit.*`, `registration.*`,
    `bossbar.*`, `game.*`, `arena.*`, `border.*`, `effects.*`, `sounds.*`,
    `fireworks.*`):
    - **Team formation (`/event team ...`)** — registered players form
      voluntary teams of `team.size` (3) before the event starts:
      `/event team open` (create, becomes captain; team name is the
      smallest available team number `"1"`, `"2"`, ..., allocated on open
      and reused when a team disbands; extra args ignored),
      `/event team join <nomor tim>` (case-insensitive, trimmed; no spaces
      needed; max 3), `/event team leave` (captain leaving promotes the
      first remaining member and keeps the team number — no rename; an
      empty team disbands and frees its number), `/event team list`
      (teams + members + unassigned registered count). Teams are locked
      as soon as preparation
      begins (`team.locked`), and commands fail with `team.not-registered`
      for players who have not run `/event daftar`. Registered via
      `EventCore.registerEventSubcommand("team", ...)` — the `/event` router
      keeps its subcommand map live, so game plugins can add subcommands
      after EventCore registered `/event`.
    - **Forced teams** — start preparation (`EventCore.setStartHandler`)
      locks teams and runs `PvPBattlegroundTeamService.formTeams`: online
      registered players without a team auto-fill incomplete voluntary
      teams to 3, and remaining solos are grouped into teams that receive
      the next available team numbers
      (last team may be smaller when the player count is not divisible
      by 3). Team colors (8-color palette, may repeat across teams) are
      applied as `[<team name>] ` prefixes
      on each participant's `displayName`/`playerListName` and restored at
      the lobby.
    - **No phases / immediate PvP** — no gathering or transition phase:
      at countdown 0 (`EventCore.setStartedHandler`) the session starts in
      `RUNNING` and players are teleported straight into the arena world
      (fresh `WorldKind.NORMAL` flat-forest preset, trees available for
      gathering) with the starter kit (sword, pickaxe, axe, bread, planks;
      `starter-kit.items`), `SURVIVAL`, full health/food, and
      `game.respawn-invulnerability-seconds` (3 s) invulnerability. PvP is
      enabled immediately; block breaking/gathering is unrestricted.
    - **Location pool by total teams** — `EventCore.startLocationQueue`
      uses `playerCount = 0`, `teamCount = formedTeamCount`, `queueMin = 0`,
      `reserveSize = 0`, so the pool holds one spawn location per team;
      countdown ready check waits for Chunky pre-generation to finish and
      `getLocationQueueSize >= formedTeamCount`. Each team polls one
      location; its members spawn spread ±2 blocks around it.
    - **Border shrink** — `arena.border-initial-size` (500) set at world
      configuration; at session start a repeating task shrinks the border in
      `arena.border-steps` (30) discrete steps over
      `arena.border-shrink-seconds` (600 s, one step every 20 s): each step
      `PvPBattlegroundArenaService.stepBorderShrink` sets the size instantly
      to the linearly distributed value (15 units per step) down to
      `arena.border-final-size` (50). A countdown boss bar
      (`game.bossbar.border`, color `bossbar.border-color`) is shown to
      participants; at 0 the bar is removed and `game.border.final` is
      broadcast. Vanilla border damage is disabled (`setDamageAmount(0)`);
      `PvPBattlegroundCombatService`
      applies `border.damage` (4.0) every `border.damage-interval-ticks`
      (20) to alive players outside the border and sends the
      `game.border.outside` action bar.
    - **Friendly fire off** — `EntityDamageByEntityEvent` cancels damage
      when attacker (player or projectile shooter) and victim are on the
      same team (`PvPBattlegroundTeamService.sameTeam`).
    - **Respawn waves & elimination** — `doImmediateRespawn=true`;
      `PlayerDeathEvent` marks the player dead/waiting, broadcasts a kill
      feed (`game.killfeed.player|border|generic`), and if at least one
      teammate is still alive starts/joins a respawn wave
      (`game.respawn-wave-seconds` 20 s) shown as a title countdown to all
      waiting players. When the wave ends every waiting player of a
      non-eliminated team teleports to a safe location (team spawn if still
      inside the border, else random inside the current border), gets the
      starter kit, and 3 s invulnerability. If all members of a team are
      dead/waiting (or eliminated/quit) simultaneously, the team is
      eliminated (`game.eliminated.team-broadcast`); all members become
      spectators. Disconnecting during the match permanently eliminates
      that participant; rejoining puts them back as spectator with the
      scoreboard/boss bar. `PlayerRespawnEvent` is handled at `HIGHEST`
      (after EssentialsX Spawn) and next-tick forces spectators for
      waiting/eliminated players.
    - **Win condition** — last team standing: `scheduleEndCheck` ends the
      session with `game.winner.chat/title/subtitle` (team name + member
      names), win sound, and a 30 s lobby firework show
      (`PvPBattlegroundFireworkService`, `fireworks.*`). Zero teams left
      ends as `game.failed.*`. On end/fail/abort all players in the arena
      world + online participants are teleported async (or sync on abort)
      to Essentials spawn / main world spawn, state restored (display
      name, gamemode, effects, inventory cleared), the world is deleted
      via `EventCore.deleteWorld`, and `EventCore.resetRegistration()`
      resets registration + clears teams.
    - **Scoreboard & messages** — sidebar keys `game.scoreboard.title` /
      `line-1..7` with `<team>`, `<alive>`, `<teams_left>`, `<kills>`,
      `<respawn>`, `<border>` placeholders, refreshed every second; team
      list/command texts under `team.*`, gameplay texts under `game.*`,
      registration texts under `registration.*`.
  - A registered player who quits while preparing/counting down (before the
    event runs) is pruned from the registered set
    (`EventCorePlayerListener` → `RegistrationManager.handlePlayerQuit`).
    For PvPBattleground the same quit also removes the player from their
    team (they are no longer a valid member; the slot is freed and a
    re-registered player counts as unassigned for `formTeams`).
  - `/event daftar` — player registers to the open registration (requires
    player; feedback keys `registration.*`). Registered set is in-memory
    (`RegistrationManager`); scoreboard refreshes count every second via the
    standalone placeholder `%eventcore_registered_count%`.
  - Display texts (open/close chat/title/bossbar/scoreboard, start countdown
    and started announcements) live in the active minigame plugin's
    `messages.yml` under `registration.*`; boss bar color comes from that
    minigame's `config.yml` → `registration.bossbar-color` (`BossBarColor`
    name). Feedback/error texts for the commands stay in
    `eventcore/messages.yml` under `registration.*`.
  - `openpendaftaran` rejects a minigame whose plugin is not installed
    (`registration.minigame-missing`).
  - No command aliases.
- **Commands (Paper Brigadier, lifecycle `COMMANDS` event)** — register from
  the plugin's `onEnable()`; helper uses `plugin.getLifecycleManager()
  .registerEventHandler(LifecycleEvents.COMMANDS, ...)` and warns if the
  registered label set is empty:
  - Simple: `EventCore.registerCommand(plugin, name, description,
    List<String> aliases, permission, EventCommandExecutor[,
    EventCommandSuggestionProvider])` — executor
    `(EventCommandContext context, CommandArguments arguments)`; suggestions
    `(EventCommandContext context, String[] args)`. Permission null/blank =
    everyone; denied sends `command.no-permission`.
  - Subcommand router: `EventCore.registerCommand(plugin, name, description,
    aliases, permission, Map<String, EventSubcommand>)` — first arg selects
    subcommand (remaining args passed on), auto tab completion of permitted
    subcommands + per-subcommand suggestions, `command.usage` (`<usage>`),
    `command.unknown-subcommand` (`<input>`), per-subcommand permission
    (`command.no-permission`). `EventSubcommand.of([permission,] executor[,
    suggestionProvider])`.
  - Pass-through: `EventCore.registerCommand(plugin,
    LiteralArgumentBuilder<CommandSourceStack> builder, description, aliases)`
    — full Brigadier tree, tab completion via `.suggests(...)`;
    `Commands.literal(...)`/`Commands.argument(...)`.
  - Extra `/event` subcommands: `EventCore.registerEventSubcommand(name,
    EventSubcommand)` adds a subcommand (e.g. `team`) to EventCore's live
    `/event` router map; tab completion includes it and non-`command.*`
    keys resolve from the registering plugin's `messages.yml` only if the
    handler sends them through its own `MessageFile` (the context itself
    stays bound to EventCore's messages).
  - `EventCommandContext`: keys starting with `command.` resolve from
    eventcore's `command-messages.yml`, all other keys from the owner
    plugin's `messages.yml`. Methods: `getSource()`, `getSender()`, `isPlayer()`,
    `getPlayer()`, `requirePlayer()` (`command.player-only`),
    `sendMessage(key[, placeholderKey, placeholderValue])`, `sendError(key)`,
    `checkCooldown([key,] seconds)` (per-player; `command.cooldown` with
    `<time>`), `runAsync(Runnable)`, `runSync(Runnable)`.
  - `CommandArguments`: `getRawArguments()`, `size()`, `isEmpty()`,
    `getString(index[, default])`, `getInt(index)` (`command.invalid-number`),
    `getPlayer(index)` (`command.player-not-found`).
  - `EventCommandSuggestionProvider`: `suggest(context, args)` → tab-completion candidates.
  - Standard `command.*` keys live in eventcore's `command-messages.yml` —
    `no-permission`, `player-only`, `usage` (`<usage>`),
    `unknown-subcommand` (`<input>`), `invalid-number` (`<input>`),
    `player-not-found` (`<input>`), `cooldown` (`<time>`). Game plugin
    `messages.yml` do NOT carry `command.*`.
  - `EventCore.reloadAll(plugin)` = reload every cached message file of the
    plugin + `reloadPluginConfig`.

## plugin.yml

Required: `name`, `main`, `version`, `api-version: '1.21'`.
Game plugins: `depend: [EventCore]`.
eventcore: `depend: [Worlds, FastAsyncWorldEdit, PlaceholderAPI, Chunky]`.

## Build

```bash
export JAVA_HOME=/opt/jdk21
./gradlew build              # all 5 modules + collectJars -> dist/
./gradlew collectJars        # copy the 5 plugin jars into dist/
./gradlew :pacman:build      # single module (also triggers collectJars)
```

`dist/` holds exactly the 5 plugin jars (no `-sources.jar`). Per-module
outputs stay in `<module>/build/libs/`.

No test suite (`check` runs compile + processResources only).

## Conventions

- Main classes `final`, extend `JavaPlugin`, expose
  `private static <Plugin> instance` + `getInstance()`.
- New shared code → `eventcore`; new module → update `settings.gradle.kts` +
  `depend`/`compileOnly` declarations.
- Dependency versions go in `gradle/libs.versions.toml` — don't hardcode
  versions in `.gradle.kts` files.
- Do not shade Paper/Bukkit/Worlds/FAWE/PAPI classes (`compileOnly`).
- `depend` uses the `plugin.yml` `name` (e.g. module `capturetheflag` →
  plugin name `CaptureTheFlag`).
- Public names written in full, no abbreviations.
- **Never add command aliases unless the user explicitly asks for them** —
  pass an empty alias list (`List.of()`) when registering commands; don't
  invent aliases on your own.
- **After adding/changing a feature, always tell the user what they must do
  manually** — e.g. restart the server (and whether players are online),
  re-copy config/messages files, run a datapack/worldgen step, or nothing.
  State it explicitly; never assume the deploy is enough.
- **Server quirk — no fall damage for fly-enabled players**: Paper 1.21.11
  `Player.causeFallDamage` returns early (no damage) when
  `abilities.mayfly == true` and `flyingFallDamage` is unset/false. EssentialsX
  `/fly` persists `flymode: true` in userdata and its listener calls
  `setAllowFlight(true)` (→ `mayfly`) on join/move/world-change while the
  player has `essentials.fly`. So anyone who ever ran `/fly` never takes fall
  damage until `/fly off`. Fix options: `/fly off` per player, or a join
  listener calling `player.setFlyingFallDamage(TriState.TRUE)`.
