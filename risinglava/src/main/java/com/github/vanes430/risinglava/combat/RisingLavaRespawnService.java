package com.github.vanes430.risinglava.combat;

import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.combat.EventInvulnerabilityTracker;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import com.github.vanes430.risinglava.session.RisingLavaSession;

/**
 * Kematian, respawn, revive, eliminasi, dan masa kebal damage RisingLava.
 */
public final class RisingLavaRespawnService {

    private final RisingLavaSession session;
    private final Map<UUID, Location> pendingDeathLocations = new ConcurrentHashMap<>();
    private final Map<UUID, BukkitTask> respawnTasks = new ConcurrentHashMap<>();
    private final EventInvulnerabilityTracker invulnerabilityTracker = new EventInvulnerabilityTracker();
    private final Map<UUID, RisingLavaParticipantRegistry.EliminationCause> pendingDeathCauses =
            new ConcurrentHashMap<>();
    private final Map<UUID, String> pendingDeathKillers = new ConcurrentHashMap<>();
    private final Map<UUID, RisingLavaParticipantRegistry.EliminationCause> lastDamageCauses =
            new ConcurrentHashMap<>();
    private final Set<UUID> killFeedBroadcastDeaths = ConcurrentHashMap.newKeySet();
    private BukkitTask buffTask;

    public RisingLavaRespawnService(final RisingLavaSession session) {
        this.session = session;
    }

    /** Cancel all pending work and clear death/revive tracking before a new session. */
    public void reset() {
    stop();
    }

    /** Stop buffs and countdowns and clear all pending death/revive state. */
    public void stop() {
    stopBuffRenewal();
    cancelAllRespawnTasks();
        pendingDeathLocations.clear();
        pendingDeathCauses.clear();
        pendingDeathKillers.clear();
        lastDamageCauses.clear();
        killFeedBroadcastDeaths.clear();
        invulnerabilityTracker.clearAll();
        for (RisingLavaParticipantRegistry.Participant participant
                : session.registry().allParticipants()) {
            participant.respawnPending = false;
        }
    }

    /** Perbarui buff Haste untuk semua pemain hidup secara berkala. */
    public void startBuffRenewal() {
        long renewTicks = Math.max(1L, session.settings().getHasteRenewTicks());
        buffTask = Bukkit.getScheduler().runTaskTimer(session.plugin(), () -> {
            if (!session.isRunning()) {
                return;
            }
            for (Player player : session.registry().onlineAlivePlayers()) {
                applyHaste(player);
            }
        }, renewTicks, renewTicks);
    }

    public void stopBuffRenewal() {
        cancelTask(buffTask);
        buffTask = null;
    }

    /** Teleport peserta ke arena dan siapkan kondisi hidupnya. */
    public void teleportIntoArena(final Player player, final Location location) {
        session.plugin().giveStarterKit(player);
        player.teleportAsync(location).whenComplete((success, error) -> {
            if (error != null || !Boolean.TRUE.equals(success)) {
                session.plugin().getLogger().warning("Could not teleport " + player.getName()
                        + " into the arena — eliminating player.");
                session.plugin().getServer().getScheduler().runTask(session.plugin(), () -> {
                    if (!session.isRunning()) {
                        return;
                    }
                    RisingLavaParticipantRegistry.Participant participant =
                            session.registry().getParticipant(player);
                    if (participant == null || participant.eliminated) {
                        return;
                    }
    eliminateWithCause(player, participant,
                            RisingLavaParticipantRegistry.EliminationCause.OTHER, true);
                });
                return;
            }
            session.plugin().getServer().getScheduler().runTask(session.plugin(), () -> {
                if (!session.isRunning() || !player.isOnline()) {
                    return;
                }
    prepareAlivePlayer(player);
            });
        });
    }

    /** Siapkan kondisi pemain hidup: survival, health/food penuh, Haste. */
    public void prepareAlivePlayer(final Player player) {
        player.setGameMode(GameMode.SURVIVAL);
        resetVitals(player);
        applyHaste(player);
    }

    /** Restore combat vitals without leaving death or potion effects behind. */
    private static void resetVitals(final Player player) {
        for (PotionEffect effect : new ArrayList<>(player.getActivePotionEffects())) {
            player.removePotionEffect(effect.getType());
        }
        AttributeInstance maxHealth = player.getAttribute(Attribute.MAX_HEALTH);
        player.setHealth(maxHealth != null ? maxHealth.getValue() : 20.0);
        player.setFoodLevel(20);
        player.setSaturation(20.0f);
        player.setFireTicks(0);
        player.setFallDistance(0.0f);
    }

