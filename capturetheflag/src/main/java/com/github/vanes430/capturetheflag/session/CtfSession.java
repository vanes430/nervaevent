package com.github.vanes430.capturetheflag.session;

import com.github.vanes430.capturetheflag.CaptureTheFlagPlugin;
import com.github.vanes430.capturetheflag.arena.CtfArenaService;
import com.github.vanes430.capturetheflag.combat.CtfCombatService;
import com.github.vanes430.capturetheflag.combat.CtfTeamGlowService;
import com.github.vanes430.capturetheflag.config.CtfSettings;
import com.github.vanes430.capturetheflag.flag.CtfFlagZoneService;
import com.github.vanes430.capturetheflag.kit.CtfKitService;
import com.github.vanes430.capturetheflag.team.CtfTeamService;
import com.github.vanes430.capturetheflag.ui.CtfScoreboardService;
import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.effects.FireworksConfig;
import com.github.vanes430.eventcore.registration.EventMinigame;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Orchestrates one Capture The Flag match session.
 */
public final class CtfSession {

    private final CaptureTheFlagPlugin plugin;
    private final CtfSettings settings;
    private final CtfArenaService arenaService;
    private final World world;
    private final CtfTeamService teamService;
    private final CtfCombatService combatService;
    private final CtfTeamGlowService glowService;
    private final CtfFlagZoneService flagService;
    private final CtfScoreboardService scoreboardService;
    private final List<CtfTeamService.CtfTeam> winningTeams = new ArrayList<>();
    private final String matchId;
    private boolean running;
    private boolean endCheckScheduled;

    public CtfSession(final CaptureTheFlagPlugin plugin,
                      final CtfSettings settings,
                      final CtfArenaService arenaService,
                      final World world) {
        this.plugin = plugin;
        this.settings = settings;
        this.arenaService = arenaService;
        this.world = world;
        this.teamService = new CtfTeamService();
        this.combatService = new CtfCombatService(this);
        this.glowService = new CtfTeamGlowService(this);
        this.flagService = new CtfFlagZoneService(this);
        this.scoreboardService = new CtfScoreboardService(this);
        this.matchId = EventCore.newMatchId();
    }

