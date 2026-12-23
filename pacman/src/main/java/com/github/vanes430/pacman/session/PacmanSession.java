package com.github.vanes430.pacman.session;

import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.registration.EventMinigame;
import com.github.vanes430.pacman.PacmanPlugin;
import com.github.vanes430.pacman.arena.PacmanArenaService;
import com.github.vanes430.pacman.combat.EatCombatService;
import com.github.vanes430.pacman.combat.TopFiveGlowService;
import com.github.vanes430.pacman.config.PacmanSettings;
import com.github.vanes430.pacman.food.FoodPelletService;
import com.github.vanes430.pacman.size.PlayerSizeService;
import com.github.vanes430.pacman.sprint.SprintBoostService;
import com.github.vanes430.pacman.ui.PacmanScoreboardService;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Coordinates a single Pacman (Slither.io-style) solo match.
 */
public final class PacmanSession {

    public enum State { IDLE, RUNNING, ENDED, FAILED }

    public static final class Participant {
        public final UUID uuid;
        public final String name;
        public int points;
        public int respawnsRemaining;
        public boolean respawnPending;
        public boolean eliminated;

        public Participant(final UUID uuid, final String name, final int respawnsRemaining) {
            this.uuid = uuid;
            this.name = name;
            this.respawnsRemaining = respawnsRemaining;
        }
    }

    private final PacmanPlugin plugin;
    private final PacmanSettings settings;
    private final PacmanArenaService arenaService;
    private final World world;
    private final PlayerSizeService sizeService;
    private final FoodPelletService foodService;
    private final EatCombatService combatService;
    private final TopFiveGlowService glowService;
    private final SprintBoostService sprintService;
    private final PacmanScoreboardService uiService;
    private final Map<UUID, Participant> participants = new ConcurrentHashMap<>();
    private final List<UUID> eliminationOrder = new CopyOnWriteArrayList<>();
    private State state = State.IDLE;
    private boolean endCheckScheduled;
    private String matchId;

    public PacmanSession(final PacmanPlugin plugin,
                         final PacmanSettings settings,
                         final PacmanArenaService arenaService,
                         final World world) {
        this.plugin = plugin;
        this.settings = settings;
        this.arenaService = arenaService;
        this.world = world;
        this.sizeService = new PlayerSizeService(settings);
        this.foodService = new FoodPelletService(this);
        this.combatService = new EatCombatService(this);
        this.glowService = new TopFiveGlowService(this);
        this.sprintService = new SprintBoostService(this);
        this.uiService = new PacmanScoreboardService(this);
    }

    public boolean isRunning() {
        return state == State.RUNNING;
    }

