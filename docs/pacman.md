[← README](../README.md) | [Architecture & EventCore API](architecture.md) | [PvPBattleground](pvpbattleground.md) | [RisingLava](risinglava.md) | **Pacman** | [Commands & Permissions](commands-and-permissions.md) | [Development & Release](development-and-release.md)

---

# Pacman (Slither.io-Style)

`Pacman` is the solo Slither.io-style survival/arcade minigame of the **Nerva Event** suite. Players start at **100 mass** (`1.00x` scale), collect glowing **Snowball** pellets across a custom template arena to grow larger, sprint with vanilla double-W (slowly shedding mass and leaving a pellet trail), and eat smaller opponents with a custom **Alat Pemakan** stick when at least **20% larger**. Each player has **2 respawn lives** (`3` total chances), edible targets glow **RED** per-viewer via PacketEvents, the **Top 5** largest players glow white/default, and the last survivor wins a top-3 podium.

- **Plugin name:** `Pacman` (`plugin.yml`)
- **Main class:** `com.github.vanes430.pacman.PacmanPlugin`
- **Dependencies:** `depend: [EventCore, packetevents]`
- **Mode:** `solo` (`EventMinigame.PACMAN`)
- **Commands:** none of its own — driven by `/admineventcore` and `/event daftar` (see [Commands & Permissions](commands-and-permissions.md))

## Arena & Template World

- **Template cloning:** Copies `plugins/Pacman/arena-template` (`arena.template-folder`) into a fresh world named `pacman_arena` (`world.name`) using `EventCore.createWorldFromTemplate(templateDir, targetWorldName)` (skipping `uid.dat` and `session.lock` so Paper generates a fresh UID). The template folder is never deleted.
- **Open-registration guard:** `PacmanPlugin` registers an `EventCore.registerOpenValidator` callback checking `arena-template` exists and contains `level.dat`. Registration cannot be opened (and `prepareWorld()` fails cleanly) if no valid template exists — there is no fallback to a blank `NORMAL` world.
- **World settings:** Configured to `Difficulty.PEACEFUL` with a **static** `250`-block world border (`arena.border-size: 250.0`) centered at `(0, 0)` (`arena.center-x`, `arena.center-z`), compatible with WorldGuard region protection.
- **Playable floor RTP pool:** Spawns, respawns, and snowball refills use `EventCore`'s `LocationQueueService` (`LOCATION_QUEUE_KEY = "pacman"`). Candidates are validated to lie within `Y = 59..66` (`arena.spawn-min-y` / `arena.spawn-max-y`) with a solid non-liquid floor below and passable non-liquid space above, preventing void or high-wall spawns.
- **Cleanup:** On match end/abort, the queue is stopped and `EventCore.deleteWorld("pacman_arena")` evicts players and deletes the cloned folder after a 3-second delay.

## Mass, Scaling & Food Pellets

- **Slither.io mass curve (`PlayerSizeService`):**
  - Starts at `size.start-mass: 100.0` (minimum `size.min-mass: 60.0`).
  - Maps continuous `mass` to **`Attribute.SCALE`**:
    ```
    scale = clamp(0.6 + 0.4 * Math.sqrt(mass / 100.0), 0.6, 3.0)
    ```
  - Also scales **`Attribute.ENTITY_INTERACTION_RANGE`** (`3.0 * scale`) so larger players have proportional reach.
  - **Score** on the scoreboard directly equals `Math.round(mass)`.
- **Food pellets (`FoodPelletService`):**
  - Uses glowing `Material.SNOWBALL` entities scattered across the arena floor.
  - Pre-stocks `150` pellets (`food.min-count`) and refills up to `300` (`food.max-count`) every `40` ticks in batches of `15` (`food.refill-batch`).
  - Proximity pickup radius is `3.2` blocks (`food.pickup-radius: 3.2`, double the initial `1.6`), awarding **`+10.0` mass** (`+10` score) and playing `ENTITY_EXPERIENCE_ORB_PICKUP`.
  - Vanilla `EntityPickupItemEvent` and `ItemMergeEvent` are cancelled for pellet items so they stay crisp and unmerged.

## Eating Combat, Sprint & Respawns

- **Special eater item (`EatCombatService`):** `Material.STICK` tagged with PDC `NamespacedKey(plugin, "pacman_eater")`, named `<gold><bold>Alat Pemakan</bold></gold>`. Cannot be dropped (`PlayerDropItemEvent` cancelled) or moved to external inventories.
- **Eating rule:** Normal PvP damage is cancelled. Attacking while holding the eater stick eats the victim only when `attackerSize >= victimSize * 1.20` (`eat.min-size-ratio`) and the victim is not invulnerable.
  - Attacker gains **50%** of the victim's mass (`eat.mass-gain-fraction: 0.50`) and scatters `6` bonus snowballs (`eat.scatter-pellets: 6`) around the victim.
  - Plays `EventCore.playKillEffects`, broadcasts the killfeed, and spawns a crisp particle burst at the victim's location.
