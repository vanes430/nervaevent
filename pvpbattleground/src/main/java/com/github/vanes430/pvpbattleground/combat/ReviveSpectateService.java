package com.github.vanes430.pvpbattleground.combat;

import com.github.vanes430.eventcore.EventCore;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

import com.github.vanes430.pvpbattleground.session.PvPBattlegroundSession;
import com.github.vanes430.pvpbattleground.team.PvPBattlegroundTeam;

/**
 * Revive countdown and teammate spectate-follow helpers for PvPBattleground.
 */
public final class ReviveSpectateService {

    private final PvPBattlegroundSession session;
    private final PvPBattlegroundCombatService combatService;
    private final Map<UUID, UUID> spectateTargets = new ConcurrentHashMap<>();
    private final Map<UUID, BukkitTask> pendingAutoRevive = new ConcurrentHashMap<>();
    private BukkitTask spectateTask;

    public ReviveSpectateService(final PvPBattlegroundSession session,
                                 final PvPBattlegroundCombatService combatService) {
        this.session = session;
        this.combatService = combatService;
    }

    /** Reset pending auto-revive tasks and spectate targets. */
    public void reset() {
        cancelAllPendingAutoRevive();
        spectateTargets.clear();
    }

    /** Start the periodic spectate-follow task when spectating is enabled. */
    public void start() {
        if (!session.settings().isSpectateEnabled()) {
            return;
        }
        spectateTask = Bukkit.getScheduler().runTaskTimer(session.plugin(),
                this::updateSpectators, 10L, 10L);
    }

