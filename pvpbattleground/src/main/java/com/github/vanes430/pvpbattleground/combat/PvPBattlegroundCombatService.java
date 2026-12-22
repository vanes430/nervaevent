package com.github.vanes430.pvpbattleground.combat;

import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.combat.EventInvulnerabilityTracker;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import com.github.vanes430.pvpbattleground.ui.PvPBattlegroundAudienceService;
import com.github.vanes430.pvpbattleground.session.PvPBattlegroundSession;
import com.github.vanes430.pvpbattleground.config.PvPBattlegroundSettings;
import com.github.vanes430.pvpbattleground.team.PvPBattlegroundTeam;

/**
 * Combat and player lifecycle for PvPBattleground: friendly fire off,
 * border damage, death, the single revive, and team elimination.
 */
public final class PvPBattlegroundCombatService {

    private final PvPBattlegroundSession session;
    private final Map<UUID, Location> pendingDeathLocations = new ConcurrentHashMap<>();
    private final Map<UUID, PvPBattlegroundAudienceService.DeathCause> lastDamageCauses =
            new ConcurrentHashMap<>();
    private final EventInvulnerabilityTracker invulnerabilityTracker = new EventInvulnerabilityTracker();
    private final Set<UUID> applyingConfiguredDamage = ConcurrentHashMap.newKeySet();
    private final Map<UUID, UUID> spectateTargets = new ConcurrentHashMap<>();
    private final Map<UUID, BukkitTask> pendingAutoRevive = new ConcurrentHashMap<>();
    private BukkitTask borderDamageTask;
    private BukkitTask spectateTask;

    public PvPBattlegroundCombatService(final PvPBattlegroundSession session) {
        this.session = session;
    }

    public void reset() {
        cancelAllPendingAutoRevive();
        pendingDeathLocations.clear();
        lastDamageCauses.clear();
        invulnerabilityTracker.clearAll();
        applyingConfiguredDamage.clear();
        spectateTargets.clear();
    }

    /** Mulai task damage border berkala dan pembaruan spectate. */
    public void start() {
        PvPBattlegroundSettings settings = session.settings();
        if (settings.isSpectateEnabled()) {
            spectateTask = Bukkit.getScheduler().runTaskTimer(session.plugin(),
                    this::updateSpectators, 10L, 10L);
        }
        if (settings.getBorderDamage() <= 0.0) {
            return;
        }
        long interval = Math.max(1L, settings.getBorderDamageIntervalTicks());
        borderDamageTask = Bukkit.getScheduler().runTaskTimer(session.plugin(),
                this::applyBorderDamage, interval, interval);
    }

    public void stop() {
        cancelAllPendingAutoRevive();
        if (borderDamageTask != null) {
            borderDamageTask.cancel();
            borderDamageTask = null;
        }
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
        player.setGameMode(GameMode.SURVIVAL);
        player.setHealth(20.0);
        player.setFoodLevel(20);
        player.setFireTicks(0);
        player.setFallDistance(0.0f);
        session.plugin().giveStarterKit(player);
    }

    public void handleEntityDamage(final EntityDamageEvent event) {
        if (!session.isRunning()) {
            return;
        }
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        PvPBattlegroundParticipantRegistry.Participant participant =
                session.registry().getParticipant(player);
        if (participant == null) {
            return;
        }
        if (!session.world().equals(player.getWorld())) {
            return;
        }
        if (participant.eliminated || participant.dead) {
            event.setCancelled(true);
            return;
        }
        if (applyingConfiguredDamage.contains(player.getUniqueId())) {
            return;
        }
        if (isInvulnerable(player)) {
            event.setCancelled(true);
            return;
        }
        EntityDamageEvent.DamageCause cause = event.getCause();
        if (cause == EntityDamageEvent.DamageCause.WORLD_BORDER) {
            event.setCancelled(true);
            return;
        }
        lastDamageCauses.put(player.getUniqueId(), mapDamageCause(cause));
    }

