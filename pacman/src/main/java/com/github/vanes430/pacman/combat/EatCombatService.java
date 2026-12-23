package com.github.vanes430.pacman.combat;

import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.combat.EventInvulnerabilityTracker;
import com.github.vanes430.pacman.session.PacmanSession;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Slither.io-style eating combat, custom NBT eater stick, 2x respawn lives
 * (NO item drops on eat/death!), and permanent elimination handling.
 */
public final class EatCombatService {

    private final PacmanSession session;
    private final NamespacedKey eaterKey;
    private final EventInvulnerabilityTracker invulnerability = new EventInvulnerabilityTracker();
    private final Map<UUID, BukkitTask> reviveTasks = new ConcurrentHashMap<>();

    public EatCombatService(final PacmanSession session) {
        this.session = session;
        this.eaterKey = new NamespacedKey(session.plugin(), "pacman_eater");
    }

    public NamespacedKey getEaterKey() {
        return eaterKey;
    }

    public ItemStack createEaterItem() {
        ItemStack stick = new ItemStack(Material.STICK, 1);
        ItemMeta meta = stick.getItemMeta();
        if (meta != null) {
            meta.displayName(EventCore.parseMiniMessage(
                    session.plugin().getMessages().getRawMessage("game.eater-item.name")));
            meta.getPersistentDataContainer().set(eaterKey, PersistentDataType.BYTE, (byte) 1);
            stick.setItemMeta(meta);
        }
        return stick;
    }

    public boolean isEaterItem(final ItemStack item) {
        if (item == null || item.getType() != Material.STICK) {
            return false;
        }
        ItemMeta meta = item.getItemMeta();
        return meta != null && meta.getPersistentDataContainer()
                .has(eaterKey, PersistentDataType.BYTE);
    }

    public void giveEaterItem(final Player player) {
        player.getInventory().clear();
        player.getInventory().setItem(0, createEaterItem());
    }

    public void markInvulnerable(final Player player) {
        invulnerability.markInvulnerableSeconds(player.getUniqueId(),
                session.settings().getRespawnInvulnerabilitySeconds());
    }

    public boolean isInvulnerable(final Player player) {
        return invulnerability.isInvulnerable(player.getUniqueId());
    }

    public void cancelPlayerTasks(final UUID uuid) {
        BukkitTask task = reviveTasks.remove(uuid);
        if (task != null) {
            task.cancel();
        }
        invulnerability.clear(uuid);
    }

    public void stop() {
        for (BukkitTask task : new ArrayList<>(reviveTasks.values())) {
            task.cancel();
        }
        reviveTasks.clear();
        invulnerability.clearAll();
    }

    public void handleEntityDamageByEntity(final EntityDamageByEntityEvent event) {
        if (!session.isRunning()) {
            return;
        }
        if (!(event.getEntity() instanceof Player victim)
                || !(event.getDamager() instanceof Player attacker)) {
            return;
        }
        PacmanSession.Participant attackerData = session.getParticipant(attacker.getUniqueId());
        PacmanSession.Participant victimData = session.getParticipant(victim.getUniqueId());
        if (attackerData == null || victimData == null
                || attackerData.eliminated || victimData.eliminated
                || victimData.respawnPending) {
            event.setCancelled(true);
            return;
        }
        if (isInvulnerable(victim)) {
            event.setCancelled(true);
            return;
        }
        // Cancel normal PvP damage; eating is handled explicitly below.
        event.setCancelled(true);
        if (!isEaterItem(attacker.getInventory().getItemInMainHand())) {
            return;
        }
        double attackerSize = session.sizeService().getSize(attacker.getUniqueId());
        double victimSize = session.sizeService().getSize(victim.getUniqueId());
        double requiredRatio = session.settings().getEatMinSizeRatio();
        if (attackerSize < victimSize * requiredRatio) {
            session.plugin().getMessages().sendActionBar(attacker, "game.eat.too-small",
                    Map.of("ratio", formatSize(requiredRatio)));
            return;
        }

        // Eat succeeded!
        Location deathLoc = victim.getLocation().clone();
        double victimMass = session.sizeService().getMass(victim.getUniqueId());
        double massGain = victimMass * session.settings().getEatMassGainFraction();
        double newSize = session.sizeService().addMass(attacker, massGain);
        session.foodService().scatterPelletsAround(deathLoc, session.settings().getEatScatterPellets());
        attackerData.points++;
        EventCore.playSound(attacker, session.settings().getSounds().eat(), 1.0f, 1.1f);
        EventCore.playKillEffects(deathLoc, attacker, true,
                Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.9f, 1.3f);
        if (deathLoc.getWorld() != null) {
            Location burstLoc = deathLoc.clone().add(0.0, 0.8, 0.0);
            deathLoc.getWorld().spawnParticle(Particle.CRIT, burstLoc, 14, 0.45, 0.45, 0.45, 0.15);
            deathLoc.getWorld().spawnParticle(Particle.SNOWFLAKE, burstLoc, 12, 0.5, 0.4, 0.5, 0.05);
        }
        EventCore.broadcastKillFeed(session.onlineParticipants(), victim.getName(), attacker, "player");
        session.plugin().getMessages().sendActionBar(attacker, "game.eat.ate",
                Map.of("victim", victim.getName(), "size", formatSize(newSize)));
        session.uiService().updatePlayer(attacker);
        session.glowService().refresh();

        handleVictimDefeated(victim, victimData);
    }

