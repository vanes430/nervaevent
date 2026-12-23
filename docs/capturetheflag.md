[← README](../README.md) | [Architecture & EventCore API](architecture.md) | [PvPBattleground](pvpbattleground.md) | [RisingLava](risinglava.md) | [Pacman](pacman.md) | **Capture The Flag** | [Commands & Permissions](commands-and-permissions.md) | [Development & Release](development-and-release.md)

---

# Capture The Flag (Team of 3)

`CaptureTheFlag` is the team-based objective PvP minigame of the **Nerva Event** suite. Registered players are grouped into **teams of 3** equipped with a full-inventory **Diamond PvP Kit**, teammate-only **PacketEvents** glowing, friendly fire disabled, and **2 respawn lives** per player (`3` total chances). Matches consist of **3 sequential flag capture sessions** over a `3×3×4` capture zone featuring a **30-frame animated waving block-flag `TextDisplay` hologram**.

- **Plugin name:** `CaptureTheFlag` (`plugin.yml`)
- **Main class:** `com.github.vanes430.capturetheflag.CaptureTheFlagPlugin`
- **Dependencies:** `depend: [EventCore, packetevents]`
- **Mode:** `team` (`EventMinigame.CAPTURETHEFLAG`)
- **Commands:** none of its own — driven by `/admineventcore` and `/event daftar` (see [Commands & Permissions](commands-and-permissions.md))

## Arena & Template World

- **Template cloning:** Copies `plugins/CaptureTheFlag/arena-template` (`arena.template-folder`) into a fresh world named `ctf_arena` (`world.name`) using `EventCore.createWorldFromTemplate(templateDir, targetWorldName)` (skipping `uid.dat` and `session.lock`). The template folder is never deleted.
- **Open-registration guard:** `CaptureTheFlagPlugin` registers an `EventCore.registerOpenValidator` callback checking that `arena-template` exists and contains `level.dat`. Registration cannot be opened (and `prepareWorld()` fails cleanly) if no valid template exists — there is no fallback to a blank `NORMAL` world.
- **World settings:** Static `250`-block world border (`arena.border-size: 250.0`) centered at `(0, 0)` (`arena.center-x`, `arena.center-z`), compatible with WorldGuard region protection.
- **RTP pool:** Spawns and respawns use `EventCore`'s `LocationQueueService` (`LOCATION_QUEUE_KEY = "capturetheflag"`), validated within `[spawn-min-y, spawn-max-y]` with a solid non-liquid floor below and passable non-liquid space above.

## Teams & Friendly Fire

- **Team formation (`CtfTeamService`):** Registered players are grouped into teams of `3` (`team-size: 3`) labeled `Tim 1`, `Tim 2`, … with distinct color tags.
- **Friendly fire:** Disabled in `CtfCombatService` on `EntityDamageByEntityEvent`, including projectiles.
- **Teammate-only glow (`CtfTeamGlowService`):** Per-viewer PacketEvents glowing with a `PacketListenerAbstract` on `ENTITY_METADATA` so teammates glow cleanly to each other without flickering and without revealing positions to enemies.
- **Winning team spectator transition:** Once a team captures a session's flag (`1` = Juara 1, `2` = Juara 2), all of its members are moved immediately into `GameMode.SPECTATOR` with cleared inventories so they do not interfere with remaining sessions.

## Diamond PvP Kit (`CtfKitService`)

Every player spawns (and respawns) with a full-inventory **Diamond PvP Kit**:

- **Armor:** Diamond Helmet, Chestplate, Leggings, Boots (`Protection IV`, `Unbreaking III`)
- **Hotbar & combat:** Diamond Sword (`Sharpness V`, `Unbreaking III`), Diamond Axe (`Sharpness V`, `Efficiency V`), Bow (`Power V`, `Punch II`, `Flame`, `Infinity`), Golden Apple ×32, Enchanted Golden Apple ×2, Ender Pearl ×16, Cobweb ×16, Water Bucket, Golden Carrot ×64
- **Offhand & utility:** Totem of Undying (offhand + spare), Shield (`Unbreaking III`), 1 Arrow, Obsidian ×32, Ladders ×64, Splash Potion of Healing II, Splash Potion of Swiftness II, Potion of Strength II

## Flag Zone & 30-Frame Animated Hologram (`CtfFlagZoneService`)

