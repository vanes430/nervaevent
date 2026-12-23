package com.github.vanes430.capturetheflag.flag;

import com.github.vanes430.capturetheflag.session.CtfSession;
import com.github.vanes430.capturetheflag.team.CtfTeamService;
import com.github.vanes430.eventcore.EventCore;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Manages the 3 sequential flag capture sessions (1st, 2nd, 3rd place):
 * <ul>
 *   <li>60s delay before Session 1 and between subsequent sessions.</li>
 *   <li>3x3x4 AABB capture zone with particle outline and banner marker.</li>
 *   <li>0 teams inside = reset; 2+ teams inside (contested) = reset; 1 team inside = progress to 15s.</li>
 * </ul>
 */
public final class CtfFlagZoneService {

    private static final long TICK_INTERVAL = 5L; // 0.25s

    private final CtfSession session;
    private int currentSession = 1;
    private int delayRemainingSeconds;
    private boolean flagSpawned;
    private CtfTeamService.CtfTeam capturingTeam;
    private double captureProgressSeconds;
    private int tickCounter;
    private BukkitTask task;
    private Block markerBlock;

    public CtfFlagZoneService(final CtfSession session) {
        this.session = session;
    }

    public void start() {
        currentSession = 1;
        delayRemainingSeconds = session.settings().getFlagSpawnDelaySeconds();
        flagSpawned = false;
        capturingTeam = null;
        captureProgressSeconds = 0.0;
        tickCounter = 0;
        task = Bukkit.getScheduler().runTaskTimer(session.plugin(), this::tick, TICK_INTERVAL, TICK_INTERVAL);
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        clearFlagMarker();
        flagSpawned = false;
        capturingTeam = null;
        captureProgressSeconds = 0.0;
    }

    public int getCurrentSession() {
        return currentSession;
    }

    public String getStatusText() {
        if (!flagSpawned) {
            return "<yellow>" + delayRemainingSeconds + "d";
        }
        if (capturingTeam != null && captureProgressSeconds > 0.0) {
            return capturingTeam.colorTag + format1(captureProgressSeconds) + "d/" + session.settings().getFlagCaptureSeconds() + "d";
        }
        return "<green>Aktif";
    }

    private void tick() {
        if (!session.isRunning()) {
            return;
        }
        tickCounter++;
        if (!flagSpawned) {
            if (tickCounter % 4 == 0) {
                if (delayRemainingSeconds > 0) {
                    if (delayRemainingSeconds == 60 || delayRemainingSeconds == 30
                            || delayRemainingSeconds == 10 || delayRemainingSeconds <= 5) {
                        session.plugin().getMessages().broadcast("game.flag.countdown", Map.of(
                                "session", String.valueOf(currentSession),
                                "seconds", String.valueOf(delayRemainingSeconds)));
                    }
                    delayRemainingSeconds--;
                } else {
                    spawnFlag();
                }
            }
            return;
        }

        renderZoneParticles();
        evaluateCaptureZone();
    }

    private void spawnFlag() {
        flagSpawned = true;
        capturingTeam = null;
        captureProgressSeconds = 0.0;
        World world = session.world();
        if (world != null) {
            int fx = (int) Math.floor(session.settings().getFlagX());
            int fy = (int) Math.floor(session.settings().getFlagY());
            int fz = (int) Math.floor(session.settings().getFlagZ());
            markerBlock = world.getBlockAt(fx, fy, fz);
            markerBlock.setType(Material.WHITE_BANNER, false);
        }
        String sessionStr = String.valueOf(currentSession);
        String capStr = String.valueOf(session.settings().getFlagCaptureSeconds());
        session.plugin().getMessages().broadcast("game.flag.spawned", Map.of(
                "session", sessionStr,
                "capture_seconds", capStr));
        for (Player p : session.onlineParticipants()) {
            EventCore.showTitle(session.plugin(), p, "game.flag.spawned-title", "game.flag.spawned-subtitle",
                    "session", sessionStr);
            EventCore.playSound(p, session.settings().getSounds().flagSpawn(), 0.9f, 1.0f);
        }
    }

    private void clearFlagMarker() {
        if (markerBlock != null) {
            if (markerBlock.getType() == Material.WHITE_BANNER) {
                markerBlock.setType(Material.AIR, false);
            }
            markerBlock = null;
        }
    }