    public void start() {
        running = true;
        List<Player> players = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (EventCore.isPlayerRegistered(p)) {
                players.add(p);
            }
        }
        teamService.assignTeams(players, settings.getTeamSize());
        for (Player player : players) {
            combatService.initPlayer(player);
            CtfTeamService.CtfTeam team = teamService.getTeam(player.getUniqueId());
            if (team != null) {
                plugin.getMessages().sendMessage(player, "game.team.assigned", Map.of(
                        "team", team.name,
                        "color", team.colorTag));
            }
            CtfCombatService.resetVitals(player);
            CtfKitService.giveKit(player);
            player.setGameMode(GameMode.SURVIVAL);
            combatService.markInvulnerable(player);
            Location spawn = arenaService.randomSafeLocation(world);
            player.teleportAsync(spawn);
            EventCore.playSound(player, settings.getSounds().start(), 1.0f, 1.0f);
        }
        glowService.start();
        scoreboardService.start();
        flagService.start();
    }

    public void abort() {
        if (!running) {
            return;
        }
        running = false;
        flagService.stop();
        glowService.stop();
        scoreboardService.stop();
        combatService.stop();
        returnAllToLobby();
        arenaService.deleteArenaWorld(world.getName());
    }

    public void recordWinningTeam(final CtfTeamService.CtfTeam team, final int placement) {
        winningTeams.add(team);
        for (UUID uuid : team.members) {
            Player p = Bukkit.getPlayer(uuid);
            String name = p != null ? p.getName() : uuid.toString();
            EventCore.recordWinner(EventMinigame.CAPTURETHEFLAG, uuid, name, placement,
                    "team", matchId, team.name);
        }
    }

    public void handleQuit(final Player player) {
        if (!running) {
            return;
        }
        CtfTeamService.CtfTeam team = teamService.getTeam(player.getUniqueId());
        if (team == null) {
            return;
        }
        scoreboardService.removePlayer(player);
        glowService.clearPlayer(player);
        if (!team.wonSession && !teamService.isEliminated(player.getUniqueId())) {
            combatService.dropAndClearInventory(player, player.getLocation());
            combatService.eliminatePermanently(player, team, true);
        } else {
            player.getInventory().clear();
            player.setItemOnCursor(null);
            if (player.getGameMode() == GameMode.SPECTATOR) {
                player.setSpectatorTarget(null);
                player.setGameMode(GameMode.SURVIVAL);
            }
        }
    }

    public void handleJoin(final Player player) {
        if (!running) {
            return;
        }
        CtfTeamService.CtfTeam team = teamService.getTeam(player.getUniqueId());
        if (team == null) {
            return;
        }
        if (team.wonSession || teamService.isEliminated(player.getUniqueId())) {
            player.getInventory().clear();
            player.setItemOnCursor(null);
            player.setGameMode(GameMode.SPECTATOR);
            player.teleportAsync(arenaService.randomSafeLocation(world));
            scoreboardService.showPlayer(player);
        }
    }

    public void scheduleEndCheck() {
        if (endCheckScheduled || !running) {
            return;
        }
        endCheckScheduled = true;
        Bukkit.getScheduler().runTask(plugin, () -> {
            endCheckScheduled = false;
            if (!running) {
                return;
            }
            if (teamService.activeTeamCount() <= 1 && !winningTeams.isEmpty()) {
                endMatch();
            } else if (teamService.activeTeamCount() == 0) {
                endMatch();
            }
        });
    }

    public void endMatch() {
        if (!running) {
            return;
        }
        running = false;
        flagService.stop();
        glowService.stop();
        scoreboardService.stop();
        combatService.stop();

        String first = winningTeams.size() >= 1 ? winningTeams.get(0).name : "-";
        String second = winningTeams.size() >= 2 ? winningTeams.get(1).name : "-";
        String third = winningTeams.size() >= 3 ? winningTeams.get(2).name : "-";

        if (winningTeams.isEmpty()) {
            plugin.getMessages().broadcast("game.failed.chat");
            for (Player p : Bukkit.getOnlinePlayers()) {
                EventCore.showTitle(plugin, p, "game.failed.title", "game.failed.subtitle");
                EventCore.playSound(p, settings.getSounds().lose(), 1.0f, 1.0f);
            }
        } else {
            plugin.getMessages().broadcast("game.winner.chat", Map.of(
                    "winner", first,
                    "second", second,
                    "third", third));
            for (Player p : Bukkit.getOnlinePlayers()) {
                EventCore.showTitle(plugin, p, "game.winner.title", "game.winner.subtitle", "winner", first);
                EventCore.playSound(p, settings.getSounds().win(), 1.0f, 1.0f);
            }
            FireworksConfig fw = settings.getFireworks();
            Location lobby = arenaService.getLobbyLocation();
            if (fw != null && fw.enabled() && lobby != null) {
                EventCore.startFireworkShow(plugin, lobby, fw.durationSeconds(),
                        fw.intervalTicks(), fw.countPerSpawn(), fw.radius(), fw.minPower(), fw.maxPower());
            }
        }

        returnAllToLobby();
        arenaService.deleteArenaWorld(world.getName());
        EventCore.resetRegistration();
    }

    private void returnAllToLobby() {
        Location lobby = arenaService.getLobbyLocation();
        for (Player p : onlineParticipants()) {
            p.getInventory().clear();
            p.setItemOnCursor(null);
            p.setGameMode(GameMode.SURVIVAL);
            p.setSpectatorTarget(null);
            CtfCombatService.resetVitals(p);
            if (lobby != null) {
                p.teleportAsync(lobby);
            }
        }
    }

    public List<Player> onlineParticipants() {
        List<Player> list = new ArrayList<>();
        for (CtfTeamService.CtfTeam team : teamService.allTeams()) {
            list.addAll(teamService.onlineMembers(team));
        }
        return list;
    }

    public List<Player> onlineAlivePlayers() {
        List<Player> list = new ArrayList<>();
        for (CtfTeamService.CtfTeam team : teamService.activeTeams()) {
            for (Player p : teamService.onlineMembers(team)) {
                if (!teamService.isEliminated(p.getUniqueId())) {
                    list.add(p);
                }
            }
        }
        return list;
    }

    public boolean isRunning() { return running; }
    public CaptureTheFlagPlugin plugin() { return plugin; }
    public CtfSettings settings() { return settings; }
    public CtfArenaService arenaService() { return arenaService; }
    public World world() { return world; }
    public CtfTeamService teamService() { return teamService; }
    public CtfCombatService combatService() { return combatService; }
    public CtfTeamGlowService glowService() { return glowService; }
    public CtfFlagZoneService flagService() { return flagService; }
    public CtfScoreboardService scoreboardService() { return scoreboardService; }
}
