package com.github.vanes430.pacman.listener;

import com.github.vanes430.pacman.PacmanPlugin;
import com.github.vanes430.pacman.session.PacmanSession;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * Forwards Bukkit events to the active {@link PacmanSession}.
 */
public final class PacmanListener implements Listener {

    private final PacmanPlugin plugin;

    public PacmanListener(final PacmanPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityDamageByEntity(final EntityDamageByEntityEvent event) {
        PacmanSession session = plugin.getActiveSession();
        if (session != null && session.isRunning()) {
            session.combatService().handleEntityDamageByEntity(event);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityDamage(final EntityDamageEvent event) {
        PacmanSession session = plugin.getActiveSession();
        if (session != null && session.isRunning()) {
            session.combatService().handleEntityDamage(event);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onEntityPickupItem(final EntityPickupItemEvent event) {
        PacmanSession session = plugin.getActiveSession();
        if (session != null && session.isRunning()) {
            session.foodService().handlePickup(event);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onItemMerge(final ItemMergeEvent event) {
        PacmanSession session = plugin.getActiveSession();
        if (session != null && session.isRunning()) {
            session.foodService().handleItemMerge(event);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerDeath(final PlayerDeathEvent event) {
        PacmanSession session = plugin.getActiveSession();
        if (session != null && session.isRunning()) {
            session.combatService().handlePlayerDeath(event);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerDropItem(final PlayerDropItemEvent event) {
        PacmanSession session = plugin.getActiveSession();
        if (session == null || !session.isRunning()) {
            return;
        }
        if (session.combatService().isEaterItem(event.getItemDrop().getItemStack())) {
            event.setCancelled(true);
            plugin.getMessages().sendActionBar(event.getPlayer(), "game.eater-item.cant-drop");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryClick(final InventoryClickEvent event) {
        PacmanSession session = plugin.getActiveSession();
        if (session == null || !session.isRunning()) {
            return;
        }
        if (!(event.getWhoClicked() instanceof Player)) {
            return;
        }
        if (session.combatService().isEaterItem(event.getCurrentItem())
                || session.combatService().isEaterItem(event.getCursor())) {
            if (event.getClickedInventory() != event.getWhoClicked().getInventory()) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler
    public void onPlayerQuit(final PlayerQuitEvent event) {
        PacmanSession session = plugin.getActiveSession();
        if (session != null) {
            session.handleQuit(event.getPlayer());
        }
    }

    @EventHandler
    public void onPlayerJoin(final PlayerJoinEvent event) {
        PacmanSession session = plugin.getActiveSession();
        if (session != null && session.isRunning()) {
            session.handleJoin(event.getPlayer());
            return;
        }
        Player player = event.getPlayer();
        AttributeInstance scale = player.getAttribute(Attribute.SCALE);
        if (scale != null && scale.getBaseValue() != 1.0) {
            scale.setBaseValue(1.0);
        }
        AttributeInstance reach = player.getAttribute(Attribute.ENTITY_INTERACTION_RANGE);
        if (reach != null && reach.getBaseValue() != 3.0) {
            reach.setBaseValue(3.0);
        }
        player.setGlowing(false);
    }
}