    public void handleEntityDamage(final EntityDamageEvent event) {
        if (!session.isRunning()) {
            return;
        }
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        PacmanSession.Participant data = session.getParticipant(player.getUniqueId());
        if (data == null || data.eliminated || data.respawnPending) {
            event.setCancelled(true);
            return;
        }
        if (isInvulnerable(player)) {
            event.setCancelled(true);
            return;
        }
        if (event.getFinalDamage() >= player.getHealth()) {
            event.setCancelled(true);
            handleVictimDefeated(player, data);
        }
    }

    public void handlePlayerDeath(final PlayerDeathEvent event) {
        if (!session.isRunning()) {
            return;
        }
        Player player = event.getEntity();
        PacmanSession.Participant data = session.getParticipant(player.getUniqueId());
        if (data == null || data.eliminated) {
            return;
        }
        // Rule #246: never drop items on death in Pacman.
        event.setCancelled(true);
        event.getDrops().clear();
        event.setDroppedExp(0);
        EventCore.broadcastKillFeed(session.onlineParticipants(), player.getName(), null, "other");
        handleVictimDefeated(player, data);
    }

    public void handleVictimDefeated(final Player victim, final PacmanSession.Participant victimData) {
        if (!session.isRunning() || victimData.eliminated || victimData.respawnPending) {
            return;
        }
        // Rule #246: clear inventory & reset vitals directly (NO EventCore.resetPlayerOnCancelledDeath).
        clearInventoryAndResetVitals(victim);
        session.glowService().clearPlayer(victim);
        invulnerability.clear(victim.getUniqueId());

        if (victimData.respawnsRemaining > 0) {
            victimData.respawnsRemaining--;
            victimData.respawnPending = true;
            session.sizeService().resetSize(victim);
            victim.setGameMode(GameMode.SPECTATOR);
            session.uiService().updatePlayer(victim);
            startReviveCountdown(victim, victimData);
        } else {
            eliminatePermanently(victim, victimData);
        }
    }

    private void startReviveCountdown(final Player player, final PacmanSession.Participant data) {
        final UUID uuid = player.getUniqueId();
        final int maxLives = session.settings().getRespawnLives();
        final int remaining = data.respawnsRemaining;
        int seconds = session.settings().getRespawnCountdownSeconds();
        BukkitTask task = EventCore.executeSpectatorRevive(
                session.plugin(), player, seconds,
                "game.respawn.countdown-title",
                "game.respawn.countdown-subtitle",
                "game.respawn.revived-title",
                "game.respawn.revived-subtitle",
                session.settings().getSounds().revived(),
                () -> session.arenaService().randomSafeLocation(session.world()),
                () -> session.isRunning() && !data.eliminated && player.isOnline(),
                () -> {
                    reviveTasks.remove(uuid);
                    data.respawnPending = false;
                    clearInventoryAndResetVitals(player);
                    giveEaterItem(player);
                    player.setGameMode(GameMode.SURVIVAL);
                    session.sizeService().resetSize(player);
                    markInvulnerable(player);
                    session.plugin().getMessages().sendMessage(player, "game.respawn.revived-chat",
                            Map.of("lives", String.valueOf(remaining),
                                    "max_lives", String.valueOf(maxLives)));
                    session.uiService().updatePlayer(player);
                    session.glowService().renewPlayer(player);
                    org.bukkit.Bukkit.getScheduler().runTaskLater(session.plugin(), () -> {
                        if (session.isRunning() && !data.eliminated && player.isOnline()) {
                            session.glowService().renewPlayer(player);
                        }
                    }, 2L);
                },
                () -> {
                    reviveTasks.remove(uuid);
                    if (!session.isRunning() || data.eliminated || !player.isOnline()) {
                        return;
                    }
                    eliminatePermanently(player, data);
                });
        BukkitTask prev = reviveTasks.put(uuid, task);
        if (prev != null) {
            prev.cancel();
        }
    }

    public void eliminatePermanently(final Player player, final PacmanSession.Participant data) {
        if (data.eliminated) {
            return;
        }
        BukkitTask prev = reviveTasks.remove(data.uuid);
        if (prev != null) {
            prev.cancel();
        }
        data.eliminated = true;
        data.respawnPending = false;
        invulnerability.clear(data.uuid);
        session.recordElimination(data.uuid);

        if (player != null && player.isOnline()) {
            session.glowService().clearPlayer(player);
            session.sizeService().restoreDefaultScale(player);
            clearInventoryAndResetVitals(player);
            player.setGameMode(GameMode.SPECTATOR);
            EventCore.showTitle(session.plugin(), player,
                    "game.eliminated.title", "game.eliminated.subtitle");
            EventCore.playSound(player, session.settings().getSounds().eliminated(), 0.7f, 0.9f);
            session.plugin().getMessages().sendMessage(player, "game.eliminated.chat");
            session.uiService().removePlayer(player);
        }
        session.plugin().getMessages().broadcast("game.eliminated.broadcast",
                Map.of("player", data.name));
        session.uiService().updateAll();
        session.glowService().refresh();
        session.scheduleEndCheck();
    }

    /** Clears inventory and resets vitals without dropping any items on the ground. */
    public static void clearInventoryAndResetVitals(final Player player) {
        player.getInventory().clear();
        player.setItemOnCursor(null);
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

    public static String formatSize(final double size) {
        return String.format(Locale.ROOT, "%.2f", size);
    }
}