    private void applyHaste(final Player player) {
        player.addPotionEffect(new PotionEffect(PotionEffectType.HASTE,
                session.settings().getHasteDurationTicks(),
                session.settings().getHasteAmplifier(),
                false, false, true), true);
    }

    public void handlePlayerDeath(final PlayerDeathEvent event) {
        if (!session.isRunning()) {
            return;
        }
        Player player = event.getEntity();
        RisingLavaParticipantRegistry registry = session.registry();
        RisingLavaParticipantRegistry.Participant participant =
                registry.getParticipant(player);
        if (participant == null || participant.eliminated) {
            return;
        }

        // Keep the player in the world and handle the death completely ourselves.
        event.setCancelled(true);
        cancelRespawnTask(player.getUniqueId());
        Location deathLocation = player.getLocation().clone();
        pendingDeathLocations.put(player.getUniqueId(), deathLocation);
        registry.putLastKnownLocation(player.getUniqueId(), deathLocation);
        RisingLavaParticipantRegistry.EliminationCause trackedCause =
                lastDamageCauses.remove(player.getUniqueId());
        Player killer = player.getKiller();
        boolean playerKill = killer != null
                && !killer.getUniqueId().equals(player.getUniqueId());
        RisingLavaParticipantRegistry.EliminationCause deathCause;
        if (playerKill) {
            deathCause = RisingLavaParticipantRegistry.EliminationCause.PLAYER;
            pendingDeathCauses.put(player.getUniqueId(), deathCause);
            pendingDeathKillers.put(player.getUniqueId(), killer.getName());
            RisingLavaParticipantRegistry.Participant killerParticipant =
                    registry.getParticipant(killer);
            if (killerParticipant != null && !killerParticipant.eliminated) {
                session.scoreboardService().incrementKill(killer.getUniqueId());
            }
        } else {
            deathCause = trackedCause != null ? trackedCause : resolveDeathCause(player);
            pendingDeathCauses.put(player.getUniqueId(), deathCause);
            pendingDeathKillers.remove(player.getUniqueId());
        }

        if (session.settings().getEffects().killfeed()) {
            killFeedBroadcastDeaths.add(player.getUniqueId());
            EventCore.broadcastKillFeed(session.registry().onlineParticipants(),
                    player.getName(), playerKill ? killer : null, killFeedCauseKey(deathCause));
        }
        if (killer != null) {
            EventCore.playKillEffects(deathLocation, killer, true,
                    Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.9f, 1.3f);
        }
        EventCore.resetPlayerOnCancelledDeath(player, deathLocation);
        handleDeathOutcome(player, participant, deathLocation);
    }

    public void handlePlayerRespawn(final PlayerRespawnEvent event) {
        if (!session.isRunning()) {
            return;
        }
        Player player = event.getPlayer();
        RisingLavaParticipantRegistry.Participant participant =
                session.registry().getParticipant(player);
        if (participant == null || participant.eliminated) {
            return;
        }
        Location deathLocation = pendingDeathLocations.remove(player.getUniqueId());
        if (deathLocation != null) {
            event.setRespawnLocation(deathLocation);
        }
        session.plugin().getServer().getScheduler().runTask(session.plugin(),
                () -> handleRespawned(player, participant, deathLocation));
    }

    private void handleRespawned(final Player player,
                                 final RisingLavaParticipantRegistry.Participant participant,
                                 final Location deathLocation) {
        handleDeathOutcome(player, participant, deathLocation);
    }

