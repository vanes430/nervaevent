package com.github.vanes430.pvpbattleground.listener;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import com.github.vanes430.pvpbattleground.PvPBattleGroundPlugin;
import com.github.vanes430.pvpbattleground.session.PvPBattlegroundSession;
import com.github.vanes430.pvpbattleground.team.PvPBattlegroundTeam;
import com.github.vanes430.pvpbattleground.team.PvPBattlegroundTeamService;

/** Meneruskan event permainan PvPBattleground ke sesi aktif. */
public final class PvPBattlegroundListener implements Listener {

    private final PvPBattleGroundPlugin plugin;

    public PvPBattlegroundListener(final PvPBattleGroundPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onPlayerDeath(final PlayerDeathEvent event) {
        PvPBattlegroundSession session = plugin.getSession();
        if (session != null) {
            session.handlePlayerDeath(event);
        }
    }

    // HIGHEST: berjalan setelah EssentialsX Spawn agar lokasi respawn sesi menang.
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerRespawn(final PlayerRespawnEvent event) {
        PvPBattlegroundSession session = plugin.getSession();
        if (session != null) {
            session.handlePlayerRespawn(event);
        }
    }

    @EventHandler
    public void onPlayerQuit(final PlayerQuitEvent event) {
        PvPBattlegroundSession session = plugin.getSession();
        if (session != null) {
            session.handlePlayerQuit(event);
        }
        if (session == null || !session.isRunning()) {
            PvPBattlegroundTeamService teamService = plugin.getTeamService();
            if (teamService != null) {
                Player player = event.getPlayer();
                PvPBattlegroundTeam team = teamService.getTeamOf(player);
                boolean wasLeader = team != null
                        && player.getUniqueId().equals(team.getLeader());
                teamService.handlePlayerQuit(player);
                if (wasLeader && team != null && !team.isEmpty()) {
                    Player newLeader = Bukkit.getPlayer(team.getLeader());
                    if (newLeader != null && newLeader.isOnline()) {
                        plugin.getMessages().sendMessage(newLeader, "team.leader-changed",
                                "team", team.getName());
                    }
                }
            }
        }
    }

    @EventHandler
    public void onPlayerJoin(final PlayerJoinEvent event) {
        PvPBattlegroundSession session = plugin.getSession();
        if (session != null) {
            session.handlePlayerJoin(event);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityDamage(final EntityDamageEvent event) {
        PvPBattlegroundSession session = plugin.getSession();
        if (session != null) {
            session.handleEntityDamage(event);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityDamageByEntity(final EntityDamageByEntityEvent event) {
        PvPBattlegroundSession session = plugin.getSession();
        if (session != null) {
            session.handleFriendlyFire(event);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerPortal(final PlayerPortalEvent event) {
        PvPBattlegroundSession session = plugin.getSession();
        if (session != null) {
            session.handlePlayerPortal(event);
        }
    }
}
