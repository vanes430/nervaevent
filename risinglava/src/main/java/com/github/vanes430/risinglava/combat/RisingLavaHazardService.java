package com.github.vanes430.risinglava.combat;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.inventory.FurnaceStartSmeltEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import com.github.vanes430.risinglava.config.RisingLavaSettings;
import com.github.vanes430.risinglava.session.RisingLavaSession;
import com.github.vanes430.risinglava.RisingLavaPlugin;

/**
 * Bahaya lingkungan RisingLava: damage lava dan border, event damage pemain,
 * pembatalan portal, dan percepatan furnace.
 */
public final class RisingLavaHazardService {

    private final RisingLavaSession session;
    private final Map<UUID, Long> lastLavaDamageMillis = new ConcurrentHashMap<>();
    private final Set<UUID> applyingConfiguredDamage = ConcurrentHashMap.newKeySet();
    private BukkitTask lavaDamageTask;
    private BukkitTask borderDamageTask;

    public RisingLavaHazardService(final RisingLavaSession session) {
        this.session = session;
    }

    /** Reset penanda damage yang sedang diterapkan pada awal sesi. */
    public void reset() {
        applyingConfiguredDamage.clear();
    }

    /** Jadwalkan task damage border lalu damage lava berkala. */
    public void start() {
        RisingLavaPlugin plugin = session.plugin();
        RisingLavaSettings settings = session.settings();
        long borderInterval = Math.max(1L, settings.getBorderDamageIntervalTicks());
        borderDamageTask = Bukkit.getScheduler().runTaskTimer(
                plugin, this::applyBorderDamage, borderInterval, borderInterval);
        long lavaInterval = Math.max(1L, settings.getLavaDamageIntervalTicks());
        lavaDamageTask = Bukkit.getScheduler().runTaskTimer(
                plugin, this::applyLavaDamage, lavaInterval, lavaInterval);
    }

    public void stop() {
        if (lavaDamageTask != null) {
            lavaDamageTask.cancel();
            lavaDamageTask = null;
        }
        if (borderDamageTask != null) {
            borderDamageTask.cancel();
            borderDamageTask = null;
        }
    }

    private void applyLavaDamage() {
        if (!session.isRunning()) {
            return;
        }
        RisingLavaSettings settings = session.settings();
        if (settings.getLavaDamage() <= 0.0) {
            return;
        }
        World world = session.world();
        for (Player player : session.registry().onlineAlivePlayers()) {
            if (!world.equals(player.getWorld())) {
                continue;
            }
            if (player.isDead() || isInvulnerable(player)) {
                continue;
            }
            if (player.isInLava()) {
                damageFromLava(player);
            }
        }
    }

    /**
     * Apply the configured lava damage to a player with the damage-interval
     * cooldown. Called immediately when the vanilla LAVA damage event fires
     * (any lava in the event world — natural or rising) and periodically while
     * the player stays in lava.
     */
    private void damageFromLava(final Player player) {
        RisingLavaSettings settings = session.settings();
        double damage = settings.getLavaDamage();
        if (damage <= 0.0 || isInvulnerable(player)) {
            return;
        }
        long intervalMillis = Math.max(50L, settings.getLavaDamageIntervalTicks() * 50L);
        long now = System.currentTimeMillis();
        Long lastDamage = lastLavaDamageMillis.get(player.getUniqueId());
        if (lastDamage != null && now - lastDamage < intervalMillis) {
            return;
        }
        lastLavaDamageMillis.put(player.getUniqueId(), now);
        session.respawnService().recordDamageCause(player.getUniqueId(),
                RisingLavaParticipantRegistry.EliminationCause.LAVA);
        session.effectsService().showDamageNumber(player, damage, true);
        applyingConfiguredDamage.add(player.getUniqueId());
        try {
            player.damage(damage);
        } finally {
            applyingConfiguredDamage.remove(player.getUniqueId());
        }
    }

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
            if (!world.equals(player.getWorld())) {
                continue;
            }
            if (player.isDead() || isInvulnerable(player)) {
                continue;
            }
            if (!world.getWorldBorder().isInside(player.getLocation())) {
                session.respawnService().recordDamageCause(player.getUniqueId(),
                        RisingLavaParticipantRegistry.EliminationCause.BORDER);
                session.effectsService().showDamageNumber(player, damage, false);
                applyingConfiguredDamage.add(player.getUniqueId());
                try {
                    player.damage(damage);
                } finally {
                    applyingConfiguredDamage.remove(player.getUniqueId());
                }
            }
        }
    }

    private boolean isInvulnerable(final Player player) {
        return session.respawnService().isInvulnerable(player);
    }

    public void handleEntityDamage(final EntityDamageEvent event) {
        if (!session.isRunning()) {
            return;
        }
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        RisingLavaParticipantRegistry.Participant participant =
                session.registry().getParticipant(player);
        if (participant == null || participant.eliminated) {
            return;
        }
        if (!session.world().equals(player.getWorld())) {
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
        if (cause == EntityDamageEvent.DamageCause.LAVA) {
            event.setCancelled(true);
            damageFromLava(player);
            return;
        }
        session.respawnService().recordDamageCause(player.getUniqueId(),
                mapDamageCause(cause));
        if (cause == EntityDamageEvent.DamageCause.WORLD_BORDER) {
            event.setCancelled(true);
        }
    }

    public void handlePlayerPortal(final PlayerPortalEvent event) {
        if (!session.isRunning()) {
            return;
        }
        if (session.world().equals(event.getPlayer().getWorld())) {
            event.setCancelled(true);
        }
    }

    public void handleFurnaceSmelt(final FurnaceStartSmeltEvent event) {
        if (!session.isRunning()) {
            return;
        }
        if (!session.world().equals(event.getBlock().getWorld())) {
            return;
        }
        if (event.getBlock().getType() != Material.FURNACE) {
            return;
        }
        event.setTotalCookTime(session.settings().getFurnaceTotalCookTimeTicks());
    }

    private static RisingLavaParticipantRegistry.EliminationCause mapDamageCause(
            final EntityDamageEvent.DamageCause cause) {
        if (cause == EntityDamageEvent.DamageCause.LAVA) {
            return RisingLavaParticipantRegistry.EliminationCause.LAVA;
        }
        if (cause == EntityDamageEvent.DamageCause.WORLD_BORDER) {
            return RisingLavaParticipantRegistry.EliminationCause.BORDER;
        }
        return RisingLavaParticipantRegistry.EliminationCause.OTHER;
    }
}
