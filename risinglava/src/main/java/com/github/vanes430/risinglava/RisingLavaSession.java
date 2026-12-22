package com.github.vanes430.risinglava;

import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.EventMinigame;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.FurnaceStartSmeltEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.plugin.IllegalPluginAccessException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Koordinator sesi RisingLava: state machine (PHASE1 → TRANSITION → PHASE2),
 * siklus hidup sesi, dan delegasi ke layanan domain (peserta, fase, bahaya,
 * papan skor, audiens, respawn).
 */
public final class RisingLavaSession {

    public enum State {
        IDLE,
        PHASE1,
        TRANSITION,
        PHASE2,
        ENDED,
        FAILED
    }

    private final RisingLavaPlugin plugin;
    private final RisingLavaSettings settings;
    private final RisingLavaArenaService arenaService;
    private final RisingLavaFireworkService fireworkService;
    private final World world;
    private final int arenaCenterX;
    private final int arenaCenterZ;
    private final RisingLavaParticipantRegistry registry;
    private final RisingLavaPhaseController phaseController;
    private final RisingLavaHazardService hazardService;
    private final RisingLavaScoreboardService scoreboardService;
    private final RisingLavaAudienceService audienceService;
    private final RisingLavaRespawnService respawnService;
    private final RisingLavaEffectsService effectsService;
    private State state = State.IDLE;
    private String matchId;
    private boolean endCheckScheduled;

    public RisingLavaSession(final RisingLavaPlugin plugin,
                             final RisingLavaSettings settings,
                             final RisingLavaArenaService arenaService,
                             final World world,
                             final int arenaCenterX,
                             final int arenaCenterZ) {
        this.plugin = plugin;
        this.settings = settings;
        this.arenaService = arenaService;
        this.world = world;
        this.arenaCenterX = arenaCenterX;
        this.arenaCenterZ = arenaCenterZ;
        this.registry = new RisingLavaParticipantRegistry(this);
        this.scoreboardService = new RisingLavaScoreboardService(this);
        this.respawnService = new RisingLavaRespawnService(this);
        this.hazardService = new RisingLavaHazardService(this);
        this.phaseController = new RisingLavaPhaseController(this);
        this.audienceService = new RisingLavaAudienceService(this);
        this.fireworkService = new RisingLavaFireworkService(plugin, settings);
        this.effectsService = new RisingLavaEffectsService(plugin, settings, world,
                arenaCenterX, arenaCenterZ, settings.getArenaRadius(),
                registry::onlineParticipants);
    }

    public State getState() {
        return state;
    }

    void setState(final State state) {
        this.state = state;
    }

    public boolean isRunning() {
        return state == State.PHASE1 || state == State.TRANSITION || state == State.PHASE2;
    }

    /** Start the session: register participants, teleport them in, begin Phase 1. */
    public void start(final List<Player> players) {
        if (state != State.IDLE) {
            return;
        }
        state = State.PHASE1;
        scoreboardService.reset();
        respawnService.reset();
        hazardService.reset();
        registry.reset();
        registry.registerPlayers(players);
        if (registry.isEmpty()) {
            plugin.getLogger().warning("RisingLava started without participants — ending session.");
            scheduleEndCheck();
            return;
        }
        // Hitung lavaStartY sekali sebelum antrean lokasi di-poll (dipakai
        // untuk cek eliminasi Fase 1 dan konstruktor RisingLavaLavaRiser).
        phaseController.initializeLavaStartY();
        plugin.getMessages().broadcast("game.phase1.started-chat",
                Map.of("minutes", String.valueOf(settings.getPhase1Seconds() / 60)));
        // Tugas detak didaftarkan sebelum refresh EventCore agar tiap tick
        // placeholder sudah terbaru saat EventCore merender (tetap 1×/detik).
        scoreboardService.start();
        for (Player player : players) {
            scoreboardService.showScoreboard(player);
        }
        for (Player player : players) {
            Location location = EventCore.pollNextQueuedLocation(plugin.getQueueKey());
            if (location == null) {
                plugin.getLogger().warning("Location queue is empty — cannot teleport "
                        + player.getName() + " into the arena.");
                RisingLavaParticipantRegistry.Participant participant =
                        registry.getParticipant(player);
                if (participant != null && !participant.eliminated) {
                    respawnService.eliminateWithCause(player, participant,
                            RisingLavaParticipantRegistry.EliminationCause.OTHER, true);
                }
                continue;
            }
            respawnService.teleportIntoArena(player, location);
        }
        audienceService.playSoundToParticipants(settings.getSounds().phase1Start());
        phaseController.startPhase1Timer();
        respawnService.startBuffRenewal();
        hazardService.start();
        scheduleEndCheck();
    }

