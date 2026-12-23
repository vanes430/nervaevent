package com.github.vanes430.capturetheflag.combat;

import com.github.vanes430.capturetheflag.kit.CtfKitService;
import com.github.vanes430.capturetheflag.session.CtfSession;
import com.github.vanes430.capturetheflag.team.CtfTeamService;
import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.combat.EventInvulnerabilityTracker;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.potion.PotionEffect;
import org.bukkit.scheduler.BukkitTask;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Combat, death item drops, 2x respawn lives, and permanent elimination for Capture The Flag.
 */
public final class CtfCombatService {

    private final CtfSession session;
    private final Map<UUID, Integer> livesRemaining = new ConcurrentHashMap<>();
    private final Set<UUID> respawnPending = ConcurrentHashMap.newKeySet();
    private final Map<UUID, BukkitTask> reviveTasks = new ConcurrentHashMap<>();
    private final EventInvulnerabilityTracker invulnerability = new EventInvulnerabilityTracker();

    public CtfCombatService(final CtfSession session) {
        this.session = session;
    }

    public void initPlayer(final Player player) {
        livesRemaining.put(player.getUniqueId(), session.settings().getRespawnLives());
        respawnPending.remove(player.getUniqueId());
    }

    public int getLivesRemaining(final UUID uuid) {
        return livesRemaining.getOrDefault(uuid, 0);
    }

    public void markInvulnerable(final Player player) {
        int seconds = session.settings().getRespawnInvulnerabilitySeconds();
        if (seconds > 0) {
            invulnerability.markInvulnerableSeconds(player.getUniqueId(), seconds);
        }
    }

    public boolean isInvulnerable(final Player player) {
        return invulnerability.isInvulnerable(player.getUniqueId());
    }

    public void cancelPlayerTasks(final UUID uuid) {
        BukkitTask task = reviveTasks.remove(uuid);
        if (task != null) {
            task.cancel();
        }
        respawnPending.remove(uuid);
        invulnerability.clear(uuid);
    }

    public void stop() {
        for (BukkitTask task : reviveTasks.values()) {
            task.cancel();
        }
        reviveTasks.clear();
        respawnPending.clear();
        invulnerability.clearAll();
        livesRemaining.clear();
    }

