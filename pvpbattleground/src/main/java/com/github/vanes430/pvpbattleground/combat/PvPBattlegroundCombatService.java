package com.github.vanes430.pvpbattleground.combat;

import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.combat.EventInvulnerabilityTracker;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.github.vanes430.pvpbattleground.ui.PvPBattlegroundAudienceService;
import com.github.vanes430.pvpbattleground.session.PvPBattlegroundSession;
import com.github.vanes430.pvpbattleground.config.PvPBattlegroundSettings;
import com.github.vanes430.pvpbattleground.team.PvPBattlegroundTeam;

/**
 * Combat and player lifecycle for PvPBattleground: friendly fire off,
 * border damage, death, the single revive, and team elimination.
 * <p>
 * Damage handling is delegated to {@link DamageHandler} and revive/spectate
 * orchestration to {@link ReviveSpectateService}; this class keeps the
 * lifecycle entry points and team elimination state.
 */
public final class PvPBattlegroundCombatService {

    private final PvPBattlegroundSession session;
    private final DamageHandler damageHandler;
    private final ReviveSpectateService reviveSpectateService;
    private final Map<UUID, Location> pendingDeathLocations = new ConcurrentHashMap<>();
    private final EventInvulnerabilityTracker invulnerabilityTracker = new EventInvulnerabilityTracker();
    private BukkitTask borderDamageTask;

    public PvPBattlegroundCombatService(final PvPBattlegroundSession session) {
        this.session = session;
        this.damageHandler = new DamageHandler(session, this);
        this.reviveSpectateService = new ReviveSpectateService(session, this);
    }

    public void reset() {
        reviveSpectateService.reset();
        damageHandler.reset();
        pendingDeathLocations.clear();
        invulnerabilityTracker.clearAll();
    }

    /** Mulai task damage border berkala dan pembaruan spectate. */
    public void start() {
        reviveSpectateService.start();
        PvPBattlegroundSettings settings = session.settings();
        if (settings.getBorderDamage() <= 0.0) {
            return;
        }
        long interval = Math.max(1L, settings.getBorderDamageIntervalTicks());
        borderDamageTask = Bukkit.getScheduler().runTaskTimer(session.plugin(),
                this::applyBorderDamage, interval, interval);
    }

    public void stop() {
        reviveSpectateService.stop();
        if (borderDamageTask != null) {
            borderDamageTask.cancel();
            borderDamageTask = null;
        }
    }

    /** Teleport peserta ke arena, beri starter kit, dan masa kebal singkat. */
    public void teleportIntoArena(final Player player, final Location location) {
        player.teleportAsync(location).whenComplete((success, error) -> {
            if (error != null || !Boolean.TRUE.equals(success)) {
                session.plugin().getLogger().warning("Gagal teleport " + player.getName()
                        + " ke arena — pemain dieliminasi.");
                session.plugin().getServer().getScheduler().runTask(session.plugin(), () -> {
                    if (!session.isRunning()) {
                        return;
                    }
                    PvPBattlegroundParticipantRegistry.Participant participant =
                            session.registry().getParticipant(player);
                    if (participant == null || participant.eliminated) {
                        return;
                    }
                    eliminateParticipantPermanently(player, participant);
                });
                return;
            }
            session.plugin().getServer().getScheduler().runTask(session.plugin(), () -> {
                if (!session.isRunning() || !player.isOnline()) {
                    return;
                }
                PvPBattlegroundParticipantRegistry.Participant participant =
                        session.registry().getParticipant(player);
                if (participant == null || participant.eliminated) {
                    return;
                }
                prepareAlivePlayer(player);
                markInvulnerable(player);
            });
        });
    }

    /** Kondisi hidup standar: survival, health/food penuh, starter kit. */
    public void prepareAlivePlayer(final Player player) {
        damageHandler.prepareAlivePlayer(player);
    }

    public void handleEntityDamage(final EntityDamageEvent event) {
        damageHandler.handleEntityDamage(event);
    }

