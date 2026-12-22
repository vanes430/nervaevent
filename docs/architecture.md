[← README](../README.md) | **Architecture & EventCore API** | [PvPBattleground](pvpbattleground.md) | [RisingLava](risinglava.md) | [Commands & Permissions](commands-and-permissions.md) | [Development & Release](development-and-release.md)

---

# Architecture & EventCore API

`EventCore` is the shared library plugin that powers the **Nerva Event** suite. Minigame plugins depend only on `EventCore`'s static facade (`com.github.vanes430.eventcore.EventCore`) and configuration/message files; they never talk to third-party plugins directly.

## Design Principles

- **Single API surface** — `EventCore` is a `final` class with a private constructor. All public static methods delegate to services owned by `EventCorePlugin`.
- **Event lifecycle ownership** — registration, start countdown, reset, and shutdown are coordinated by `RegistrationManager`; minigames plug in via handlers (`EventStartHandler`, `EventStartedHandler`, `EventResetHandler`, `EventCountdownReadyCheck`).
- **Key-based messaging** — plugins ship `messages.yml` files with MiniMessage strings keyed by logical names; `command-messages.yml` in `EventCore` holds shared command feedback keys.
- **Graceful fallbacks** — TAB boss bars and scoreboards fall back to Bukkit-based `EventBossBar` / `ScoreboardManager` if TAB is unavailable or throws.
- **Safe world lifecycle** — worlds are never yanked from under players; unload/delete evicts players to the lobby and waits 60 ticks (3 seconds) when the plugin is enabled.

## Component Diagram

```mermaid
flowchart TD
    subgraph PUB["EventCore Static Facade"]
        F["EventCore"]
    end

    subgraph PLUGIN["EventCorePlugin Services"]
        WM["WorldManager"]
        RM["RegistrationManager"]
        EF["EventEffectsService"]
        DR["EventDeathReviveService"]
        INV["EventInvulnerabilityTracker"]
        TB["EventTabBossBar"]
        TS["EventTabScoreboardService"]
        CP["EventConfigParsers"]
        WS["WinnerService"]
        CM["CommandManager"]
        MM["MessageManager / MessageFile"]
        MS["MiniMessageService"]
        TM["TimeService / InternalPlaceholderService"]
        PS["PlaceholderService"]
        BB["BossBarManager / EventBossBar"]
        SM["ScoreboardManager"]
        TI["TitleManager"]
        CG["ChunkGenerationService"]
        LQ["LocationQueueService"]
        WE["WorldEditManager"]
        ES["EssentialsSpawnService"]
        FW["EventFireworkService"]
    end

    F --> WM
    F --> RM
    F --> EF
    F --> DR
    F --> INV
    F --> TB
    F --> TS
    F --> CP
    F --> WS
    F --> CM
    F --> MM
    F --> MS
    F --> TM
    F --> PS
    F --> BB
    F --> SM
    F --> TI
    F --> CG
    F --> LQ
    F --> WE
    F --> ES
    F --> FW
```

## Core Facade (`EventCore`)

`com.github.vanes430.eventcore.EventCore` exposes the supported API for minigame plugins.

### Event Lifecycle

| Method | Purpose |
| --- | --- |
| `setStartHandler(EventStartHandler)` | Called when `/admineventcore start` begins (async prep) |
| `setStartedHandler(EventStartedHandler)` | Called once the 10s countdown completes |
| `setResetHandler(EventResetHandler)` | Called on `/admineventcore resetpendaftaran` |
| `setCountdownReadyCheck(EventCountdownReadyCheck)` | Gate that freezes the countdown at 3s until ready |
| `setMinimumPlayers(int)` | Minimum registered players required to start |
| `openRegistration(MiniGame)` / `closeRegistration()` | Open/close registration for a minigame |
| `isPlayerRegistered(Player)` | Registration lookup |
| `getOnlineRegisteredPlayerCount()` | Count of online registered players |
| `resetRegistration()` | Full reset of registration + active event state |
| `DEFAULT_REVIVE_COUNTDOWN_SECONDS` | Single source constant (`3`) for revive countdowns |