    /** Stop the spectate-follow task, cancel pending revives, and detach spectators. */
    public void stop() {
        cancelAllPendingAutoRevive();
        if (spectateTask != null) {
            spectateTask.cancel();
            spectateTask = null;
        }
        for (UUID uuid : new ArrayList<>(spectateTargets.keySet())) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null && player.isOnline()
                    && player.getGameMode() == GameMode.SPECTATOR) {
                player.setSpectatorTarget(null);
            }
        }
        spectateTargets.clear();
    }

    /** Whether a teammate has a first death whose automatic revive is pending. */
    public boolean hasPendingAutoRevive(final PvPBattlegroundTeam team) {
        if (!session.settings().isReviveEnabled()) {
            return false;
        }
        PvPBattlegroundParticipantRegistry registry = session.registry();
        for (PvPBattlegroundParticipantRegistry.Participant teammate
                : registry.teamParticipants(team)) {
            if (pendingAutoRevive.containsKey(teammate.uuid)
                    || (teammate.dead && !teammate.eliminated && teammate.reviveUsed)) {
                return true;
            }
        }
        return false;
    }

    /** Whether an auto-revive task is currently pending for a player. */
    public boolean isAutoRevivePending(final UUID uuid) {
        return pendingAutoRevive.containsKey(uuid);
    }

    /** Keep the player spectating while a single configured default revive countdown runs. */
    public void startAutoReviveCountdown(
            final Player player,
            final PvPBattlegroundParticipantRegistry.Participant participant) {
        player.setGameMode(GameMode.SPECTATOR);
        player.setFireTicks(0);
        player.setFallDistance(0.0f);
        beginSpectating(player, participant, true);
        executeAutoRevive(player, participant, EventCore.getDefaultReviveCountdownSeconds());
    }

    /** Cancel a pending auto-revive task for a player. */
    public void cancelPendingAutoRevive(final UUID uuid) {
        BukkitTask task = pendingAutoRevive.remove(uuid);
        if (task != null) {
            task.cancel();
        }
    }

    /** Cancel every pending auto-revive task. */
    public void cancelAllPendingAutoRevive() {
        for (UUID uuid : new ArrayList<>(pendingAutoRevive.keySet())) {
            cancelPendingAutoRevive(uuid);
        }
    }

    /** Revive a player once, near a living teammate or at a safe arena location. */
    public void revivePlayerAutomatically(
            final Player player,
            final PvPBattlegroundParticipantRegistry.Participant participant) {
        executeAutoRevive(player, participant, 0);
    }

    /** Run the spectator revive countdown and apply the revived state on completion. */
    public void executeAutoRevive(
            final Player player,
            final PvPBattlegroundParticipantRegistry.Participant participant,
            final int countdownSeconds) {
        final UUID uuid = player.getUniqueId();
        BukkitTask task = EventCore.executeSpectatorRevive(
                session.plugin(), player, countdownSeconds,
                "game.revive.countdown-title",
                "game.revive.countdown-subtitle",
                "game.revive.used-title",
                "game.revive.used-subtitle",
                session.settings().getSounds().respawned(),
                () -> {
                    clearSpectate(uuid, player);
                    Location target = resolveAutoReviveLocation(player, participant);
                    session.scoreboardService().updateScoreboards();
                    return target;
                },
                () -> session.isRunning() && player.isOnline()
                        && participant.dead && !participant.eliminated
                        && session.registry().getParticipant(player) == participant,
                () -> {
                    cancelPendingAutoRevive(uuid);
                    if (!session.isRunning() || !player.isOnline()
                            || !participant.dead || participant.eliminated
                            || session.registry().getParticipant(player) != participant) {
                        return;
                    }
                    combatService.clearPendingDeathLocation(uuid);
                    player.setHealth(20.0);
                    player.setFoodLevel(20);
                    session.plugin().giveStarterKit(player);
                    session.registry().markRevived(uuid);
                    session.teamGlowService().refreshPlayer(player);
                    combatService.markInvulnerable(player);
                    session.plugin().getMessages().sendMessage(player, "game.revive.used");
                    session.scoreboardService().updateScoreboards();
                },
                () -> {
                    cancelPendingAutoRevive(uuid);
                    if (session.isRunning() && participant.dead && !participant.eliminated
                            && session.registry().getParticipant(player) == participant) {
                        combatService.eliminateParticipantPermanently(player, participant);
                    }
                });
        BukkitTask previous = pendingAutoRevive.put(uuid, task);
        if (previous != null) {
            previous.cancel();
        }
    }

    /** Tentukan lokasi spawn revive di dekat rekan tim hidup (acak ± radius). */
    public Location resolveAutoReviveLocation(
            final Player player,
            final PvPBattlegroundParticipantRegistry.Participant participant) {
        Player teammate = pickRandomAliveTeammate(player.getUniqueId(), participant.team);
        Location base = teammate != null ? teammate.getLocation().clone()
                : participant.team.getSpawnLocation();
        if (base == null || !session.world().equals(base.getWorld())) {
            return session.arenaService().findSafeLocation(
                    session.world(), session.arenaCenterX(), session.arenaCenterZ(), null);
        }
        Location preferred = base.clone();
        if (teammate != null && session.settings().isReviveSpawnNearTeammate()) {
            int radius = Math.max(1, session.settings().getReviveSpawnRadius());
            ThreadLocalRandom random = ThreadLocalRandom.current();
            int offsetX = random.nextInt(-radius, radius + 1);
            int offsetZ = random.nextInt(-radius, radius + 1);
            if (offsetX == 0 && offsetZ == 0) {
                offsetZ = 1;
            }
            preferred.add(offsetX, 0, offsetZ);
            if (!session.arenaService().isInsideBorder(session.world(), preferred)) {
                preferred = base.clone();
            }
        }
        return session.arenaService().findSafeLocation(
                session.world(), session.arenaCenterX(), session.arenaCenterZ(), preferred);
    }

    /** Start random teammate spectating for pending revives and eliminated players. */
    public void beginSpectating(final Player player,
                                final PvPBattlegroundParticipantRegistry.Participant participant) {
        beginSpectating(player, participant, false);
    }

    /** Start spectating a random alive teammate, optionally forcing even when disabled. */
    public void beginSpectating(final Player player,
                                final PvPBattlegroundParticipantRegistry.Participant participant,
                                final boolean force) {
        if ((!force && !session.settings().isSpectateEnabled()) || participant.team.isEliminated()
                || (!participant.dead && !participant.eliminated)) {
            return;
        }
        Player target = pickRandomAliveTeammate(player.getUniqueId(), participant.team);
        if (target != null) {
            spectateTargets.put(player.getUniqueId(), target.getUniqueId());
            player.setSpectatorTarget(target);
            sendSpectateActionBar(player, target);
            return;
        }
        spectateTargets.remove(player.getUniqueId());
        player.setSpectatorTarget(null);
        sendSelfLocationActionBar(player);
    }

    /** Update spectate targets and show the latest teammate location in the action bar. */
    public void updateSpectators() {
        if (!session.isRunning() || !session.settings().isSpectateEnabled()) {
            return;
        }
        PvPBattlegroundParticipantRegistry registry = session.registry();
        for (PvPBattlegroundParticipantRegistry.Participant participant
                : new ArrayList<>(registry.allParticipants())) {
            UUID uuid = participant.uuid;
            if ((!participant.dead && !participant.eliminated)
                    || participant.team.isEliminated()) {
                spectateTargets.remove(uuid);
                continue;
            }
            Player player = Bukkit.getPlayer(uuid);
            if (player == null || !player.isOnline()
                    || !session.world().equals(player.getWorld())) {
                spectateTargets.remove(uuid);
                continue;
            }
            if (player.getGameMode() != GameMode.SPECTATOR) {
                player.setGameMode(GameMode.SPECTATOR);
            }
            UUID targetUuid = spectateTargets.get(uuid);
            Player target = targetUuid == null ? null : Bukkit.getPlayer(targetUuid);
            if (!isValidSpectateTarget(player, participant, target)) {
                target = pickRandomAliveTeammate(uuid, participant.team);
                if (target != null) {
                    spectateTargets.put(uuid, target.getUniqueId());
                    player.setSpectatorTarget(target);
                } else {
                    spectateTargets.remove(uuid);
                    if (player.getSpectatorTarget() != null) {
                        player.setSpectatorTarget(null);
                    }
                }
            } else if (player.getSpectatorTarget() != target) {
                player.setSpectatorTarget(target);
            }
            if (target != null) {
                sendSpectateActionBar(player, target);
            } else {
                sendSelfLocationActionBar(player);
            }
        }
    }

    /** Pick a random online, alive teammate of the viewer's team. */
    public Player pickRandomAliveTeammate(final UUID viewerUuid,
                                          final PvPBattlegroundTeam team) {
        List<Player> candidates = new ArrayList<>();
        PvPBattlegroundParticipantRegistry registry = session.registry();
        for (PvPBattlegroundParticipantRegistry.Participant teammate
                : registry.teamParticipants(team)) {
            if (teammate.uuid.equals(viewerUuid) || teammate.dead || teammate.eliminated) {
                continue;
            }
            Player candidate = Bukkit.getPlayer(teammate.uuid);
            if (candidate != null && candidate.isOnline()
                    && session.world().equals(candidate.getWorld())) {
                candidates.add(candidate);
            }
        }
        if (candidates.isEmpty()) {
            return null;
        }
        return candidates.get(ThreadLocalRandom.current().nextInt(candidates.size()));
    }

    /** Whether a target is a valid alive teammate for spectating. */
    public boolean isValidSpectateTarget(
            final Player viewer,
            final PvPBattlegroundParticipantRegistry.Participant viewerParticipant,
            final Player target) {
        if (target == null || !target.isOnline()
                || target.getUniqueId().equals(viewer.getUniqueId())
                || !session.world().equals(target.getWorld())) {
            return false;
        }
        PvPBattlegroundParticipantRegistry.Participant targetParticipant =
                session.registry().getParticipant(target);
        return targetParticipant != null
                && !targetParticipant.dead
                && !targetParticipant.eliminated
                && targetParticipant.team == viewerParticipant.team;
    }

    /** Send the spectated teammate's name and coordinates in the viewer's action bar. */
    public void sendSpectateActionBar(final Player viewer, final Player target) {
        Location location = target.getLocation();
        session.plugin().getMessages().sendActionBar(viewer, "game.spectate.target", Map.of(
                "player", target.getName(),
                "x", String.valueOf(location.getBlockX()),
                "y", String.valueOf(location.getBlockY()),
                "z", String.valueOf(location.getBlockZ())));
    }

    /** Send the viewer's own coordinates in the action bar. */
    public void sendSelfLocationActionBar(final Player viewer) {
        Location location = viewer.getLocation();
        session.plugin().getMessages().sendActionBar(viewer, "game.spectate.self", Map.of(
                "x", String.valueOf(location.getBlockX()),
                "y", String.valueOf(location.getBlockY()),
                "z", String.valueOf(location.getBlockZ())));
    }

    /** Clear a player's spectate target and detach from any spectator target. */
    public void clearSpectate(final UUID uuid, final Player player) {
        spectateTargets.remove(uuid);
        if (player != null && player.isOnline()
                && player.getGameMode() == GameMode.SPECTATOR) {
            player.setSpectatorTarget(null);
        }
    }
}