    /** Batalkan friendly fire (pemain atau proyektil dari rekan satu tim). */
    public void handleFriendlyFire(final EntityDamageByEntityEvent event) {
        damageHandler.handleFriendlyFire(event);
    }

    public void handlePlayerDeath(final PlayerDeathEvent event) {
        if (!session.isRunning()) {
            return;
        }
        Player player = event.getEntity();
        PvPBattlegroundParticipantRegistry registry = session.registry();
        PvPBattlegroundParticipantRegistry.Participant participant =
                registry.getParticipant(player);
        if (participant == null || participant.eliminated || participant.dead) {
            return;
        }
        event.setCancelled(true);
        UUID uuid = player.getUniqueId();
        Location deathLocation = player.getLocation().clone();
        EventCore.resetPlayerOnCancelledDeath(player, deathLocation);

        pendingDeathLocations.put(uuid, deathLocation);
        registry.putLastKnownLocation(uuid, deathLocation);

        Player killer = player.getKiller();
        PvPBattlegroundAudienceService.DeathCause cause;
        if (killer != null && !killer.getUniqueId().equals(uuid)) {
            cause = PvPBattlegroundAudienceService.DeathCause.PLAYER;
            PvPBattlegroundParticipantRegistry.Participant killerParticipant =
                    registry.getParticipant(killer);
            if (killerParticipant != null && !killerParticipant.eliminated) {
                session.scoreboardService().incrementKill(killer.getUniqueId());
            }
        } else {
            cause = damageHandler.resolveDeathCause(player, uuid);
        }
        damageHandler.clearPlayer(uuid);
        EventCore.playKillEffects(deathLocation, killer,
                session.settings().isLightningOnKillEnabled(),
                session.settings().getSounds().kill(), 0.9f, 1.3f);
        registry.markDead(uuid);
        session.teamGlowService().clearPlayerGlow(player);
        session.audienceService().broadcastKillFeed(player, player.getName(), killer, cause);

        PvPBattlegroundTeam team = participant.team;
        boolean autoRevive = session.settings().isReviveEnabled()
                && !participant.reviveUsed;
        if (!autoRevive) {
            eliminateParticipantPermanently(player, participant);
            return;
        }
        registry.markReviveUsed(uuid);
        reviveSpectateService.startAutoReviveCountdown(player, participant);
        if (registry.teamAliveCount(team) == 0
                && !reviveSpectateService.hasPendingAutoRevive(team)) {
            eliminateTeam(team);
            return;
        }
        session.scoreboardService().updateScoreboards();
    }

    public void handlePlayerRespawn(final PlayerRespawnEvent event) {
        if (!session.isRunning()) {
            return;
        }
        Player player = event.getPlayer();
        PvPBattlegroundParticipantRegistry.Participant participant =
                session.registry().getParticipant(player);
        if (participant == null) {
            return;
        }
        Location deathLocation = pendingDeathLocations.remove(player.getUniqueId());
        if (deathLocation != null) {
            event.setRespawnLocation(deathLocation);
        } else if (participant.team.getSpawnLocation() != null) {
            event.setRespawnLocation(participant.team.getSpawnLocation());
        }
        session.plugin().getServer().getScheduler().runTask(session.plugin(),
                () -> handleRespawned(player, participant, deathLocation));
    }

    private void handleRespawned(final Player player,
                                 final PvPBattlegroundParticipantRegistry.Participant participant,
                                 final Location deathLocation) {
        if (!session.isRunning() || !player.isOnline()) {
            return;
        }
        if (participant.dead || participant.eliminated) {
            session.teamGlowService().clearPlayerGlow(player);
        }
        if (participant.eliminated) {
            // Keep permanently eliminated players in spectator mode after the
            // vanilla respawn event, without scheduling another respawn.
            player.setGameMode(GameMode.SPECTATOR);
            player.setFireTicks(0);
            player.setFallDistance(0.0f);
            player.setSpectatorTarget(null);
            reviveSpectateService.beginSpectating(player, participant);
            return;
        }
        if (reviveSpectateService.isAutoRevivePending(player.getUniqueId())) {
            player.setGameMode(GameMode.SPECTATOR);
            reviveSpectateService.beginSpectating(player, participant, true);
            return;
        }
        if (deathLocation != null) {
            session.registry().putLastKnownLocation(player.getUniqueId(), deathLocation);
        }
        if (participant.dead) {
            if (session.settings().isReviveEnabled() && participant.reviveUsed) {
                reviveSpectateService.revivePlayerAutomatically(player, participant);
                return;
            }
            eliminateParticipantPermanently(player, participant);
        }
    }