### Worlds & Borders

| Method | Purpose |
| --- | --- |
| `createWorld(String, WorldManager.WorldKind)` | Create `VOID` or `NORMAL` (`eventcore:flat_forest`) world |
| `unloadWorld(String)` / `deleteWorld(String)` | Evict players to lobby, then unload/delete after 3s (60 ticks) |
| `getLoadedWorld(String)` | Fetch loaded `World` by name |
| `configureArenaWorld(World, ...)` | Set difficulty, PvP, regen, keepInventory, border |
| `setGlobalBorder(String, double, double, double)` | Set world border center/radius (size = radius × 2) |
| `getLobbyLocation(Plugin)` | Essentials spawn fallback to main world spawn |

### UI, Audio & Effects

| Method | Purpose |
| --- | --- |
| `showTitle(Player, ...)` | Title/subtitle with 10/70/20 tick timings |
| `playSound(Player, Sound, float, float)` | Plays sound with 3× volume multiplier |
| `broadcastKillFeed(...)` | Centralized killfeed using `messages.yml` keys |
| `showTabStaticBossBar(...)` / `showTabCountdownBossBar(...)` | TAB boss bars with Bukkit fallback |
| `clearTabBossBars()` | Clears all shared TAB boss bars |
| `isTabPluginPresent()` | TAB availability check |
| `showScoreboard(...)` / `updateScoreboardPlaceholders(...)` / `setScoreboardPlaceholders(...)` / `removeScoreboard(...)` | Bukkit scoreboard facade |
| `startFireworkShow(...)` | Random firework show over a location |
| `giveStarterKit(Player, List<EventStarterKitItem>, boolean)` | Clears inventory, gives kit, optional auto-equip armor |

### Commands, Chunks & Locations

| Method | Purpose |
| --- | --- |
| `registerCommand(...)` | Register a command via `CommandManager` |
| `registerEventSubcommand(String, ...)` | Register a `/event <name>` subcommand |
| `startChunkGeneration(...)` / `cancelChunkGeneration()` / `isChunkGenerationRunning()` | Chunky chunk pre-generation |
| `addChunkGenerationListener(...)` / `removeChunkGenerationListener(...)` | Listen for chunk generation progress |
| `startLocationQueue(...)` / `pollNextQueuedLocation()` / `getLocationQueueSize()` / `stopLocationQueue()` / `getLowestQueuedLocationY(...)` | Queued location processing |
| `fillRegion(Location, Location, Material)` | Async FAWE region fill |

### Winners & Formatting

| Method | Purpose |
| --- | --- |
| `recordWinner(...)` | Record a winner (5-arg solo or 7-arg with mode/matchId/teamName) |
| `getWinners()` | Read recorded winners from `winners.yml` |
| `newMatchId()` | Generate `yyyyMMdd-HHmmss-XXXX` match identifier |
| `formatTime(long)` | Format seconds as `m:ss` |
| `getCurrentTime()` | Current time in configured zone (`Asia/Jakarta`, `EEEE, HH:mm:ss`, `id-ID`) |
| `resolvePlaceholders(String)` | Resolve internal placeholders |
| `escapeMiniMessage(String)` | Escape MiniMessage tags |

## Package Layout

`EventCore` is organized into category sub-packages under `com.github.vanes430.eventcore`; only the entry classes stay at the root:

| Package | Classes |
| --- | --- |
| `com.github.vanes430.eventcore` (root) | `EventCore`, `EventCorePlugin` |
| `combat/` | `EventDeathReviveService`, `EventInvulnerabilityTracker`, `EventStarterKitItem` |
| `command/` | `CommandArguments`, `CommandManager`, `EventCommandContext`, `EventCommandExecutor`, `EventCommandSuggestionProvider`, `EventHelpCommandService`, `EventSubcommand` |
| `config/` | `ConfigService`, `EventConfigParsers`, `MessageFile`, `MessageManager` |
| `effects/` | `EventEffectsService`, `EventFireworkService`, `FireworksConfig` |
| `listener/` | `EventCorePlayerListener`, `SpawnCheckListener` |
| `placeholder/` | `EventPlaceholderExpansion`, `InternalPlaceholderService`, `PlaceholderService` |
| `registration/` | `EventCountdownReadyCheck`, `EventMinigame`, `EventResetHandler`, `EventStartHandler`, `EventStartedHandler`, `RegistrationManager` |
| `ui/` | `BossBarColor`, `BossBarManager`, `EventBossBar`, `EventTabBossBar`, `EventTabScoreboardService`, `EventTabSupport`, `ScoreboardManager`, `TitleManager` |
| `util/` | `MiniMessageService`, `TimeService` |
| `winner/` | `WinnerRecord`, `WinnerService` |
| `world/` | `ChunkGenerationProgress`, `ChunkGenerationService`, `EssentialsSpawnService`, `EventChunkGenerationListener`, `LocationQueueService`, `WorldEditManager`, `WorldKind`, `WorldManager` |

Minigame plugins import from these sub-packages directly (for example `com.github.vanes430.eventcore.ui.EventTabScoreboardService`, `com.github.vanes430.eventcore.combat.EventInvulnerabilityTracker`, `com.github.vanes430.eventcore.registration.EventMinigame`), while `com.github.vanes430.eventcore.EventCore` remains the root static facade.

## Shared Services

### `WorldManager`

- Uses the **Worlds** plugin API (3.12.x).
- `WorldKind.VOID` creates a flat void world; `WorldKind.NORMAL` creates a custom `eventcore:flat_forest` generator backed by the bundled `eventcore_flat_forest` datapack (biome `minecraft:forest`, no water, sea level `-64`). The datapack is installed into the main world's `datapacks/` folder on enable; a server restart is required on first install.
- `unloadWorld` / `deleteWorld` evict players to the lobby and delay **60 ticks (3 seconds)** when the plugin is enabled; immediate on shutdown.
- `configureArenaWorld` sets `Difficulty.NORMAL`, PvP enabled, natural health regen enabled, `keepInventory` disabled, and world border center/size/warning.
- `setGlobalBorder(worldName, centerX, centerZ, radius)` sets border size to `radius * 2`.
- `getLobbyLocation(plugin)` reads `plugins/Essentials/spawn.yml` (`spawns.default`) and falls back to the main world spawn.
- Locks time to morning and clear weather.

### `RegistrationManager`

- `openRegistration(minigame)` announces registration via chat, title, boss bar, and scoreboard.
- `closeRegistration()` closes registration.
- `registerPlayer(player)` registers a player for the active event.
- `startEvent()` prunes offline registered players, validates that registration is closed, a minigame is active, players exist, and minimum players are met; runs the `EventStartHandler` asynchronously, then starts a **10-second countdown** (`START_COUNTDOWN_SECONDS = 10`). The countdown freezes at **3 seconds** (`COUNTDOWN_FREEZE_AT_SECONDS = 3`) until `EventCountdownReadyCheck.isReady()` returns `true`, then invokes `EventStartedHandler`.
- `resetRegistration()` cancels any countdown, invokes `EventResetHandler`, stops the location queue, and clears boss bars/scoreboards.
- `handlePlayerQuit` prunes registered players while starting.
- `shutdown()` cleans up active state.
- `getMinimumPlayers()` returns the configured minimum.

### `EventEffectsService`

- `playSound` multiplies volume by `SOUND_VOLUME_MULTIPLIER = 3.0f`.
- `broadcastKillFeed(audience, victimName, killer, cause)` uses `killfeed.player` or `killfeed.lava` / `killfeed.border` / `killfeed.other` from EventCore `messages.yml`.
- `scheduleCountdownTicks(plugin, playersSupplier, totalSeconds, tickSeconds, sound, volume, activeGuard)` schedules rising-pitch ticks for the final `min(totalSeconds, tickSeconds)` seconds. `countdownPitch` uses `1.1 / 1.25 / 1.4` for 3 ticks, otherwise interpolates linearly from `1.1` or `1.0` to `FINAL_PITCH = 1.4f`.
- `playKillEffects(deathLocation, killer, lightning, killSound, volume, pitch)` strikes cosmetic lightning and plays the kill sound to the killer.