    public void handleEntityDamageByEntity(final EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) {
            return;
        }
        if (session.teamService().isEliminated(victim.getUniqueId())
                || respawnPending.contains(victim.getUniqueId())
                || isInvulnerable(victim)) {
            event.setCancelled(true);
            return;
        }
        CtfTeamService.CtfTeam victimTeam = session.teamService().getTeam(victim.getUniqueId());
        if (victimTeam == null || victimTeam.wonSession) {
            event.setCancelled(true);
            return;
        }
        Player attacker = resolveAttacker(event.getDamager());
        if (attacker != null && !attacker.getUniqueId().equals(victim.getUniqueId())
                && session.teamService().sameTeam(attacker.getUniqueId(), victim.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    public void handleEntityDamage(final EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        if (session.teamService().isEliminated(player.getUniqueId())
                || respawnPending.contains(player.getUniqueId())
                || isInvulnerable(player)) {
            event.setCancelled(true);
            return;
        }
        CtfTeamService.CtfTeam team = session.teamService().getTeam(player.getUniqueId());
        if (team == null || team.wonSession) {
            event.setCancelled(true);
        }
    }

    public void handlePlayerDeath(final PlayerDeathEvent event) {
        Player player = event.getEntity();
        UUID uuid = player.getUniqueId();
        CtfTeamService.CtfTeam team = session.teamService().getTeam(uuid);
        if (team == null || team.wonSession || session.teamService().isEliminated(uuid)) {
            return;
        }
        // Cancel vanilla respawn screen!
        event.setCancelled(true);
        event.getDrops().clear();
        event.setDroppedExp(0);

        Location deathLoc = player.getLocation().clone();
        dropAndClearInventory(player, deathLoc);
        resetVitals(player);

        Player killer = player.getKiller();
        EventCore.playKillEffects(deathLoc, killer, true,
                Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.9f, 1.3f);
        EventCore.broadcastKillFeed(session.onlineParticipants(), player.getName(), killer,
                killer != null ? "player" : "other");

        int lives = livesRemaining.getOrDefault(uuid, 0);
        if (lives > 0) {
            livesRemaining.put(uuid, lives - 1);
            respawnPending.add(uuid);
            player.setGameMode(GameMode.SPECTATOR);
            session.glowService().clearPlayer(player);
            session.scoreboardService().updatePlayer(player);
            startRevive(player, lives - 1);
        } else {
            eliminatePermanently(player, team, false);
        }
    }

    public void dropAndClearInventory(final Player player, final Location location) {
        if (player == null) {
            return;
        }
        World world = location != null ? location.getWorld() : player.getWorld();
        Location dropLoc = location != null ? location : player.getLocation();
        PlayerInventory inv = player.getInventory();
        if (world != null) {
            for (ItemStack item : inv.getContents()) {
                if (item != null && !item.getType().isAir()) {
                    world.dropItemNaturally(dropLoc, item.clone());
                }
            }
            for (ItemStack armor : inv.getArmorContents()) {
                if (armor != null && !armor.getType().isAir()) {
                    world.dropItemNaturally(dropLoc, armor.clone());
                }
            }
            ItemStack offhand = inv.getItemInOffHand();
            if (offhand != null && !offhand.getType().isAir()) {
                world.dropItemNaturally(dropLoc, offhand.clone());
            }
        }
        inv.clear();
        inv.setArmorContents(null);
        inv.setItemInOffHand(null);
        player.setItemOnCursor(null);
    }

    private void startRevive(final Player player, final int remaining) {
        final UUID uuid = player.getUniqueId();
        final int maxLives = session.settings().getRespawnLives();
        int seconds = session.settings().getRespawnCountdownSeconds();
        BukkitTask task = EventCore.executeSpectatorRevive(
                session.plugin(), player, seconds,
                "game.respawn.countdown-title",
                "game.respawn.countdown-subtitle",
                "game.respawn.revived-title",
                "game.respawn.revived-subtitle",
                session.settings().getSounds().revived(),
                () -> session.arenaService().randomSafeLocation(session.world()),
                () -> session.isRunning() && !session.teamService().isEliminated(uuid) && player.isOnline(),
                () -> {
                    reviveTasks.remove(uuid);
                    respawnPending.remove(uuid);
                    resetVitals(player);
                    CtfKitService.giveKit(player);
                    player.setGameMode(GameMode.SURVIVAL);
                    markInvulnerable(player);
                    session.plugin().getMessages().sendMessage(player, "game.respawn.revived-chat",
                            Map.of("lives", String.valueOf(remaining),
                                    "max_lives", String.valueOf(maxLives)));
                    session.scoreboardService().updatePlayer(player);
                    session.glowService().refreshAll();
                },
                () -> {
                    reviveTasks.remove(uuid);
                    respawnPending.remove(uuid);
                    if (session.isRunning() && !session.teamService().isEliminated(uuid)) {
                        CtfTeamService.CtfTeam team = session.teamService().getTeam(uuid);
                        if (team != null) {
                            eliminatePermanently(player, team, false);
                        }
                    }
                });
        BukkitTask prev = reviveTasks.put(uuid, task);
        if (prev != null) {
            prev.cancel();
        }
    }

    public void eliminatePermanently(final Player player,
                                     final CtfTeamService.CtfTeam team,
                                     final boolean disconnect) {
        UUID uuid = player.getUniqueId();
        cancelPlayerTasks(uuid);
        session.teamService().markEliminated(uuid);
        session.glowService().clearPlayer(player);
        if (player.isOnline()) {
            player.getInventory().clear();
            player.setItemOnCursor(null);
            player.setGameMode(GameMode.SPECTATOR);
            player.setSpectatorTarget(null);
            session.plugin().getMessages().sendMessage(player, "game.eliminated.chat");
            EventCore.showTitle(session.plugin(), player, "game.eliminated.title", "game.eliminated.subtitle");
            EventCore.playSound(player, session.settings().getSounds().eliminated(), 0.7f, 0.9f);
        }
        String key = disconnect ? "game.eliminated.disconnect" : "game.eliminated.broadcast";
        session.plugin().getMessages().broadcast(key, Map.of(
                "player", player.getName(),
                "team", team.name));
        session.scoreboardService().updateAll();
        session.scheduleEndCheck();
    }

    public static void resetVitals(final Player player) {
        AttributeInstance maxHealth = player.getAttribute(Attribute.MAX_HEALTH);
        double health = maxHealth != null ? maxHealth.getValue() : 20.0;
        player.setHealth(Math.max(1.0, health));
        player.setFoodLevel(20);
        player.setSaturation(20.0f);
        player.setFireTicks(0);
        player.setFallDistance(0.0f);
        for (PotionEffect effect : player.getActivePotionEffects()) {
            player.removePotionEffect(effect.getType());
        }
    }

    private static Player resolveAttacker(final Entity damager) {
        if (damager instanceof Player player) {
            return player;
        }
        if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Player shooter) {
            return shooter;
        }
        return null;
    }
}