    /** Batalkan friendly fire (pemain atau proyektil dari rekan satu tim). */
    public void handleFriendlyFire(final EntityDamageByEntityEvent event) {
        if (!session.isRunning()) {
            return;
        }
        if (!(event.getEntity() instanceof Player victim)) {
            return;
        }
        PvPBattlegroundParticipantRegistry.Participant victimParticipant =
                session.registry().getParticipant(victim);
        if (victimParticipant == null || victimParticipant.eliminated) {
            return;
        }
        if (!session.world().equals(victim.getWorld())) {
            return;
        }
        Player attacker = resolveAttacker(event.getDamager());
        if (attacker == null || attacker.getUniqueId().equals(victim.getUniqueId())) {
            return;
        }
        if (session.plugin().getTeamService().sameTeam(
                attacker.getUniqueId(), victim.getUniqueId())) {
            event.setCancelled(true);
        }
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
            cause = lastDamageCauses.remove(uuid);
            if (cause == null) {
                cause = resolveDeathCause(player);
            }
        }
        lastDamageCauses.remove(uuid);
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
        startAutoReviveCountdown(player, participant);
        if (registry.teamAliveCount(team) == 0 && !hasPendingAutoRevive(team)) {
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
            beginSpectating(player, participant);
            return;
        }
        if (pendingAutoRevive.containsKey(player.getUniqueId())) {
            player.setGameMode(GameMode.SPECTATOR);
            beginSpectating(player, participant, true);
            return;
        }
        if (deathLocation != null) {
            session.registry().putLastKnownLocation(player.getUniqueId(), deathLocation);
        }
        if (participant.dead) {
            if (session.settings().isReviveEnabled() && participant.reviveUsed) {
                revivePlayerAutomatically(player, participant);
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
        cancelPendingAutoRevive(player.getUniqueId());
        session.scoreboardService().removeScoreboard(player);
        session.removePlayerFromBossBar(player);
        PvPBattlegroundParticipantRegistry registry = session.registry();
        registry.removeSpectator(player.getUniqueId());
        PvPBattlegroundParticipantRegistry.Participant participant =
                registry.getParticipant(player);
        if (participant == null || participant.eliminated) {
            return;
        }
        registry.putLastKnownLocation(player.getUniqueId(), player.getLocation().clone());
        pendingDeathLocations.remove(player.getUniqueId());
        lastDamageCauses.remove(player.getUniqueId());
        invulnerabilityTracker.clear(player.getUniqueId());
        clearSpectate(player.getUniqueId(), player);
        registry.markEliminated(player.getUniqueId());
        if (registry.teamAliveCount(participant.team) == 0
                && !hasPendingAutoRevive(participant.team)) {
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
                        beginSpectating(player, participant);
                    }));
        });
    }

    /** Damage border berkala + peringatan action bar di luar border. */
    private void applyBorderDamage() {
        if (!session.isRunning()) {
            return;
        }
        double damage = session.settings().getBorderDamage();
        if (damage <= 0.0) {
            return;
        }
        World world = session.world();
        for (Player player : session.registry().onlineAlivePlayers()) {
            if (!world.equals(player.getWorld()) || player.isDead() || isInvulnerable(player)) {
                continue;
            }
            if (world.getWorldBorder().isInside(player.getLocation())) {
                continue;
            }
            session.plugin().getMessages().sendActionBar(player, "game.border.outside");
            lastDamageCauses.put(player.getUniqueId(),
                    PvPBattlegroundAudienceService.DeathCause.BORDER);
            applyingConfiguredDamage.add(player.getUniqueId());
            try {
                player.damage(damage);
            } finally {
                applyingConfiguredDamage.remove(player.getUniqueId());
            }
        }
    }

    private void eliminateTeam(final PvPBattlegroundTeam team) {
        PvPBattlegroundParticipantRegistry registry = session.registry();
        for (PvPBattlegroundParticipantRegistry.Participant participant
                : registry.teamParticipants(team)) {
            cancelPendingAutoRevive(participant.uuid);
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
            lastDamageCauses.remove(participant.uuid);
            invulnerabilityTracker.clear(participant.uuid);
            Player player = Bukkit.getPlayer(participant.uuid);
            if (player != null && player.isOnline()) {
                session.teamGlowService().clearPlayerGlow(player);
                clearSpectate(participant.uuid, player);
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

    private void eliminateParticipantPermanently(
            final Player player,
            final PvPBattlegroundParticipantRegistry.Participant participant) {
        cancelPendingAutoRevive(participant.uuid);
        if (participant.eliminated) {
            return;
        }
        PvPBattlegroundParticipantRegistry registry = session.registry();
        registry.markEliminated(participant.uuid);
        pendingDeathLocations.remove(participant.uuid);
        lastDamageCauses.remove(participant.uuid);
        invulnerabilityTracker.clear(participant.uuid);
        clearSpectate(participant.uuid, player);
        if (player != null && player.isOnline()) {
            session.teamGlowService().clearPlayerGlow(player);
            player.setGameMode(GameMode.SPECTATOR);
            player.setSpectatorTarget(null);
            player.setFireTicks(0);
            session.plugin().getMessages().sendMessage(player, "game.eliminated.chat");
        }
        if (registry.teamAliveCount(participant.team) == 0
                && !hasPendingAutoRevive(participant.team)) {
            eliminateTeam(participant.team);
            return;
        }
        if (player != null && player.isOnline()) {
            beginSpectating(player, participant);
        }
        session.scoreboardService().updateScoreboards();
        session.scheduleEndCheck();
    }

    /** Whether a teammate has a first death whose automatic revive is pending. */
    private boolean hasPendingAutoRevive(final PvPBattlegroundTeam team) {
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

    /** Keep the player spectating while a single configured default revive countdown runs. */
    private void startAutoReviveCountdown(
            final Player player,
            final PvPBattlegroundParticipantRegistry.Participant participant) {
        player.setGameMode(GameMode.SPECTATOR);
        player.setFireTicks(0);
        player.setFallDistance(0.0f);
        beginSpectating(player, participant, true);
        executeAutoRevive(player, participant, EventCore.getDefaultReviveCountdownSeconds());
    }

    private void cancelPendingAutoRevive(final UUID uuid) {
        BukkitTask task = pendingAutoRevive.remove(uuid);
        if (task != null) {
            task.cancel();
        }
    }

    private void cancelAllPendingAutoRevive() {
        for (UUID uuid : new ArrayList<>(pendingAutoRevive.keySet())) {
            cancelPendingAutoRevive(uuid);
        }
    }

    /** Revive a player once, near a living teammate or at a safe arena location. */
    private void revivePlayerAutomatically(
            final Player player,
            final PvPBattlegroundParticipantRegistry.Participant participant) {
        executeAutoRevive(player, participant, 0);
    }

    private void executeAutoRevive(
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
                    pendingDeathLocations.remove(uuid);
                    player.setHealth(20.0);
                    player.setFoodLevel(20);
                    session.plugin().giveStarterKit(player);
                    session.registry().markRevived(uuid);
                    session.teamGlowService().refreshPlayer(player);
                    markInvulnerable(player);
                    session.plugin().getMessages().sendMessage(player, "game.revive.used");
                    session.scoreboardService().updateScoreboards();
                },
                () -> {
                    cancelPendingAutoRevive(uuid);
                    if (session.isRunning() && participant.dead && !participant.eliminated
                            && session.registry().getParticipant(player) == participant) {
                        eliminateParticipantPermanently(player, participant);
                    }
                });
        BukkitTask previous = pendingAutoRevive.put(uuid, task);
        if (previous != null) {
            previous.cancel();
        }
    }

    /** Tentukan lokasi spawn revive di dekat rekan tim hidup (acak ± radius). */
    private Location resolveAutoReviveLocation(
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
    private void beginSpectating(final Player player,
                                 final PvPBattlegroundParticipantRegistry.Participant participant) {
        beginSpectating(player, participant, false);
    }

    private void beginSpectating(final Player player,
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
    private void updateSpectators() {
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

    private Player pickRandomAliveTeammate(final UUID viewerUuid,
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

    private boolean isValidSpectateTarget(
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

    private void sendSpectateActionBar(final Player viewer, final Player target) {
        Location location = target.getLocation();
        session.plugin().getMessages().sendActionBar(viewer, "game.spectate.target", Map.of(
                "player", target.getName(),
                "x", String.valueOf(location.getBlockX()),
                "y", String.valueOf(location.getBlockY()),
                "z", String.valueOf(location.getBlockZ())));
    }

    private void sendSelfLocationActionBar(final Player viewer) {
        Location location = viewer.getLocation();
        session.plugin().getMessages().sendActionBar(viewer, "game.spectate.self", Map.of(
                "x", String.valueOf(location.getBlockX()),
                "y", String.valueOf(location.getBlockY()),
                "z", String.valueOf(location.getBlockZ())));
    }

    private void clearSpectate(final UUID uuid, final Player player) {
        spectateTargets.remove(uuid);
        if (player != null && player.isOnline()
                && player.getGameMode() == GameMode.SPECTATOR) {
            player.setSpectatorTarget(null);
        }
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

    private static Player resolveAttacker(final Entity damager) {
        if (damager instanceof Player player) {
            return player;
        }
        if (damager instanceof Projectile projectile
                && projectile.getShooter() instanceof Player player) {
            return player;
        }
        return null;
    }

    private static PvPBattlegroundAudienceService.DeathCause mapDamageCause(
            final EntityDamageEvent.DamageCause cause) {
        if (cause == EntityDamageEvent.DamageCause.WORLD_BORDER) {
            return PvPBattlegroundAudienceService.DeathCause.BORDER;
        }
        return PvPBattlegroundAudienceService.DeathCause.OTHER;
    }

    private static PvPBattlegroundAudienceService.DeathCause resolveDeathCause(
            final Player player) {
        EntityDamageEvent lastDamage = player.getLastDamageCause();
        if (lastDamage == null) {
            return PvPBattlegroundAudienceService.DeathCause.OTHER;
        }
        return mapDamageCause(lastDamage.getCause());
    }
}