    // ------------------------------------------------------------------
    // Event handlers (delegasi ke layanan domain)
    // ------------------------------------------------------------------

    public void handlePlayerDeath(final PlayerDeathEvent event) {
        respawnService.handlePlayerDeath(event);
    }

    public void handlePlayerRespawn(final PlayerRespawnEvent event) {
        respawnService.handlePlayerRespawn(event);
    }

    public void handlePlayerQuit(final PlayerQuitEvent event) {
        registry.handlePlayerQuit(event);
    }

    public void handlePlayerJoin(final PlayerJoinEvent event) {
        registry.handlePlayerJoin(event);
    }

    public void handleEntityDamage(final EntityDamageEvent event) {
        hazardService.handleEntityDamage(event);
    }

    public void handlePlayerPortal(final PlayerPortalEvent event) {
        hazardService.handlePlayerPortal(event);
    }

    public void handleFurnaceSmelt(final FurnaceStartSmeltEvent event) {
        hazardService.handleFurnaceSmelt(event);
    }

    // ------------------------------------------------------------------
    // End conditions & cleanup
    // ------------------------------------------------------------------

    void scheduleEndCheck() {
        if (endCheckScheduled) {
            return;
        }
        endCheckScheduled = true;
        Bukkit.getScheduler().runTask(plugin, () -> {
            endCheckScheduled = false;
            if (!isRunning()) {
                return;
            }
            int aliveCount = registry.aliveCount();
            if (aliveCount == 0) {
                endFailed();
            } else if (aliveCount == 1) {
                endSuccess(buildRanking());
            }
        });
    }

    /**
     * Peringkat akhir: pemain yang masih hidup (diurutkan dari kill terbanyak)
     * lalu pemain tereliminasi dari yang terakhir tereliminasi.
     */
    private List<UUID> buildRanking() {
        List<UUID> alive = new ArrayList<>();
        for (RisingLavaParticipantRegistry.Participant participant
                : registry.allParticipants()) {
            if (!participant.eliminated) {
                alive.add(participant.uuid);
            }
        }
        alive.sort((first, second) -> Integer.compare(
                scoreboardService.getKills(second), scoreboardService.getKills(first)));
        List<UUID> ranking = new ArrayList<>(alive);
        List<UUID> eliminationOrder = registry.eliminationOrder();
        for (int index = eliminationOrder.size() - 1; index >= 0; index--) {
            ranking.add(eliminationOrder.get(index));
        }
        return ranking;
    }

    /** Akhiri Fase 2 dengan peringkat pemain yang masih hidup saat ini. */
    void endWithCurrentRanking() {
        if (!isRunning()) {
            return;
        }
        List<UUID> ranking = buildRanking();
        if (ranking.isEmpty()) {
            endFailed();
            return;
        }
        endSuccess(ranking);
    }

    private void endSuccess(final List<UUID> ranking) {
        if (!isRunning()) {
            return;
        }
        if (ranking.isEmpty()) {
            endFailed();
            return;
        }
        state = State.ENDED;
        stopSessionTasks();
        matchId = EventCore.newMatchId();
        recordWinners(ranking);
        String winnerName = registry.nameOf(ranking.get(0));
        String secondName = ranking.size() >= 2 ? registry.nameOf(ranking.get(1)) : "-";
        String thirdName = ranking.size() >= 3 ? registry.nameOf(ranking.get(2)) : "-";
        plugin.getMessages().broadcast("game.winner.chat", Map.of(
                "winner", winnerName, "second", secondName, "third", thirdName));
        for (Player player : registry.onlineParticipants()) {
            EventCore.showTitle(plugin, player, "game.winner.title", "game.winner.subtitle",
                    "winner", winnerName);
        }
        audienceService.playSoundToParticipants(settings.getSounds().win());
        finishAndCleanup();
        startFireworkShow();
        audienceService.startWinnerDisplay(winnerName, secondName, thirdName);
    }