### `EventDeathReviveService`

- `DEFAULT_REVIVE_COUNTDOWN_SECONDS = 3` (single source; `EventCore.DEFAULT_REVIVE_COUNTDOWN_SECONDS` references it).
- `getDefaultReviveCountdownSeconds()` reads EventCore `config.yml` `revive.countdown-seconds` (defaults to 3 if missing or `<= 0`).
- `resetPlayerOnCancelledDeath(player, deathLocation)` drops inventory and cursor item, clears inventory/cursor, level/exp, potion effects, restores max health/food/saturation, and clears fire/fall.
- `startSpectatorReviveCountdown(plugin, player, seconds, titleKey, subtitleKey, activeGuard, onComplete)` sets `SPECTATOR` mode and runs a 1-second timer with an early-cancel guard (`!isActive(activeGuard) || !player.isOnline()` cancels the task and returns). Each second shows titles and plays `BLOCK_NOTE_BLOCK_PLING`, then calls `onComplete`.
- `executeSpectatorRevive(plugin, player, countdownSeconds, countdownTitleKey, countdownSubtitleKey, revivedTitleKey, revivedSubtitleKey, revivedSound, targetLocationSupplier, activeGuard, onRevived, onFailed)` runs the countdown, resolves the target location, teleports asynchronously, sets `SURVIVAL`, plays `EntityEffect.PROTECTED_FROM_DEATH` (totem pop), resets fire/fall, shows the revived title, plays the sound, and invokes `onRevived`. An overload without `countdownSeconds` uses `getDefaultReviveCountdownSeconds()`.
- `EventCore.executeSpectatorRevive` delegates to this service.

### `EventInvulnerabilityTracker`

- Backed by a `ConcurrentHashMap<UUID, Long>` of expiry timestamps.
- `markInvulnerable(uuid, durationMillis)`, `markInvulnerableSeconds(uuid, seconds)`, `isInvulnerable(uuid)` (lazy expiry removal), `clear(uuid)`, `clearAll()`.

### `EventTabBossBar`

- Shared TAB-API boss bar wrapper with cached handles per `pluginName + "/" + role`.
- `showStatic(plugin, role, messageKey, color, players)`, `showCountdown(plugin, role, messageKey, color, players, totalSeconds)`, `hide()`, `remove()`, `addPlayer`, `removePlayer`, `clearShared()`.
- All calls are guarded against `RuntimeException | LinkageError`; returning `null` tells callers to fall back to Bukkit `EventBossBar` (`EventCore.showCountdownBossBar`).
- Exposed through `EventCore.showTabStaticBossBar`, `showTabCountdownBossBar`, `clearTabBossBars`, and `isTabPluginPresent`.

### `EventTabScoreboardService`

- Per-player TAB scoreboard sidebar service: `show`, `update`, `remove`, `clear`, `isAvailable`, `hasScoreboard`.
- Availability is gated by a callback; falls back to EventCore's Bukkit `ScoreboardManager` (`EventCore.showScoreboard`, `updateScoreboardPlaceholders`, `setScoreboardPlaceholders`, `removeScoreboard`).

### `EventConfigParsers`

| Parser | Returns | Purpose |
| --- | --- | --- |
| `parseSound` | Sound config | Parse sound name/volume/pitch from YAML |
| `parseBossBarColor` | `BarColor` | Parse boss bar color from YAML |
| `parseStarterKit` | `List<EventStarterKitItem>` | Parse starter kit items |
| `parseFireworks` | `FireworksConfig` | Parse firework show settings |

### `WinnerService`

