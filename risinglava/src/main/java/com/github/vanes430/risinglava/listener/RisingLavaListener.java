package com.github.vanes430.risinglava.listener;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.FurnaceStartSmeltEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import com.github.vanes430.risinglava.session.RisingLavaSession;
import com.github.vanes430.risinglava.RisingLavaPlugin;

/** Forwards RisingLava gameplay events to the active session. */
public final class RisingLavaListener implements Listener {

    private final RisingLavaPlugin plugin;

    public RisingLavaListener(final RisingLavaPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onPlayerDeath(final PlayerDeathEvent event) {
        RisingLavaSession session = plugin.getSession();
        if (session != null) {
            session.handlePlayerDeath(event);
        }
    }

    // HIGHEST: run after EssentialsX Spawn (respawn-listener-priority) so the
    // death location set by the session wins instead of the lobby spawn.
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerRespawn(final PlayerRespawnEvent event) {
        RisingLavaSession session = plugin.getSession();
        if (session != null) {
            session.handlePlayerRespawn(event);
        }
    }

    @EventHandler
    public void onPlayerQuit(final PlayerQuitEvent event) {
        RisingLavaSession session = plugin.getSession();
        if (session != null) {
            session.handlePlayerQuit(event);
        }
    }

    @EventHandler
    public void onPlayerJoin(final PlayerJoinEvent event) {
        RisingLavaSession session = plugin.getSession();
        if (session != null) {
            session.handlePlayerJoin(event);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityDamage(final EntityDamageEvent event) {
        RisingLavaSession session = plugin.getSession();
        if (session != null) {
            session.handleEntityDamage(event);
        }
    }

    @EventHandler
    public void onFurnaceStartSmelt(final FurnaceStartSmeltEvent event) {
        RisingLavaSession session = plugin.getSession();
        if (session != null) {
            session.handleFurnaceSmelt(event);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerPortal(final PlayerPortalEvent event) {
        RisingLavaSession session = plugin.getSession();
        if (session != null) {
            session.handlePlayerPortal(event);
        }
    }
}
