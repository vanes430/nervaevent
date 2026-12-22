package com.github.vanes430.pvpbattleground.session;

import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.registration.EventMinigame;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import com.github.vanes430.pvpbattleground.arena.BorderController;
import com.github.vanes430.pvpbattleground.PvPBattleGroundPlugin;
import com.github.vanes430.pvpbattleground.arena.PvPBattlegroundArenaService;
import com.github.vanes430.pvpbattleground.ui.PvPBattlegroundAudienceService;
import com.github.vanes430.pvpbattleground.combat.PvPBattlegroundCombatService;
import com.github.vanes430.pvpbattleground.effects.PvPBattlegroundFireworkService;
import com.github.vanes430.pvpbattleground.combat.PvPBattlegroundParticipantRegistry;
import com.github.vanes430.pvpbattleground.ui.PvPBattlegroundScoreboardService;
import com.github.vanes430.pvpbattleground.config.PvPBattlegroundSettings;
import com.github.vanes430.pvpbattleground.team.PvPBattlegroundTeam;
import com.github.vanes430.pvpbattleground.combat.PvPBattlegroundTeamGlowService;
import com.github.vanes430.pvpbattleground.spectator.SpectatorManager;

/**
 * Coordinates PvPBattleground sessions: immediate combat, border shrink,
 * the single revive, and the last team standing winning.
 */
public final class PvPBattlegroundSession {

    public enum State {
        IDLE,
        RUNNING,
        ENDED,
        FAILED
    }

    /** Status perintah {@code /event spectator} dan target acak bila berhasil. */
    public record SpectatorResult(SpectatorStatus status, Player target) {

        public enum SpectatorStatus {
            SUCCESS,
            EVENT_NOT_RUNNING,
            ALREADY_IN_EVENT,
            DISABLED,
            FULL,
            NO_TARGET,
            NOT_SPECTATING,
            FLOODGATE_DENIED,
            FLOODGATE_REQUIRED
        }

        public static SpectatorResult of(final SpectatorStatus status) {
            return new SpectatorResult(status, null);
        }
    }

    private final PvPBattleGroundPlugin plugin;
    private final PvPBattlegroundSettings settings;
    private final PvPBattlegroundArenaService arenaService;
    private final SpectatorManager spectatorManager;
    private final BorderController borderController;
    private final World world;
    private final int arenaCenterX;
    private final int arenaCenterZ;
    private final PvPBattlegroundParticipantRegistry registry;
    private final PvPBattlegroundCombatService combatService;
    private final PvPBattlegroundTeamGlowService teamGlowService;
    private final PvPBattlegroundScoreboardService scoreboardService;
    private final PvPBattlegroundAudienceService audienceService;
    private final PvPBattlegroundFireworkService fireworkService;
    private State state = State.IDLE;
    private String matchId;
    private boolean endCheckScheduled;

    public PvPBattlegroundSession(final PvPBattleGroundPlugin plugin,
                                  final PvPBattlegroundSettings settings,
                                  final PvPBattlegroundArenaService arenaService,
                                  final World world,
                                  final int arenaCenterX,
                                  final int arenaCenterZ) {
        this.plugin = plugin;
        this.settings = settings;
        this.arenaService = arenaService;
        this.world = world;
        this.arenaCenterX = arenaCenterX;
        this.arenaCenterZ = arenaCenterZ;
        this.spectatorManager = new SpectatorManager(this);
        this.borderController = new BorderController(this);
        this.registry = new PvPBattlegroundParticipantRegistry(this);
        this.scoreboardService = new PvPBattlegroundScoreboardService(this);
        this.audienceService = new PvPBattlegroundAudienceService(this);
        this.combatService = new PvPBattlegroundCombatService(this);
        this.teamGlowService = new PvPBattlegroundTeamGlowService(this);
        this.fireworkService = new PvPBattlegroundFireworkService(plugin, settings);
    }

    public State getState() {
        return state;
    }

    public boolean isRunning() {
        return state == State.RUNNING;
    }

    /**
     * Validasi pra-syarat masuk spectator tanpa memilih target atau teleport.
     * Dipakai bersama oleh {@link #joinSpectator(Player)} dan saran perintah.
     */
    public SpectatorResult.SpectatorStatus checkSpectatorJoin(final Player player) {
        return spectatorManager.checkSpectatorJoin(player);
    }

    /**
     * Masukkan pemain non-peserta sebagai spectator event yang sedang berjalan:
     * validasi lewat {@link #checkSpectatorJoin(Player)}, lalu teleport ke lokasi
     * pemain hidup acak di arena dengan mode SPECTATOR.
     */
    public SpectatorResult joinSpectator(final Player player) {
        return spectatorManager.joinSpectator(player);
    }