    public void handlePlayerQuit(final PlayerQuitEvent event) {
        if (!session.isRunning()) {
            return;
        }
        Player player = event.getPlayer();
        session.teamGlowService().handlePlayerQuit(player);
        reviveSpectateService.cancelPendingAutoRevive(player.getUniqueId());
        session.scoreboardService().removeScoreboard(player);
        session.removePlayerFromBossBar(player);
        PvPBattlegroundParticipantRegistry registry = session.registry();
        boolean wasSpectator = registry.isSpectator(player.getUniqueId());
        registry.removeSpectator(player.getUniqueId());
        PvPBattlegroundParticipantRegistry.Participant participant =
                registry.getParticipant(player);
        if (participant != null || wasSpectator) {
            player.getInventory().clear();
            player.setItemOnCursor(null);
            if (player.getGameMode() == GameMode.SPECTATOR) {
                player.setSpectatorTarget(null);
                player.setGameMode(GameMode.SURVIVAL);
            }
        }
        if (participant == null || participant.eliminated) {
            return;
        }
        registry.putLastKnownLocation(player.getUniqueId(), player.getLocation().clone());
        pendingDeathLocations.remove(player.getUniqueId());
        damageHandler.clearPlayer(player.getUniqueId());
        invulnerabilityTracker.clear(player.getUniqueId());
        reviveSpectateService.clearSpectate(player.getUniqueId(), player);
        registry.markEliminated(player.getUniqueId());
        if (registry.teamAliveCount(participant.team) == 0
                && !reviveSpectateService.hasPendingAutoRevive(participant.team)) {
            eliminateTeam(participant.team);
        } else {
            session.scoreboardService().updateScoreboards();
            session.scheduleEndCheck();
        }
    }

    public void handlePlayerJoin(final PlayerJoinEvent event) {
        if (!session.isRunning()) {
            return;
        }
        Player player = event.getPlayer();
        PvPBattlegroundParticipantRegistry.Participant participant =
                session.registry().getParticipant(player);
        if (participant == null || (!participant.eliminated && !participant.dead)) {
            return;
        }
        session.plugin().getServer().getScheduler().runTask(session.plugin(), () -> {
            if (!session.isRunning() || !player.isOnline()) {
                return;
            }
            session.applyTeamDisplayName(player, participant.team);
            player.setGameMode(GameMode.SPECTATOR);
            session.teamGlowService().clearPlayerGlow(player);
            session.scoreboardService().showScoreboard(player);
            session.addPlayerToBossBar(player);
            Location target = session.registry().getLastKnownLocation(player.getUniqueId());
            if (target == null || !session.world().equals(target.getWorld())) {
                target = session.arenaService().findSafeLocation(
                        session.world(), session.arenaCenterX(), session.arenaCenterZ(), null);
            }
            player.teleportAsync(target).whenComplete((success, error) ->
                    session.plugin().getServer().getScheduler().runTask(session.plugin(), () -> {
                        if (!session.isRunning() || !player.isOnline()
                                || (!participant.eliminated && !participant.dead)) {
                            return;
                        }
                        if (error != null || !Boolean.TRUE.equals(success)) {
                            return;
                        }
                        reviveSpectateService.beginSpectating(player, participant);
                    }));
        });
    }

    /** Damage border berkala + peringatan action bar di luar border. */
    public void applyBorderDamage() {
        damageHandler.applyBorderDamage();
    }