- **Zone:** `3×3×4` AABB at `(0, 60, 0)` (`Y = 60..64`, `flag.width: 3.0`, `flag.length: 3.0`, `flag.height: 4.0`) outlined with `END_ROD` corner particles and a `WHITE_BANNER` marker.
- **Sessions:** **3 sequential sessions** (`flag.sessions: 3`) with a **60-second delay** (`flag.spawn-delay-seconds: 60`) before Session 1 and between Session 1→2 and Session 2→3.
- **Capture rules (evaluated every 5 ticks):**
  - **0 teams inside:** progress resets to `0`.
  - **2+ distinct teams inside (contested):** progress resets to `0` and players in the zone are notified.
  - **Exactly 1 team inside:** progress increments smoothly toward **15 seconds** (`flag.capture-seconds: 15`). Teammates joining or leaving do not reset progress as long as at least 1 member of that team remains inside.
- **30-frame animated waving block-flag `TextDisplay` hologram:**
  - Seamless 30-frame sine-wave ASCII/block flag (pole `║` + waving cloth `█`, `▀`, `▄`) advancing every `flag.animation-interval-ticks: 40` (2 seconds).
  - Non-persistent `TextDisplay` (`Billboard.CENTER`, transparent background, shadowed) positioned above the capture zone.
  - Dynamically colored via MiniMessage: `<white>` (idle), capturing team's color tag (1 team), or `<red>` (contested).
  - Displays `⚑ SESI <session>/<total>` and live capture progress (`[████░░░░░] <seconds>s / 15s`, `✖ CONTESTED!`, or `(Kosong)`).
  - Cleanly removed when the flag is captured, when the session ends, or on `stop()`.

## Deaths, Drops, Respawns & Quit/Rejoin Safety

- **Cancelled `PlayerDeathEvent`:** No vanilla respawn screen. All non-empty armor, offhand, and inventory items are **manually dropped** at the death location for other alive players to loot, then the player's inventory is cleared.
- **Kill effects & feed:** Plays `EventCore.playKillEffects` and broadcasts the killfeed.
- **2× respawn lives:** Players start with `respawn.lives: 2` (`3` total chances):
  - Lives remaining: decrements lives and runs `EventCore.executeSpectatorRevive` (3s spectator countdown + totem pop + 3s invulnerability + safe RTP spawn + re-equip fresh Diamond PvP Kit).
  - 0 lives remaining: permanent elimination into `GameMode.SPECTATOR` with title, sound, chat, and broadcast. Ends the match early if `<= 1` active team remains.
- **Disconnect & rejoin guards:** Disconnecting during an active match eliminates **only that player** and drops their kit (teammates continue playing). Post-match rejoins reset items, glow, and spectator mode cleanly.

## Scoreboard, Winners & Fireworks

- **Right-hand TAB scoreboard (`CtfScoreboardService`):** Uses `EventTabScoreboardService`, calling `EventCore.removeScoreboard(player)` before `tabScoreboard.show(...)` so the registration scoreboard is always replaced cleanly. Displays `Tim`, `Nyawa`, `Sesi`, `Bendera`, `Tim Hidup`, and `%eventcore_time_wib%`.
- **Winners & cleanup:** Records top 3 teams via `EventCore.recordWinner(EventMinigame.CAPTURETHEFLAG, ..., "team", matchId, teamName)`, launches a lobby firework show via `EventCore.startFireworkShow(...)`, stops the location queue, and deletes `ctf_arena` after a 3-second delayed unload.

## Architecture & Class Map

All classes live under `com.github.vanes430.capturetheflag`, grouped by category sub-package:

| Package | Class | Responsibility |
| --- | --- | --- |
| root | `CaptureTheFlagPlugin` | Lifecycle, config/messages, `EventCore` hooks, template open-validator |
| `config/` | `CtfSettings` | Typed config parsing |
| `session/` | `CtfSession` | Match state machine, lifecycle, ranking, winner recording, fireworks |
| `arena/` | `CtfArenaService` | Template world cloning, static border, `LocationQueueService` RTP pool |
| `team/` | `CtfTeamService` | Teams of 3, color labels, friendly-fire lookup, `wonSession` tracking |
| `kit/` | `CtfKitService` | Full-inventory Diamond PvP Kit |
| `flag/` | `CtfFlagZoneService` | 3 flag sessions, `3×3×4` capture AABB, 30-frame waving `TextDisplay` hologram |
| `combat/` | `CtfCombatService` | Friendly fire off, manual item-drop death reset, `2×` revive, elimination |
| `combat/` | `CtfTeamGlowService` | PacketEvents per-viewer teammate glow + `ENTITY_METADATA` interceptor |
| `ui/` | `CtfScoreboardService` | Right-hand TAB/Bukkit scoreboard |
| `listener/` | `CtfListener` | Damage/projectile/death forwarding, quit/rejoin guards |

---

[← README](../README.md) | [Architecture & EventCore API](architecture.md) | [PvPBattleground](pvpbattleground.md) | [RisingLava](risinglava.md) | [Pacman](pacman.md) | **Capture The Flag** | [Commands & Permissions](commands-and-permissions.md) | [Development & Release](development-and-release.md)