- **No item drops:** On eat or cancelled `PlayerDeathEvent`, `Pacman` clears the player's inventory and resets vitals directly (it never calls `EventCore.resetPlayerOnCancelledDeath`, so zero items drop on the ground).
- **2× respawn lives:** Players start with `respawn.lives: 2` (`3` total chances).
  - When lives remain: decrements lives, resets mass to `100.0` (`1.00x`), runs `EventCore.executeSpectatorRevive` (3-second countdown + totem pop + random safe floor spawn + re-gives eater stick + 3-second invulnerability).
  - When `0` lives remain: permanent elimination into `GameMode.SPECTATOR`, shows `game.eliminated.title` / `subtitle`, broadcasts `game.eliminated.broadcast`, and records elimination order for the top-3 podium.
- **Vanilla double-W sprint (`SprintBoostService`):** Uses pure vanilla `player.isSprinting()` (no extra Speed potion). While sprinting above `min-mass`, drains `4.0` mass/s (`-2` mass/points every `10` ticks), drops a snowball pellet behind the player, and emits a lightweight foot trail.

## Per-Viewer Glow (PacketEvents)

`TopFiveGlowService` uses PacketEvents for flicker-free, per-viewer glowing:

- **Priority per viewer `A` looking at alive target `B`:**
  1. If `size(A) >= size(B) * eat.min-size-ratio` → **RED** glow via virtual team `pacman_edible` (`NamedTextColor.RED`) + entity metadata bit `0x40`.
  2. Else if `B` is in the **Top 5** largest alive players → default/white glow.
  3. Else → no glow.
- **Packet interception (`PacketListenerAbstract`):**
  - Intercepts `PacketType.Play.Server.TEAMS` (`CREATE` / `ADD_ENTITIES`) for non-`pacman_edible` teams to prevent TAB or other plugins from stealing edible targets out of the red team.
  - Intercepts `PacketType.Play.Server.ENTITY_METADATA` to force bit `0x40` on glowing targets so sprint/sneak metadata never flickers glow off.
- **Post-respawn renewal:** `renewPlayer(player)` clears cached glow/team state and refreshes immediately plus 2 ticks post-teleport so respawned players always see and show fresh glow.

## Scoreboard & Quit/Rejoin Safety

- **Right-hand TAB scoreboard (`PacmanScoreboardService`):** No BossBar is used in Pacman. All live stats (`Ukuran`, `Poin`, `Nyawa`, `Hidup`, `Peringkat`, `%eventcore_time_wib%`) are shown in the right-hand scoreboard via `EventTabScoreboardService` (with `EventCore` fallback). Showing a player's scoreboard removes the registration scoreboard first so it always switches cleanly.
- **Quit & rejoin guards:**
  - Quitting mid-match cancels any pending revive task (`cancelPlayerTasks`), clears glow, restores `Attribute.SCALE` to `1.0`, removes the scoreboard, and eliminates the player.
  - Rejoining while the match is running puts eliminated players in `SPECTATOR`, restores default scale/glow, and re-shows the scoreboard.
  - Rejoining after the match ends resets `Attribute.SCALE` to `1.0`, clears glowing, and `EventCore`'s `SpawnCheckListener` restores `GameMode.SURVIVAL` for non-admin spectators.

## Architecture & Class Map

All classes live under `com.github.vanes430.pacman`, grouped by category sub-package:

| Package | Class | Responsibility |
| --- | --- | --- |
| root | `PacmanPlugin` | Lifecycle, config/messages, `EventCore` hooks, template open-validator |
| `config/` | `PacmanSettings` | Typed config parsing |
| `session/` | `PacmanSession` | Solo match state machine, lifecycle, ranking, winner recording, fireworks |
| `arena/` | `PacmanArenaService` | Template world cloning, `Difficulty.PEACEFUL`, static border, Y `59–66` RTP pool |
| `size/` | `PlayerSizeService` | Slither.io `mass -> Attribute.SCALE` & `ENTITY_INTERACTION_RANGE` scaling |
| `food/` | `FoodPelletService` | `SNOWBALL` pellet spawning (`150–300`), refill, `3.2`-block proximity pickup, scatter |
| `combat/` | `EatCombatService` | PDC `STICK` eating combat, no-drop death reset, `2×` spectator revive, elimination |
| `combat/` | `TopFiveGlowService` | PacketEvents per-viewer **RED** edible glow + Top 5 glow + packet interception |
| `sprint/` | `SprintBoostService` | Vanilla double-W sprint mass drain, snowball trail, lightweight particles |
| `ui/` | `PacmanScoreboardService` | Right-hand TAB/Bukkit scoreboard (no BossBar) |
| `listener/` | `PacmanListener` | Damage/death/eat, eater stick drop/move protection, pellet guards, quit/rejoin |

---

[← README](../README.md) | [Architecture & EventCore API](architecture.md) | [PvPBattleground](pvpbattleground.md) | [RisingLava](risinglava.md) | **Pacman** | [Commands & Permissions](commands-and-permissions.md) | [Development & Release](development-and-release.md)