    private void evaluateCaptureZone() {
        double fx = session.settings().getFlagX();
        double fy = session.settings().getFlagY();
        double fz = session.settings().getFlagZ();
        double halfW = session.settings().getFlagWidth() / 2.0;
        double halfL = session.settings().getFlagLength() / 2.0;
        double height = session.settings().getFlagHeight();

        Set<CtfTeamService.CtfTeam> teamsInside = new HashSet<>();
        Set<Player> playersInside = new HashSet<>();
        for (Player p : session.onlineAlivePlayers()) {
            if (p.getGameMode() != GameMode.SURVIVAL) {
                continue;
            }
            Location loc = p.getLocation();
            if (Math.abs(loc.getX() - fx) <= halfW
                    && Math.abs(loc.getZ() - fz) <= halfL
                    && loc.getY() >= fy
                    && loc.getY() <= fy + height) {
                CtfTeamService.CtfTeam team = session.teamService().getTeam(p.getUniqueId());
                if (team != null && !team.wonSession) {
                    teamsInside.add(team);
                    playersInside.add(p);
                }
            }
        }

        if (teamsInside.isEmpty()) {
            capturingTeam = null;
            captureProgressSeconds = 0.0;
            return;
        }

        if (teamsInside.size() >= 2) {
            capturingTeam = null;
            captureProgressSeconds = 0.0;
            for (Player p : playersInside) {
                session.plugin().getMessages().sendActionBar(p, "game.flag.contested-actionbar");
                EventCore.playSound(p, session.settings().getSounds().captureContested(), 0.6f, 0.8f);
            }
            return;
        }

        CtfTeamService.CtfTeam soleTeam = teamsInside.iterator().next();
        if (capturingTeam != soleTeam) {
            capturingTeam = soleTeam;
            captureProgressSeconds = 0.0;
        }
        captureProgressSeconds += TICK_INTERVAL / 20.0;
        double total = session.settings().getFlagCaptureSeconds();

        if (tickCounter % 4 == 0) {
            for (Player p : playersInside) {
                EventCore.playSound(p, session.settings().getSounds().captureTick(), 0.5f,
                        (float) (0.9 + 0.6 * Math.min(1.0, captureProgressSeconds / total)));
            }
        }
        Map<String, String> actionPlaceholders = Map.of(
                "team", soleTeam.name,
                "progress", format1(Math.min(total, captureProgressSeconds)),
                "total", String.valueOf((int) total));
        for (Player p : session.onlineParticipants()) {
            if (p.getLocation().distanceSquared(new Location(session.world(), fx, fy, fz)) <= 225.0) {
                session.plugin().getMessages().sendActionBar(p, "game.flag.capturing-actionbar", actionPlaceholders);
            }
        }

        if (captureProgressSeconds >= total) {
            onFlagCaptured(soleTeam);
        }
    }

    private void onFlagCaptured(final CtfTeamService.CtfTeam team) {
        clearFlagMarker();
        flagSpawned = false;
        capturingTeam = null;
        captureProgressSeconds = 0.0;

        int place = currentSession;
        team.wonSession = true;
        team.placement = place;
        session.recordWinningTeam(team, place);

        session.plugin().getMessages().broadcast("game.flag.captured", Map.of(
                "team", team.name,
                "color", team.colorTag,
                "session", String.valueOf(place),
                "rank", "Juara " + place));
        for (Player p : session.onlineParticipants()) {
            EventCore.playSound(p, session.settings().getSounds().captureWin(), 1.0f, 1.0f);
            EventCore.showTitle(session.plugin(), p, "game.flag.captured-title", "game.flag.captured-subtitle",
                    "place", String.valueOf(place));
        }

        // Winning team moves to SPECTATOR immediately with cleared inventory.
        for (Player member : session.teamService().onlineMembers(team)) {
            session.glowService().clearPlayer(member);
            member.getInventory().clear();
            member.setItemOnCursor(null);
            member.setGameMode(GameMode.SPECTATOR);
            member.setSpectatorTarget(null);
        }
        session.glowService().refreshAll();
        session.scoreboardService().updateAll();

        int maxSessions = session.settings().getFlagSessions();
        if (currentSession >= maxSessions || session.teamService().activeTeamCount() == 0) {
            session.endMatch();
            return;
        }
        currentSession++;
        delayRemainingSeconds = session.settings().getFlagSpawnDelaySeconds();
    }

    private void renderZoneParticles() {
        if (tickCounter % 2 != 0) {
            return;
        }
        World world = session.world();
        if (world == null) {
            return;
        }
        double fx = session.settings().getFlagX();
        double fy = session.settings().getFlagY();
        double fz = session.settings().getFlagZ();
        double halfW = session.settings().getFlagWidth() / 2.0;
        double halfL = session.settings().getFlagLength() / 2.0;
        double height = session.settings().getFlagHeight();
        for (double dx = -halfW; dx <= halfW; dx += halfW) {
            for (double dz = -halfL; dz <= halfL; dz += halfL) {
                if (dx == 0.0 && dz == 0.0) {
                    continue;
                }
                world.spawnParticle(Particle.END_ROD, fx + dx, fy + 0.2, fz + dz, 1, 0, 0, 0, 0);
                world.spawnParticle(Particle.END_ROD, fx + dx, fy + height, fz + dz, 1, 0, 0, 0, 0);
            }
        }
    }

    private static String format1(final double val) {
        return String.format(Locale.ROOT, "%.1f", val);
    }
}