- Persists winners to `plugins/EventCore/winners.yml` under the `winners:` list.
- `recordWinner(minigame, uuid, name, placement)` and the 7-argument overload `(minigame, uuid, name, placement, mode, matchId, teamName)`.
- `WinnerRecord` record fields: `(playerName, playerUuid, minigame, placement, timestamp, mode, matchId, teamName)`.
- `formatPlacement(int)` returns `1st`, `2nd`, `3rd`, `4th`, etc.
- Mode is locked per minigame: `solo` for `RisingLava` / `Pacman`, `team` for `CaptureTheFlag` / `PvPBattleground`.
- Timestamps use `yyyy-MM-dd HH:mm:ss` in the configured `time.zone`.
- `/admineventcore winners <minigame>` lists the latest **10 matches** (chronological order, newest last) and prints a concise `winners.limited` note with `shown`/`total`/`skipped` when older matches exist in `winners.yml`.

## Supporting Services

| Service | Responsibility |
| --- | --- |
| `MiniMessageService` | `parseMiniMessage`, `escapeMiniMessage` |
| `ConfigService` | Paper SnakeYAML configs: `getPluginConfig`, `savePluginConfig`, `reloadPluginConfig`, `savePluginResource`, `getPluginDataFolder`, `loadYamlFile`, `saveYamlFile` |
| `TimeService` | `Asia/Jakarta`, `EEEE, HH:mm:ss`, `id-ID`; exposes `%eventcore_time_wib%` |
| `InternalPlaceholderService` | `%eventcore_time_wib%`, `%eventcore_player_name%`, `%eventcore_active_event%`, `%eventcore_registered_count%` |
| `MessageManager` / `MessageFile` | Per-plugin `messages.yml` (MiniMessage, key-only); `command.*` keys come from `command-messages.yml` |
| `PlaceholderService` | PlaceholderAPI expansion (`EventPlaceholderExpansion`) |
| `BossBarManager` / `EventBossBar` | Bukkit boss bar fallback |
| `ScoreboardManager` | Bukkit scoreboard fallback |
| `TitleManager` | Title/subtitle display (10/70/20 ticks) |
| `CommandManager` | Paper Brigadier command registration + subcommand routing |
| `ChunkGenerationService` | Chunky API chunk pre-generation |
| `LocationQueueService` | Queued location processing |
| `WorldEditManager` | FAWE region fill |
| `EssentialsSpawnService` | Reads `plugins/Essentials/spawn.yml` (`spawns.default`) |
| `EventFireworkService` | Random firework show palette/effects |
| `EventTabSupport` | TAB availability helper |
| `EventStarterKitItem` / `FireworksConfig` / `WinnerRecord` | Data records |
| `EventMinigame` | Enum: `RISINGLAVA("risinglava","RisingLava","solo")`, `PACMAN("pacman","Pacman","solo")`, `CAPTURETHEFLAG("capturetheflag","CaptureTheFlag","team")`, `PVPBATTLEGROUND("pvpbattleground","PvPBattleGround","team")` |

## Configuration Reference

### EventCore `config.yml`

| Key | Default | Description |
| --- | --- | --- |
| `time.zone` | `Asia/Jakarta` | Time zone for timestamps and `%eventcore_time_wib%` |
| `time.format` | `EEEE, HH:mm:ss` | Time format |
| `time.locale` | `id-ID` | Locale for time formatting |
| `spawn-check.enabled` | `true` | Teleport non-spawn-world players back to spawn |
| `spawn-check.world` | main world | Target spawn world |
| `spawn-check.delay-ticks` | `20` | Delay before spawn check runs |
| `revive.countdown-seconds` | `3` | Default spectator revive countdown (`<= 0` falls back to 3) |

### EventCore `messages.yml` Keys

- `killfeed.player`, `killfeed.lava`, `killfeed.border`, `killfeed.other`
- `worlds-provider-missing`, `world-preset-*`
- `registration.*`
- `help.*`
- `winners.*`

### `command-messages.yml` Keys

`command.no-permission`, `command.player-only`, `command.usage`, `command.unknown-subcommand`, `command.invalid-number`, `command.player-not-found`, `command.cooldown`.

---

[← README](../README.md) | **Architecture & EventCore API** | [PvPBattleground](pvpbattleground.md) | [RisingLava](risinglava.md) | [Commands & Permissions](commands-and-permissions.md) | [Development & Release](development-and-release.md)