    /** Remove a stored death location for a player. */
    public void clearPendingDeathLocation(final UUID uuid) {
        pendingDeathLocations.remove(uuid);
    }

    private void eliminateTeam(final PvPBattlegroundTeam team) {
        PvPBattlegroundParticipantRegistry registry = session.registry();
        for (PvPBattlegroundParticipantRegistry.Participant participant
                : registry.teamParticipants(team)) {
            reviveSpectateService.cancelPendingAutoRevive(participant.uuid);
        }
        if (team.isEliminated()) {
            return;
        }
        team.setEliminated(true);
        registry.recordTeamEliminated(team);
        for (PvPBattlegroundParticipantRegistry.Participant participant
                : registry.teamParticipants(team)) {
            registry.markEliminated(participant.uuid);
            pendingDeathLocations.remove(participant.uuid);
            damageHandler.clearPlayer(participant.uuid);
            invulnerabilityTracker.clear(participant.uuid);
            Player player = Bukkit.getPlayer(participant.uuid);
            if (player != null && player.isOnline()) {
                session.teamGlowService().clearPlayerGlow(player);
                reviveSpectateService.clearSpectate(participant.uuid, player);
                player.setGameMode(GameMode.SPECTATOR);
                player.setSpectatorTarget(null);
                player.setFireTicks(0);
                session.plugin().getMessages().sendMessage(player, "game.eliminated.chat");
            }
        }
        session.audienceService().broadcastTeamEliminated(team, registry.teamsLeft());
        session.audienceService().playSoundToPlayers(
                new ArrayList<>(Bukkit.getOnlinePlayers()),
                session.settings().getSounds().eliminated(), 0.55f, 1.0f);
        session.scoreboardService().updateScoreboards();
        session.scheduleEndCheck();
    }

    public void eliminateParticipantPermanently(
            final Player player,
            final PvPBattlegroundParticipantRegistry.Participant participant) {
        reviveSpectateService.cancelPendingAutoRevive(participant.uuid);
        if (participant.eliminated) {
            return;
        }
        PvPBattlegroundParticipantRegistry registry = session.registry();
        registry.markEliminated(participant.uuid);
        pendingDeathLocations.remove(participant.uuid);
        damageHandler.clearPlayer(participant.uuid);
        invulnerabilityTracker.clear(participant.uuid);
        reviveSpectateService.clearSpectate(participant.uuid, player);
        boolean teamStillAlive = registry.teamAliveCount(participant.team) > 0
                || reviveSpectateService.hasPendingAutoRevive(participant.team);
        if (player != null && player.isOnline()) {
            session.teamGlowService().clearPlayerGlow(player);
            player.setGameMode(GameMode.SPECTATOR);
            player.setSpectatorTarget(null);
            player.setFireTicks(0);
            session.plugin().getMessages().sendMessage(player, "game.eliminated.chat");
            EventCore.showTitle(session.plugin(), player,
                    "game.eliminated.title", "game.eliminated.subtitle");
            session.audienceService().playSoundToPlayer(player,
                    Sound.ENTITY_WITHER_HURT, 0.7f, 0.9f);
        }
        if (!teamStillAlive) {
            eliminateTeam(participant.team);
            return;
        }
        if (player != null && player.isOnline()) {
            reviveSpectateService.beginSpectating(player, participant);
        }
        session.audienceService().broadcastPlayerEliminated(participant.name, participant.team);
        session.scoreboardService().updateScoreboards();
        session.scheduleEndCheck();
    }

    public void markInvulnerable(final Player player) {
        invulnerabilityTracker.markInvulnerableSeconds(player.getUniqueId(),
                session.settings().getRespawnInvulnerabilitySeconds());
    }

    public boolean isInvulnerable(final Player player) {
        return invulnerabilityTracker.isInvulnerable(player.getUniqueId());
    }

    public void clearInvulnerability(final UUID uuid) {
        invulnerabilityTracker.clear(uuid);
    }
}