    /** Keluarkan spectator dari mode spectator dan kembalikan ke lobi. */
    public SpectatorResult leaveSpectator(final Player player) {
        return spectatorManager.leaveSpectator(player);
    }

    /**
     * Cek apakah plugin Floodgate terpasang dan API-nya dapat diakses.
     * Bila plugin tidak ada atau API melempar error, Floodgate dianggap tidak tersedia.
     */
    public static boolean isFloodgateAvailable() {
        return SpectatorManager.isFloodgateAvailable();
    }

    /**
     * Deteksi pemain Bedrock (Geyser/Floodgate) hanya melalui API Floodgate.
     * Tidak memakai pola prefix UUID karena dapat menghasilkan false positive.
     * Bila API tidak tersedia atau gagal, pemain dianggap Java biasa.
     */
    public static boolean isFloodgatePlayer(final Player player) {
        return SpectatorManager.isFloodgatePlayer(player);
    }

    /** Apakah pemain terdaftar sebagai spectator luar event di sesi ini. */
    public boolean isSpectator(final Player player) {
        return player != null && spectatorManager.isSpectator(player.getUniqueId());
    }

    /** Mulai sesi: daftarkan peserta dari tim, teleport langsung, dan mulai PvP. */
    public void start(final List<Player> onlineRegisteredPlayers) {
        if (state != State.IDLE) {
            return;
        }
        state = State.RUNNING;
        scoreboardService.reset();
        combatService.reset();
        spectatorManager.reset();

        List<PvPBattlegroundTeam> sessionTeams = plugin.getTeamService().teamsSnapshot();
        for (PvPBattlegroundTeam team : sessionTeams) {
            team.setEliminated(false);
            team.setSpawnLocation(null);
        }
        registry.reset(sessionTeams);

        Set<UUID> registeredIds = new HashSet<>();
        for (Player player : onlineRegisteredPlayers) {
            registeredIds.add(player.getUniqueId());
        }
        for (PvPBattlegroundTeam team : sessionTeams) {
            for (UUID memberId : new ArrayList<>(team.getMembers())) {
                Player player = Bukkit.getPlayer(memberId);
                if (player == null || !player.isOnline()
                        || !registeredIds.contains(memberId)
                        || !EventCore.isPlayerRegistered(player)) {
                    continue;
                }
                registry.registerParticipant(player, team);
                applyTeamDisplayName(player, team);
            }
            if (registry.teamParticipants(team).isEmpty()) {
                team.setEliminated(true);
            }
        }

        if (registry.onlineParticipants().isEmpty()) {
            plugin.getLogger().warning("PvPBattleground dimulai tanpa peserta — sesi diakhiri.");
            scheduleEndCheck();
            return;
        }

        plugin.getMessages().broadcast("game.started.chat", Map.of(
                "teams", String.valueOf(registry.teamsLeft()),
                "border", formatSize(settings.getBorderFinalSize()),
                "seconds", String.valueOf(settings.getBorderShrinkSeconds())));
        for (Player player : registry.onlineParticipants()) {
            EventCore.showTitle(plugin, player, "game.started.title", "game.started.subtitle",
                    "border", formatSize(settings.getBorderFinalSize()));
        }
        audienceService.playSoundToParticipants(settings.getSounds().start());
        for (Player player : registry.onlineParticipants()) {
            scoreboardService.showScoreboard(player);
        }

        for (PvPBattlegroundTeam team : sessionTeams) {
            if (team.isEliminated()) {
                continue;
            }
            Location teamSpawn = EventCore.pollNextQueuedLocation(plugin.getQueueKey());
            if (teamSpawn == null) {
                plugin.getLogger().warning("Antrean lokasi kosong — memakai lokasi aman cadangan "
                        + "untuk tim " + team.getName() + ".");
                teamSpawn = arenaService.findSafeLocation(world, arenaCenterX, arenaCenterZ, null);
            }
            team.setSpawnLocation(teamSpawn);
            List<PvPBattlegroundParticipantRegistry.Participant> members =
                    registry.teamParticipants(team);
            int memberIndex = 0;
            for (PvPBattlegroundParticipantRegistry.Participant participant : members) {
                Player player = Bukkit.getPlayer(participant.uuid);
                if (player == null || !player.isOnline()) {
                    continue;
                }
                Location spawnLocation = arenaService.spreadTeamSpawnLocation(
                        world, teamSpawn, memberIndex++);
                combatService.teleportIntoArena(player, spawnLocation);
            }
        }

        long shrinkSeconds = settings.getBorderShrinkSeconds();
        int borderSteps = settings.getBorderSteps();
        borderController.start(shrinkSeconds, borderSteps);

        combatService.start();
        teamGlowService.start();
        scoreboardService.start();
        scheduleEndCheck();
    }