    /** Start a revive countdown, or immediately eliminate when no revive remains. */
    private void handleDeathOutcome(
            final Player player,
            final RisingLavaParticipantRegistry.Participant participant,
            final Location deathLocation) {
        if (!session.isRunning() || participant.eliminated || !player.isOnline()) {
            return;
        }
        resetVitals(player);
        player.setGameMode(GameMode.SPECTATOR);
        if (deathLocation != null) {
            session.registry().putLastKnownLocation(player.getUniqueId(), deathLocation);
        }

        // A real respawn can still arrive as a fallback. Reuse its countdown
        // instead of scheduling a second one.
        if (participant.respawnPending) {
            if (!respawnTasks.containsKey(player.getUniqueId())) {
                startRespawnCountdown(player, participant);
            }
            return;
        }

        RisingLavaSession.State state = session.getState();
        boolean canRevive = (state == RisingLavaSession.State.PHASE1
                || state == RisingLavaSession.State.TRANSITION)
                && !participant.reviveUsed;
        if (canRevive) {
            participant.reviveUsed = true;
            participant.respawnPending = true;
            pendingDeathCauses.remove(player.getUniqueId());
            pendingDeathKillers.remove(player.getUniqueId());
            lastDamageCauses.remove(player.getUniqueId());
            session.scoreboardService().updateGameScoreboards();
            startRespawnCountdown(player, participant);
        } else {
    eliminate(player, participant, true);
        }
    }

    private void startRespawnCountdown(
            final Player player,
            final RisingLavaParticipantRegistry.Participant participant) {
        final UUID uuid = player.getUniqueId();
        int respawnCountdownSeconds = session.settings().getRespawnCountdownSeconds();
        if (respawnCountdownSeconds <= 0) {
            respawnCountdownSeconds = EventCore.getDefaultReviveCountdownSeconds();
        }
        BukkitTask task = EventCore.executeSpectatorRevive(
                session.plugin(), player, respawnCountdownSeconds,
                "game.respawn.countdown-title",
                "game.respawn.countdown-subtitle",
                "game.respawn.revived-title",
                "game.respawn.revived-subtitle",
                session.settings().getSounds().revived(),
                this::resolveReviveLocation,
                () -> session.isRunning() && !participant.eliminated && player.isOnline(),
                () -> {
                    cancelRespawnTask(uuid);
                    killFeedBroadcastDeaths.remove(uuid);
                    participant.respawnPending = false;
                    pendingDeathLocations.remove(uuid);
                    session.plugin().giveStarterKit(player);
    prepareAlivePlayer(player);
    markInvulnerable(player);
                    session.plugin().getMessages().sendMessage(player, "game.respawn.revived-chat");
                    session.scoreboardService().updateGameScoreboards();
                },
                () -> {
                    cancelRespawnTask(uuid);
                    if (!session.isRunning() || participant.eliminated || !player.isOnline()) {
                        return;
                    }
                    session.plugin().getLogger().warning(
                            "Could not teleport revived player " + player.getName()
                                    + " to a safe location — eliminating player.");
    eliminateWithCause(player, participant,
                            RisingLavaParticipantRegistry.EliminationCause.OTHER, true);
                });
        BukkitTask previous = respawnTasks.put(uuid, task);
        if (previous != null) {
            previous.cancel();
        }
    }

    private Location resolveReviveLocation() {
        Location location = EventCore.pollNextQueuedLocation(session.plugin().getQueueKey());
        if (location != null) {
            // Spawn revive 10 blok di atas lokasi pool agar tidak terjebak lava/blok.
            location.add(0.0, 10.0, 0.0);
            return location;
        }
        session.plugin().getLogger().warning(
                "Location queue is empty during revive — using arena center fallback.");
        return session.registry().fallbackArenaLocation();
    }

    /** Tandai pemain tereliminasi, pindahkan ke spektator, dan siarkan. */
    public void eliminate(final Player player,
                   final RisingLavaParticipantRegistry.Participant participant,
                   final boolean announce) {
        if (participant.eliminated) {
            return;
        }
        boolean killFeedAlreadyBroadcast = killFeedBroadcastDeaths.remove(participant.uuid);
        participant.eliminated = true;
        participant.respawnPending = false;
        cancelRespawnTask(participant.uuid);
        pendingDeathLocations.remove(participant.uuid);
        session.registry().addElimination(participant.uuid);
        invulnerabilityTracker.clear(participant.uuid);
        RisingLavaParticipantRegistry.EliminationCause cause =
                pendingDeathCauses.remove(participant.uuid);
        if (cause == null) {
            cause = RisingLavaParticipantRegistry.EliminationCause.OTHER;
        }
        String killerName = pendingDeathKillers.remove(participant.uuid);
        lastDamageCauses.remove(participant.uuid);
        if (player != null && player.isOnline()) {
            Location eliminationLocation = player.getLocation().clone();
            session.registry().putLastKnownLocation(player.getUniqueId(), eliminationLocation);
            if (cause != RisingLavaParticipantRegistry.EliminationCause.OTHER) {
                session.effectsService().playEliminationEffects(eliminationLocation);
                session.effectsService().applyEliminationNausea(player);
            }
            player.setGameMode(GameMode.SPECTATOR);
            player.removePotionEffect(PotionEffectType.HASTE);
            session.plugin().getMessages().sendMessage(player, "game.eliminated.chat");
        } else if (cause != RisingLavaParticipantRegistry.EliminationCause.OTHER) {
            Location knownLocation = session.registry().getLastKnownLocation(participant.uuid);
            if (knownLocation != null) {
                session.effectsService().playEliminationEffects(knownLocation);
            }
        }
        if (announce) {
            session.audienceService().broadcastElimination(participant, cause, killerName,
                    killFeedAlreadyBroadcast);
        }
        session.audienceService().playSoundToParticipants(
                session.settings().getSounds().eliminated());
        session.scoreboardService().updateGameScoreboards();
        session.scheduleEndCheck();
    }

