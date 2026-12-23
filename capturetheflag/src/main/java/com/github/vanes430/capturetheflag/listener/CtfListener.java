package com.github.vanes430.capturetheflag.listener;

import com.github.vanes430.capturetheflag.CaptureTheFlagPlugin;
import com.github.vanes430.capturetheflag.session.CtfSession;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * Forwards Bukkit events to the active {@link CtfSession}.
 */
public final class CtfListener implements Listener {

    private final CaptureTheFlagPlugin plugin;

    public CtfListener(final CaptureTheFlagPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityDamageByEntity(final EntityDamageByEntityEvent event) {
        CtfSession session = plugin.getActiveSession();
        if (session != null && session.isRunning()) {
            session.combatService().handleEntityDamageByEntity(event);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityDamage(final EntityDamageEvent event) {
        CtfSession session = plugin.getActiveSession();
        if (session != null && session.isRunning()) {
            session.combatService().handleEntityDamage(event);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerDeath(final PlayerDeathEvent event) {
        CtfSession session = plugin.getActiveSession();
        if (session != null && session.isRunning()) {
            session.combatService().handlePlayerDeath(event);
        }
    }

    @EventHandler
    public void onPlayerQuit(final PlayerQuitEvent event) {
        CtfSession session = plugin.getActiveSession();
        if (session != null) {
            session.handleQuit(event.getPlayer());
        }
    }

    @EventHandler
    public void onPlayerJoin(final PlayerJoinEvent event) {
        CtfSession session = plugin.getActiveSession();
        if (session != null && session.isRunning()) {
            session.handleJoin(event.getPlayer());
        }
    }
}