    public void applyTeamDisplayName(final Player player, final PvPBattlegroundTeam team) {
        PvPBattlegroundParticipantRegistry.Participant participant =
                registry.getParticipant(player);
        if (participant == null) {
            return;
        }
        if (participant.originalDisplayName == null) {
            participant.originalDisplayName = player.displayName();
        }
        if (participant.originalPlayerListName == null) {
            participant.originalPlayerListName = player.playerListName();
        }
        Component name = Component.text("[" + team.getName() + "] ")
                .color(team.getColor().getNamedTextColor())
                .append(Component.text(player.getName())
                        .color(team.getColor().getNamedTextColor()));
        player.displayName(name);
        player.playerListName(name);
    }

    public void addPlayerToBossBar(final Player player) {
        borderController.addPlayer(player);
    }

    public void removePlayerFromBossBar(final Player player) {
        borderController.removePlayer(player);
    }

    // ------------------------------------------------------------------
    // Event handler (delegasi ke layanan domain)
    // ------------------------------------------------------------------

    public void handlePlayerDeath(final PlayerDeathEvent event) {
        combatService.handlePlayerDeath(event);
    }

    public void handlePlayerRespawn(final PlayerRespawnEvent event) {
        combatService.handlePlayerRespawn(event);
    }

    public void handlePlayerQuit(final PlayerQuitEvent event) {
        combatService.handlePlayerQuit(event);
    }

    public void handlePlayerJoin(final PlayerJoinEvent event) {
        combatService.handlePlayerJoin(event);
    }

    public void handleEntityDamage(final EntityDamageEvent event) {
        combatService.handleEntityDamage(event);
    }

    public void handleFriendlyFire(final EntityDamageByEntityEvent event) {
        combatService.handleFriendlyFire(event);
    }

    public void handlePlayerPortal(final PlayerPortalEvent event) {
        if (!isRunning()) {
            return;
        }
        if (world.equals(event.getPlayer().getWorld())) {
            event.setCancelled(true);
        }
    }


