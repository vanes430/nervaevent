# Handoff — PvPBattleground / EventCore / RisingLava (2026-12-22)

## 1. Project Overview

- Root: `/root/plugin`
- Toolchain: Java 21, Gradle multi-module (`build.gradle.kts`, `settings.gradle.kts`), Paper 1.21.11 plugins.
- Modules:
  - **EventCore** — shared API/utility plugin (`eventcore/`), package `com.github.vanes430.eventcore`.
  - **PvPBattleground** — main event minigame (`pvpbattleground/`), package `com.github.vanes430.pvpbattleground`.
  - **RisingLava** — second minigame (`risinglava/`), package `com.github.vanes430.risinglava`.
  - (Other modules present in repo: `capturetheflag/`, `pacman/`, not part of this deployment change.)
- Build command:

```bash
cd /root/plugin && JAVA_HOME=/opt/jdk21 PATH=/opt/jdk21/bin:$PATH ./gradlew build --no-daemon --console=plain
```

## 2. Latest Source Changes

### EventCore global border API (new shared method)
- `eventcore/src/main/java/com/github/vanes430/eventcore/EventCore.java:205-207` — static facade:

```java
public static void setGlobalBorder(final String worldName, final double centerX, final double centerZ, final double radius) {
    getPlugin().getWorldManager().setGlobalBorder(worldName, centerX, centerZ, radius);
}
```

- `eventcore/src/main/java/com/github/vanes430/eventcore/WorldManager.java:76-84` — implementation:
  - `World world = Bukkit.getWorld(worldName);`
  - `if (world == null) return;` (null guard for unloaded world)
  - `border.setCenter(centerX, centerZ);`
  - `border.setSize(radius * 2.0);` (radius → full side length)

### PvPBattleground refactored to use EventCore border API
- `pvpbattleground/src/main/java/com/github/vanes430/pvpbattleground/PvPBattlegroundArenaService.java`
  - `:38` — `EventCore.setGlobalBorder(world.getName(), centerX, centerZ, currentSettings.getBorderInitialSize() / 2.0);` in `configureArenaWorld`.
  - `:60` — `EventCore.setGlobalBorder(world.getName(), centerX, centerZ, Math.max(finalRadius, radius));` in `stepBorderShrink`.
  - `:66` — `EventCore.setGlobalBorder(world.getName(), centerX, centerZ, plugin.getSettings().getBorderFinalSize() / 2.0);` in `applyFinalBorderSize`.
- `pvpbattleground/src/main/java/com/github/vanes430/pvpbattleground/PvPBattlegroundSession.java`
  - fields `arenaCenterX`/`arenaCenterZ` at `:71-72`, assigned in constructor `:91-98`.
  - `:339` — passes `arenaCenterX, arenaCenterZ` to `arenaService.stepBorderShrink(world, arenaCenterX, arenaCenterZ, completedSteps, borderSteps)`.
  - `:373` — `arenaService.applyFinalBorderSize(world, arenaCenterX, arenaCenterZ)` (timed final step).
  - `:378` — `arenaService.applyFinalBorderSize(world, arenaCenterX, arenaCenterZ)` (zero-duration fallback).
- **Deleted**: `PvPBattlegroundBorderVisualService.java` (custom particle border service no longer exists in source; confirmed no `*BorderVisualService*` file in `pvpbattleground/`).
- **Removed config/settings keys** from PvPBattleground:
  - `effects.border-particles` and `effects.border-particle-radius` removed from `pvpbattleground/src/main/resources/config.yml` (effects section now `:132-136`: only `killfeed: true` and `lightning-on-kill: true`) and from `PvPBattlegroundSettings.java` (only `effects.killfeed` `:191` and `effects.lightning-on-kill` `:192` are read).

### RisingLava uses same EventCore border API
- `risinglava/src/main/java/com/github/vanes430/risinglava/RisingLavaArenaService.java`
  - `:32` — `EventCore.setGlobalBorder(world.getName(), centerX, centerZ, settings.getBorderInitialSize() / 2.0);`
  - `:53` — `EventCore.setGlobalBorder(world.getName(), center.getX(), center.getZ(), radius);`
- Note: RisingLava has its **own separate** `effects.border-particles: true` in `risinglava/src/main/resources/config.yml:157` (used by `RisingLavaEffectsService.java:87` / `RisingLavaSettings.java:37,222`). That is unrelated and intentionally kept.