    /** Tetapkan penyebab eliminasi lalu eliminasi pemain. */
    public void eliminateWithCause(final Player player,
                            final RisingLavaParticipantRegistry.Participant participant,
                            final RisingLavaParticipantRegistry.EliminationCause cause,
                            final boolean announce) {
        if (participant.eliminated) {
            return;
        }
        pendingDeathCauses.put(participant.uuid, cause);
        pendingDeathKillers.remove(participant.uuid);
    eliminate(player, participant, announce);
    }

    /** Keluar saat sesi berjalan: batalkan respawn lalu eliminasi tanpa pesan kematian. */
    public void handleQuitElimination(final Player player,
                               final RisingLavaParticipantRegistry.Participant participant) {
        cancelRespawnTask(player.getUniqueId());
        participant.respawnPending = false;
        pendingDeathLocations.remove(player.getUniqueId());
        pendingDeathCauses.put(player.getUniqueId(),
                RisingLavaParticipantRegistry.EliminationCause.OTHER);
        pendingDeathKillers.remove(player.getUniqueId());
        lastDamageCauses.remove(player.getUniqueId());
    eliminate(null, participant, true);
    }

    public void recordDamageCause(final UUID uuid,
                           final RisingLavaParticipantRegistry.EliminationCause cause) {
        lastDamageCauses.put(uuid, cause);
    }

    public void cancelAllRespawnTasks() {
        for (UUID uuid : new ArrayList<>(respawnTasks.keySet())) {
            cancelRespawnTask(uuid);
        }
    }

    private void cancelRespawnTask(final UUID uuid) {
        BukkitTask task = respawnTasks.remove(uuid);
        if (task != null) {
            task.cancel();
        }
    }

    public void markInvulnerable(final Player player) {
        invulnerabilityTracker.markInvulnerableSeconds(player.getUniqueId(),
                session.settings().getRespawnInvulnerabilitySeconds());
    }

    public boolean isInvulnerable(final Player player) {
        return invulnerabilityTracker.isInvulnerable(player.getUniqueId());
    }

    private static void cancelTask(final BukkitTask task) {
        if (task != null) {
            task.cancel();
        }
    }

    private static String killFeedCauseKey(
            final RisingLavaParticipantRegistry.EliminationCause cause) {
        if (cause == RisingLavaParticipantRegistry.EliminationCause.LAVA) {
            return "lava";
        }
        if (cause == RisingLavaParticipantRegistry.EliminationCause.BORDER) {
            return "border";
        }
        if (cause == RisingLavaParticipantRegistry.EliminationCause.PLAYER) {
            return "player";
        }
        return "other";
    }

    private static RisingLavaParticipantRegistry.EliminationCause resolveDeathCause(
            final Player player) {
        EntityDamageEvent lastDamage = player.getLastDamageCause();
        if (lastDamage == null) {
            return RisingLavaParticipantRegistry.EliminationCause.OTHER;
        }
        return switch (lastDamage.getCause()) {
            case LAVA -> RisingLavaParticipantRegistry.EliminationCause.LAVA;
            case WORLD_BORDER -> RisingLavaParticipantRegistry.EliminationCause.BORDER;
            default -> RisingLavaParticipantRegistry.EliminationCause.OTHER;
        };
    }
}