    // ------------------------------------------------------------------
    // Akhir sesi dan pembersihan
    // ------------------------------------------------------------------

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
            int teamsLeft = registry.teamsLeft();
            if (teamsLeft == 0) {
                endFailed();
            } else if (teamsLeft == 1) {
                PvPBattlegroundTeam winner = registry.lastTeamStanding();
                if (winner == null) {
                    endFailed();
                } else {
                    endSuccess(winner);
                }
            }
        });
    }

    private void endSuccess(final PvPBattlegroundTeam winner) {
        if (!isRunning()) {
            return;
        }
        state = State.ENDED;
        stopSessionTasks();
        matchId = EventCore.newMatchId();

        List<PvPBattlegroundTeam> eliminatedTeams = new ArrayList<>();
        for (PvPBattlegroundTeam team : registry.getEliminatedTeamOrder()) {
            if (team != null && team != winner) {
                eliminatedTeams.add(team);
            }
        }
        PvPBattlegroundTeam second = eliminatedTeams.isEmpty() ? null
                : eliminatedTeams.get(eliminatedTeams.size() - 1);
        PvPBattlegroundTeam third = eliminatedTeams.size() < 2 ? null
                : eliminatedTeams.get(eliminatedTeams.size() - 2);

        List<PvPBattlegroundTeam> ranking = new ArrayList<>();
        ranking.add(winner);
        if (second != null) {
            ranking.add(second);
        }
        if (third != null) {
            ranking.add(third);
        }
        recordWinners(ranking);

        String members = membersText(winner);
        plugin.getMessages().broadcast("game.winner.chat", Map.of(
                "team", winner.getName(),
                "members", members,
                "first", teamDisplayText(winner),
                "second", teamDisplayText(second),
                "third", teamDisplayText(third)));
        for (Player player : registry.onlineParticipants()) {
            EventCore.showTitle(plugin, player, "game.winner.title", "game.winner.subtitle",
                    "team", winner.getName());
        }
        List<Player> winningPlayers = new ArrayList<>();
        List<Player> losingPlayers = new ArrayList<>();
        for (Player player : registry.onlineParticipants()) {
            PvPBattlegroundParticipantRegistry.Participant participant =
                    registry.getParticipant(player);
            if (participant != null && participant.team == winner) {
                winningPlayers.add(player);
            } else {
                losingPlayers.add(player);
            }
        }
        audienceService.playSoundToPlayers(winningPlayers, settings.getSounds().win(),
                0.9f, 1.0f);
        audienceService.playSoundToPlayers(losingPlayers, settings.getSounds().lose(),
                0.5f, 0.9f);
        finishAndCleanup();
        fireworkService.start(arenaService.getLobbyLocation());
    }

    /** Catat semua anggota tim pada tiga peringkat teratas PvPBattleground. */
    private void recordWinners(final List<PvPBattlegroundTeam> ranking) {
        int maximumPlacement = Math.min(3, ranking.size());
        for (int index = 0; index < maximumPlacement; index++) {
            recordTeamWinners(ranking.get(index), index + 1);
        }
    }

    private void recordTeamWinners(final PvPBattlegroundTeam team, final int rank) {
        if (team == null) {
            return;
        }
        Set<UUID> recordedMembers = new HashSet<>();
        for (PvPBattlegroundParticipantRegistry.Participant participant
                : registry.teamParticipants(team)) {
            EventCore.recordWinner(EventMinigame.PVPBATTLEGROUND, participant.uuid,
                    participant.name, rank, "team", matchId, team.getName());
            recordedMembers.add(participant.uuid);
        }
        for (UUID memberId : team.getMembers()) {
            if (!recordedMembers.add(memberId)) {
                continue;
            }
            String name = Bukkit.getOfflinePlayer(memberId).getName();
            EventCore.recordWinner(EventMinigame.PVPBATTLEGROUND, memberId,
                    name == null ? memberId.toString() : name, rank, "team", matchId, team.getName());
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
        audienceService.playSoundToParticipants(settings.getSounds().lose(), 0.5f, 0.9f);
        finishAndCleanup();
    }

    /** Batalkan sesi berjalan (plugin disable atau reset pendaftaran). */
    public void abort() {
        teamGlowService.stop();
        fireworkService.stop();
        borderController.cancelCountdownTasks();
        if (!isRunning()) {
            borderController.removeBossBar();
            return;
        }
        state = State.ENDED;
        stopSessionTasks();
        audienceService.playSoundToParticipants(settings.getSounds().lose(), 0.5f, 0.9f);
        EventCore.stopLocationQueue(plugin.getQueueKey());
        Location lobby = arenaService.getLobbyLocation();
        for (Player player : registry.playersToMoveToLobby()) {
            player.teleport(lobby);
            registry.finalizePlayerAtLobby(player);
        }
        EventCore.deleteWorld(world.getName());
    }

    private void finishAndCleanup() {
        teamGlowService.stop();
        borderController.cancelCountdownTasks();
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
        CompletableFuture.allOf(allTeleports).whenComplete((ignored, error) ->
                plugin.getServer().getScheduler().runTask(plugin,
                        () -> EventCore.deleteWorld(worldName)));
        EventCore.resetRegistration();
    }

    private void stopSessionTasks() {
        fireworkService.stop();
        borderController.stop();
        teamGlowService.stop();
        combatService.stop();
        scoreboardService.stop();
    }

    private String teamDisplayText(final PvPBattlegroundTeam team) {
        if (team == null) {
            return "-";
        }
        return team.getName() + " (" + membersText(team) + ")";
    }

    private String membersText(final PvPBattlegroundTeam team) {
        List<String> names = new ArrayList<>();
        for (PvPBattlegroundParticipantRegistry.Participant participant
                : registry.teamParticipants(team)) {
            names.add(participant.name);
        }
        if (names.isEmpty()) {
            for (UUID member : team.getMembers()) {
                String name = Bukkit.getOfflinePlayer(member).getName();
                names.add(name == null ? member.toString() : name);
            }
        }
        return String.join(", ", names);
    }

    private static String formatSize(final double size) {
        return String.format(Locale.ROOT, "%.0f", size);
    }

    // ------------------------------------------------------------------
    // Akses paket untuk layanan domain
    // ------------------------------------------------------------------

    public PvPBattleGroundPlugin plugin() {
        return plugin;
    }

    public PvPBattlegroundSettings settings() {
        return settings;
    }

    public PvPBattlegroundArenaService arenaService() {
        return arenaService;
    }

    public SpectatorManager spectatorManager() {
        return spectatorManager;
    }

    public BorderController borderController() {
        return borderController;
    }

    public World world() {
        return world;
    }

    public int arenaCenterX() {
        return arenaCenterX;
    }

    public int arenaCenterZ() {
        return arenaCenterZ;
    }

    public PvPBattlegroundParticipantRegistry registry() {
        return registry;
    }

    public PvPBattlegroundScoreboardService scoreboardService() {
        return scoreboardService;
    }

    public PvPBattlegroundAudienceService audienceService() {
        return audienceService;
    }

    public PvPBattlegroundTeamGlowService teamGlowService() {
        return teamGlowService;
    }
}