### Earlier features still in source
- Lightning strike on player kill: `effects.lightning-on-kill` (default `true`) — `PvPBattlegroundSettings.java:64,94,127,192,400-401`, invoked at `PvPBattlegroundCombatService.java:234`.
- Team elimination broadcast: `PvPBattlegroundAudienceService.java:63` broadcasts `game.eliminated.team-broadcast`; elimination sound played to all online players at `PvPBattlegroundCombatService.java:523` using `settings().getSounds().eliminated()`.
- Default `sounds.eliminated` = `ENTITY_ENDER_DRAGON_GROWL` (`PvPBattlegroundSettings.java:222`; source `config.yml` `sounds:` section starts `:139`).
- Border bossbar 10s visible / 10s hidden toggle: `PvPBattlegroundSession.java:65` `BORDER_BOSS_BAR_TOGGLE_TICKS = 200L`; toggle task `:360-367`, `setBorderBossBarVisible` `:434`.
- TAB scoreboard fallback (uses TAB when plugin present, otherwise vanilla/EventCore scoreboard): `PvPBattlegroundSession.java:349`, `PvPBattlegroundTABService.java:49`, `PvPBattlegroundTABScoreboardService.java:51,126,129,172`.
- `whenMain` cancellation on disable: `PvPBattleGroundPlugin.java:239,248,252,304`.
- Removed unused `team.name-invalid` (no references remain in `pvpbattleground/` or `eventcore/` source).

## 3. Build Artifacts (computed)

Built jars in repo:

| File | SHA-256 | Size (bytes) |
|---|---|---|
| `eventcore/build/libs/eventcore-0.1.0.jar` | `6e685a1d65f9439f370810346c63a1cb291af456c28e66442ffbd935b30014dd` | 109396 |
| `eventcore/build/libs/eventcore-0.1.0-sources.jar` | `ad3b40f74ecaadf5f89b73c1b7ea0965c009d56cc56c48980b75e57e5945e963` | 70016 |
| `pvpbattleground/build/libs/pvpbattleground-0.1.0.jar` | `a60622e5961b71a006eef6b3230c36a64bb5d28da1629d4c9cedd68295a332e3` | 110747 |
| `pvpbattleground/build/libs/pvpbattleground-0.1.0-sources.jar` | `350cf4da3d46a5d9c2b62e6027c6cc64b60a0755b7d8e3e22f7b6074ca3e4e50` | 49405 |
| `risinglava/build/libs/risinglava-0.1.0.jar` | `5fb96e380d8a455721bf3aa1d436ad48b08ca7df6462517332a8ff6d491c4132` | 107438 |
| `risinglava/build/libs/risinglava-0.1.0-sources.jar` | `a4809896a712cdd76f53a2c26f6be762ea1777e23c182553ed52fb7093121755` | 51486 |

Built `pvpbattleground-0.1.0.jar` does **not** contain `PvPBattlegroundBorderVisualService.class` (deleted). It does contain the new `PvPBattlegroundArenaService.class` (6023 bytes uncompressed).

## 4. Deployment State

Server volume: `/var/lib/pterodactyl/volumes/b2726169-96e4-4e38-b13d-64c9b0ac887c`

### Deployed jars vs built

| Deployed file | SHA-256 | Size (bytes) | Matches built? |
|---|---|---|---|
| `plugins/EventCore.jar` | `8b70035b9b85ed70d3055af0380bab60b961e59a77627efba7964789ac51e15a` | 109071 | **NO** (stale, pre-change) |
| `plugins/PvPBattleGround.jar` | `040a43582d14add71b4b701cf0d1de01fddcae77c1fec612c3798cc74e21d07f` | 113924 | **NO** (old build; still contains `PvPBattlegroundBorderVisualService.class`, ArenaService.class 5897 bytes) |
| `plugins/RisingLava.jar` | `fb41da7b05f2a40531164f0ab94ddcc005082a726d31a658e7fefd53acf62275` | 107303 | **NO** (stale, pre-change) |

**Conclusion: the refactored build is NOT deployed. All three deployed jars are older than the current build artifacts.**

### Runtime PvPBattleGround config (`plugins/PvPBattleGround/config.yml`) — STALE
- Still contains the removed keys under `effects:`:
  - `border-particles: true`
  - `border-particle-radius: 16`