    /** Catat tiga pemain teratas sebagai pemenang RisingLava di EventCore. */
    private void recordWinners(final List<UUID> ranking) {
        int maximumPlacement = Math.min(3, ranking.size());
        for (int index = 0; index < maximumPlacement; index++) {
            UUID playerUuid = ranking.get(index);
            EventCore.recordWinner(EventMinigame.RISINGLAVA, playerUuid,
                    registry.nameOf(playerUuid), index + 1, "solo", matchId, "");
        }
    }

    private void endFailed() {
        if (!isRunning()) {
            return;
        }
        state = State.FAILED;
        stopSessionTasks();
        plugin.getMessages().broadcast("game.failed.chat");
        for (Player player : registry.onlineParticipants()) {
            EventCore.showTitle(plugin, player, "game.failed.title", "game.failed.subtitle");
        }
        audienceService.playSoundToParticipants(settings.getSounds().lose());
        finishAndCleanup();
    }

    /** Abort a running session (plugin disable or registration reset). */
    public void abort() {
        fireworkService.stop();
        audienceService.stopWinnerDisplay();
        if (!isRunning()) {
            respawnService.stop();
            return;
        }
        state = State.ENDED;
        stopSessionTasks();
        EventCore.stopLocationQueue(plugin.getQueueKey());
        Location lobby = arenaService.getLobbyLocation();
        for (Player player : registry.playersToMoveToLobby()) {
            player.teleport(lobby);
            registry.finalizePlayerAtLobby(player);
        }
        String worldName = world.getName();
        phaseController.whenIdle().whenComplete((ignored, error) -> {
            if (!plugin.isEnabled()) {
                return;
            }
            try {
                plugin.getServer().getScheduler().runTask(plugin,
                        () -> EventCore.deleteWorld(worldName));
            } catch (IllegalPluginAccessException exception) {
                // plugin is disabling — next start deletes the old world anyway
            }
        });
    }

    private void finishAndCleanup() {
        EventCore.stopLocationQueue(plugin.getQueueKey());
        Location lobby = arenaService.getLobbyLocation();
        List<CompletableFuture<Boolean>> teleports = new ArrayList<>();
        for (Player player : registry.playersToMoveToLobby()) {
            CompletableFuture<Boolean> teleport = player.teleportAsync(lobby);
            teleport.whenComplete((success, error) -> plugin.getServer().getScheduler().runTask(
                    plugin, () -> registry.finalizePlayerAtLobby(player)));
            teleports.add(teleport);
        }
        CompletableFuture<Void> allTeleports = CompletableFuture.allOf(
                teleports.toArray(new CompletableFuture[0]));
        String worldName = world.getName();
        CompletableFuture.allOf(phaseController.whenIdle(), allTeleports).whenComplete(
                (ignored, error) -> plugin.getServer().getScheduler().runTask(
                        plugin, () -> EventCore.deleteWorld(worldName)));
        EventCore.resetRegistration();
    }

    /** Mulai pesta kembang api 30 detik di lokasi lobi setelah pemenang ditentukan. */
    private void startFireworkShow() {
        fireworkService.start(arenaService.getLobbyLocation());
    }

    private void stopSessionTasks() {
        fireworkService.stop();
        audienceService.stopWinnerDisplay();
        phaseController.cancelTimers();
        hazardService.stop();
        respawnService.stop();
        scoreboardService.stop();
        effectsService.stop();
        phaseController.stopWorld();
    }

    // ------------------------------------------------------------------
    // Akses paket untuk layanan domain
    // ------------------------------------------------------------------

    RisingLavaPlugin plugin() {
        return plugin;
    }

    RisingLavaSettings settings() {
        return settings;
    }

    RisingLavaArenaService arenaService() {
        return arenaService;
    }

    World world() {
        return world;
    }

    int arenaCenterX() {
        return arenaCenterX;
    }

    int arenaCenterZ() {
        return arenaCenterZ;
    }

    RisingLavaParticipantRegistry registry() {
        return registry;
    }

    RisingLavaPhaseController phaseController() {
        return phaseController;
    }

    RisingLavaScoreboardService scoreboardService() {
        return scoreboardService;
    }

    RisingLavaAudienceService audienceService() {
        return audienceService;
    }

    RisingLavaRespawnService respawnService() {
        return respawnService;
    }

    RisingLavaEffectsService effectsService() {
        return effectsService;
    }
}