    public void start(final List<Player> players) {
        if (state != State.IDLE) {
            return;
        }
        state = State.RUNNING;
        sizeService.reset();
        participants.clear();
        eliminationOrder.clear();

        int lives = settings.getRespawnLives();
        for (Player player : players) {
            if (player == null || !player.isOnline()) {
                continue;
            }
            Participant data = new Participant(player.getUniqueId(), player.getName(), lives);
            participants.put(data.uuid, data);
            Location spawn = arenaService.randomSafeLocation(world);
            player.teleportAsync(spawn).whenComplete((ok, err) ->
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (!isRunning() || !player.isOnline()) {
                            return;
                        }
                        EatCombatService.clearInventoryAndResetVitals(player);
                        combatService.giveEaterItem(player);
                        player.setGameMode(GameMode.SURVIVAL);
                        sizeService.resetSize(player);
                        combatService.markInvulnerable(player);
                        EventCore.playSound(player, settings.getSounds().start(), 0.8f, 1.0f);
                        uiService.showPlayer(player);
                    }));
        }

        foodService.start();
        sprintService.start();
        glowService.start();
        uiService.start();
        scheduleEndCheck();
    }

    public void recordElimination(final UUID uuid) {
        if (!eliminationOrder.contains(uuid)) {
            eliminationOrder.add(uuid);
        }
    }

    public void handleQuit(final Player player) {
        Participant data = participants.get(player.getUniqueId());
        if (data == null) {
            return;
        }
        combatService.cancelPlayerTasks(player.getUniqueId());
        glowService.clearPlayer(player);
        sizeService.restoreDefaultScale(player);
        uiService.removePlayer(player);
        player.getInventory().clear();
        player.setItemOnCursor(null);
        if (player.getGameMode() == GameMode.SPECTATOR) {
            player.setSpectatorTarget(null);
            player.setGameMode(GameMode.SURVIVAL);
        }
        if (!data.eliminated && isRunning()) {
            combatService.eliminatePermanently(null, data);
        }
    }

    public void handleJoin(final Player player) {
        Participant data = participants.get(player.getUniqueId());
        if (data == null || !isRunning()) {
            return;
        }
        if (data.eliminated) {
            sizeService.restoreDefaultScale(player);
            glowService.clearPlayer(player);
            player.setGameMode(GameMode.SPECTATOR);
            player.teleportAsync(arenaService.randomSafeLocation(world));
            uiService.showPlayer(player);
        }
    }

    public void scheduleEndCheck() {
        if (endCheckScheduled) {
            return;
        }
        endCheckScheduled = true;
        Bukkit.getScheduler().runTask(plugin, () -> {
            endCheckScheduled = false;
            if (!isRunning()) {
                return;
            }
            int alive = aliveCount();
            if (alive == 0) {
                endFailed();
            } else if (alive == 1) {
                endSuccess(buildRanking());
            }
        });
    }

    private List<UUID> buildRanking() {
        List<UUID> alive = new ArrayList<>();
        for (Participant p : participants.values()) {
            if (!p.eliminated) {
                alive.add(p.uuid);
            }
        }
        alive.sort(Comparator.comparingDouble((UUID u) -> sizeService.getSize(u)).reversed());
        List<UUID> ranking = new ArrayList<>(alive);
        for (int i = eliminationOrder.size() - 1; i >= 0; i--) {
            ranking.add(eliminationOrder.get(i));
        }
        return ranking;
    }

    public int rankOf(final UUID uuid) {
        List<UUID> ranking = buildRanking();
        int idx = ranking.indexOf(uuid);
        return idx >= 0 ? idx + 1 : ranking.size();
    }

    private void endSuccess(final List<UUID> ranking) {
        if (!isRunning()) {
            return;
        }
        state = State.ENDED;
        stopTasks();
        matchId = EventCore.newMatchId();
        int maxRank = Math.min(3, ranking.size());
        for (int i = 0; i < maxRank; i++) {
            UUID uuid = ranking.get(i);
            EventCore.recordWinner(EventMinigame.PACMAN, uuid, nameOf(uuid),
                    i + 1, "solo", matchId, "");
        }
        String winner = ranking.size() >= 1 ? nameOf(ranking.get(0)) : "-";
        String second = ranking.size() >= 2 ? nameOf(ranking.get(1)) : "-";
        String third = ranking.size() >= 3 ? nameOf(ranking.get(2)) : "-";
        plugin.getMessages().broadcast("game.winner.chat",
                Map.of("winner", winner, "second", second, "third", third));
        for (Player player : onlineParticipants()) {
            EventCore.showTitle(plugin, player, "game.winner.title", "game.winner.subtitle",
                    "winner", winner);
            EventCore.playSound(player, settings.getSounds().win(), 0.9f, 1.0f);
        }
        finishAndCleanup();
        var fw = settings.getFireworks();
        if (fw.enabled() && fw.durationSeconds() > 0L && fw.intervalTicks() > 0L) {
            EventCore.startFireworkShow(
                    plugin,
                    arenaService.getLobbyLocation(),
                    fw.durationSeconds(),
                    fw.intervalTicks(),
                    fw.countPerSpawn(),
                    fw.radius(),
                    fw.minPower(),
                    fw.maxPower());
        }
    }

    private void endFailed() {
        if (!isRunning()) {
            return;
        }
        state = State.FAILED;
        stopTasks();
        plugin.getMessages().broadcast("game.failed.chat");
        for (Player player : onlineParticipants()) {
            EventCore.showTitle(plugin, player, "game.failed.title", "game.failed.subtitle");
            EventCore.playSound(player, settings.getSounds().lose(), 0.7f, 0.9f);
        }
        finishAndCleanup();
    }

    public void abort() {
        if (!isRunning()) {
            return;
        }
        state = State.ENDED;
        stopTasks();
        Location lobby = arenaService.getLobbyLocation();
        for (Player player : onlineParticipants()) {
            sizeService.restoreDefaultScale(player);
            EatCombatService.clearInventoryAndResetVitals(player);
            player.setGameMode(GameMode.SURVIVAL);
            player.teleport(lobby);
        }
        arenaService.deleteArenaWorld(world.getName());
    }

    private void finishAndCleanup() {
        Location lobby = arenaService.getLobbyLocation();
        List<CompletableFuture<Boolean>> teleports = new ArrayList<>();
        for (Player player : onlineParticipants()) {
            sizeService.restoreDefaultScale(player);
            EatCombatService.clearInventoryAndResetVitals(player);
            player.setGameMode(GameMode.SURVIVAL);
            teleports.add(player.teleportAsync(lobby));
        }
        String worldName = world.getName();
        CompletableFuture.allOf(teleports.toArray(new CompletableFuture[0]))
                .whenComplete((ignored, err) -> Bukkit.getScheduler().runTask(plugin,
                        () -> arenaService.deleteArenaWorld(worldName)));
        EventCore.resetRegistration();
    }

    private void stopTasks() {
        foodService.stop();
        sprintService.stop();
        glowService.stop();
        combatService.stop();
        uiService.stop();
    }

    public String nameOf(final UUID uuid) {
        Participant p = participants.get(uuid);
        return p != null ? p.name : "-";
    }

    public Participant getParticipant(final UUID uuid) {
        return participants.get(uuid);
    }

    public int aliveCount() {
        int count = 0;
        for (Participant p : participants.values()) {
            if (!p.eliminated) {
                count++;
            }
        }
        return count;
    }

    public List<Player> onlineParticipants() {
        List<Player> list = new ArrayList<>();
        for (UUID uuid : participants.keySet()) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null && player.isOnline()) {
                list.add(player);
            }
        }
        return list;
    }

    public List<Player> onlineAlivePlayers() {
        List<Player> list = new ArrayList<>();
        for (Participant p : participants.values()) {
            if (p.eliminated) {
                continue;
            }
            Player player = Bukkit.getPlayer(p.uuid);
            if (player != null && player.isOnline()) {
                list.add(player);
            }
        }
        return list;
    }

    public PacmanPlugin plugin() { return plugin; }
    public PacmanSettings settings() { return settings; }
    public PacmanArenaService arenaService() { return arenaService; }
    public World world() { return world; }
    public PlayerSizeService sizeService() { return sizeService; }
    public FoodPelletService foodService() { return foodService; }
    public EatCombatService combatService() { return combatService; }
    public TopFiveGlowService glowService() { return glowService; }
    public PacmanScoreboardService uiService() { return uiService; }
}