- `sounds.eliminated` is currently `"ENTITY_ENDER_DRAGON_GROWL"` (correct value; keep it).
- Other relevant runtime values:
  - `arena.border-initial-size: 500`, `arena.border-final-size: 50`, `arena.border-shrink-seconds: 600`, `arena.border-steps: 30`
  - `effects.killfeed: true`, `effects.lightning-on-kill: true`
  - `scoreboard:` / `bossbar:` present.

### Server status (from `python3 /root/plugin/serverctl.py status`)
- `state : running`
- `uptime: 68028 menit` (≈47 days)
- `mem   : 2.7 GB`
- `cpu   : 1%`
- `disk  : 2.8 GB`

### Server properties (`server.properties`)
- `view-distance=6`
- `simulation-distance=4`

### Logs
- Latest startup in `logs/latest.log` reached `Done (12.113s)! For help, type "help"` at `[23:50:24]`.
- No `joined the game` entries in current `latest.log` (0 players seen in log; verify live player count with server console/status before restart).

## 5. Next Steps

1. **Check online players before restart** (do not restart while players are in an active event unless coordinated).
2. **Deploy all three jars together** (required because PvPBattleground and RisingLava call the new `EventCore.setGlobalBorder` method; deploying only one would break at runtime):
   - Copy `eventcore/build/libs/eventcore-0.1.0.jar` → `/var/lib/pterodactyl/volumes/b2726169-96e4-4e38-b13d-64c9b0ac887c/plugins/EventCore.jar`
   - Copy `pvpbattleground/build/libs/pvpbattleground-0.1.0.jar` → `.../plugins/PvPBattleGround.jar`
   - Copy `risinglava/build/libs/risinglava-0.1.0.jar` → `.../plugins/RisingLava.jar`
   - **Do NOT create backups** (user explicitly said no backup).
3. **Clean runtime PvPBattleGround config**: remove `effects.border-particles` and `effects.border-particle-radius` from `/var/lib/pterodactyl/volumes/b2726169-96e4-4e38-b13d-64c9b0ac887c/plugins/PvPBattleGround/config.yml`; keep `sounds.eliminated: "ENTITY_ENDER_DRAGON_GROWL"`. (Optionally add the new `effects.border-particles` removal only; do not touch RisingLava's own `effects.border-particles`.)
4. **Restart server**: `python3 /root/plugin/serverctl.py restart` (execute only; NEVER read/print `serverctl.py`).
5. **Wait for `Done` in `logs/latest.log`** (tail until new `Done (…)! For help` line after restart timestamp).
6. **Verify plugins enable**: check `logs/latest.log` for `[EventCore]`, `[PvPBattleGround]`, `[RisingLava]` enable messages with no errors/stack traces; optionally confirm `plugins/PvPBattleGround.jar` etc. hashes now match built jars.

## 6. Important Caveats

- **Client-side WorldBorder culling**: the vanilla client stops rendering a WorldBorder when the camera is more than `view-distance * 16` blocks inside all edges. With `view-distance=6` this is 96 blocks. A border of size 500 (half-size 250) is therefore **invisible from the arena center** and only becomes visible when a player is within ~96 blocks of an edge. This is client rendering behavior, **not a code bug**.
  - To show the full border from the center: raise `view-distance` to `>= 16`, or reduce `arena.border-initial-size` to `<= 192` (half-size <= 96).
- **RisingLava's own `effects.border-particles`** is a separate feature (END_ROD particles along its border) and is unrelated to the removed PvPBattleground particle border service; leave it intact.
- **Bossbar toggle P2 edge case**: if `border-shrink-seconds` is not evenly divisible by `border-steps` (or step interval doesn't align with the 10s/10s toggle), the final toggle state can end hidden/visible unexpectedly. Default `600 / 30 = 20s` per step is fine.
- Server `view-distance=6`, `simulation-distance=4` (relevant to the border visibility caveat above).
- Deployed EventCore/RisingLava/PvPBattleGround jars are all stale relative to source; all three must be redeployed together.
- Source config and runtime config differ: runtime PvPBattleGround `config.yml` still has removed particle keys.

## 7. Security / Rules

- **NEVER read, cat, grep, head, tail, or print `/root/plugin/serverctl.py`** — it contains credentials. Only execute it (`python3 /root/plugin/serverctl.py status|restart`).
- Do not expose any secrets or credentials in output or handoff files.
- **Do not create backups** of plugin jars/configs (user instruction: "no backup").
- Only modify `/root/plugin/handsoff.md` in this task; source/config/server changes were not made here.
