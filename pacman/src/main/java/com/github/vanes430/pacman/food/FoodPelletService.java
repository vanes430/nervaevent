package com.github.vanes430.pacman.food;

import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.pacman.session.PacmanSession;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.util.Iterator;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Spawns collectible {@link Material#SNOWBALL} food pellets across the arena
 * floor (150–300 stocked with periodic refill) and handles vanilla item pickup.
 */
public final class FoodPelletService {

    private final PacmanSession session;
    private final Set<UUID> pellets = ConcurrentHashMap.newKeySet();
    private BukkitTask refillTask;
    private BukkitTask pickupTask;

    public FoodPelletService(final PacmanSession session) {
        this.session = session;
    }

    public void start() {
        // Pre-stock the arena up to food.min-count immediately.
        World world = session.world();
        int initial = session.settings().getFoodMinCount();
        for (int i = 0; i < initial; i++) {
            spawnPelletAt(session.arenaService().randomSafeLocation(world));
        }
        long interval = session.settings().getFoodRefillIntervalTicks();
        refillTask = Bukkit.getScheduler().runTaskTimer(session.plugin(), this::refillBatch, interval, interval);
        pickupTask = Bukkit.getScheduler().runTaskTimer(session.plugin(), this::scanExtendedPickup, 2L, 2L);
    }

    public void stop() {
        if (refillTask != null) {
            refillTask.cancel();
            refillTask = null;
        }
        if (pickupTask != null) {
            pickupTask.cancel();
            pickupTask = null;
        }
        clearAll();
    }

    public void spawnPelletAt(final Location location) {
        spawnPelletAt(location, 10);
    }

    public void spawnPelletAt(final Location location, final int pickupDelayTicks) {
        if (location == null || location.getWorld() == null) {
            return;
        }
        if (pellets.size() >= session.settings().getFoodMaxCount()) {
            return;
        }
        Item item = location.getWorld().dropItem(location, new ItemStack(Material.SNOWBALL, 1));
        item.setPickupDelay(Math.max(0, pickupDelayTicks));
        item.setUnlimitedLifetime(true);
        item.setGlowing(true);
        pellets.add(item.getUniqueId());
    }

    public void handlePickup(final EntityPickupItemEvent event) {
        UUID itemId = event.getItem().getUniqueId();
        if (!pellets.contains(itemId)) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getEntity() instanceof Player player) || !session.isRunning()) {
            return;
        }
        consumePellet(player, event.getItem());
    }

    private void scanExtendedPickup() {
        if (!session.isRunning()) {
            return;
        }
        double radius = session.settings().getFoodPickupRadius();
        if (radius <= 0.0) {
            return;
        }
        for (Player player : session.onlineAlivePlayers()) {
            if (player.getGameMode() != org.bukkit.GameMode.SURVIVAL) {
                continue;
            }
            for (Entity nearby : player.getNearbyEntities(radius, radius, radius)) {
                if (nearby instanceof Item item && item.isValid() && !item.isDead()
                        && item.getPickupDelay() <= 0 && pellets.contains(item.getUniqueId())) {
                    consumePellet(player, item);
                }
            }
        }
    }

    private void consumePellet(final Player player, final Item item) {
        PacmanSession.Participant data = session.getParticipant(player.getUniqueId());
        if (data == null || data.eliminated || player.getGameMode() != org.bukkit.GameMode.SURVIVAL) {
            return;
        }
        if (!pellets.remove(item.getUniqueId())) {
            return;
        }
        item.remove();
        session.sizeService().addMass(player, session.settings().getFoodMassPerPellet());
        int pointGain = session.settings().getFoodPointsPerPellet();
        if (pointGain > 0) {
            data.points += pointGain;
        }
        EventCore.playSound(player, session.settings().getSounds().pickup(), 0.7f, 1.3f);
        session.uiService().updatePlayer(player);
    }

    public void handleItemMerge(final ItemMergeEvent event) {
        if (pellets.contains(event.getEntity().getUniqueId())
                || pellets.contains(event.getTarget().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    public void scatterPelletsAround(final Location center, final int count) {
        if (center == null || center.getWorld() == null || count <= 0) {
            return;
        }
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        for (int i = 0; i < count; i++) {
            double dx = rng.nextDouble(-2.5, 2.5);
            double dz = rng.nextDouble(-2.5, 2.5);
            spawnPelletAt(center.clone().add(dx, 0.2, dz), 10);
        }
    }

    public void clearAll() {
        for (UUID id : pellets) {
            Entity entity = Bukkit.getEntity(id);
            if (entity != null) {
                entity.remove();
            }
        }
        pellets.clear();
    }

    private void refillBatch() {
        if (!session.isRunning()) {
            return;
        }
        Iterator<UUID> iterator = pellets.iterator();
        while (iterator.hasNext()) {
            Entity entity = Bukkit.getEntity(iterator.next());
            if (entity == null || !entity.isValid() || entity.isDead()) {
                iterator.remove();
            }
        }
        World world = session.world();
        int batch = session.settings().getFoodRefillBatch();
        int max = session.settings().getFoodMaxCount();
        for (int i = 0; i < batch && pellets.size() < max; i++) {
            spawnPelletAt(session.arenaService().randomSafeLocation(world), 10);
        }
    }
}
