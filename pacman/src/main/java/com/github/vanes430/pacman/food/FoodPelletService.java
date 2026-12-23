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
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.util.Iterator;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Spawns collectible {@link Material#SNOWBALL} food pellets across the arena
 * floor (150–300 stocked with periodic refill) and handles proximity pickup.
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
        pickupTask = Bukkit.getScheduler().runTaskTimer(session.plugin(), this::checkPickups, 4L, 4L);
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
        if (location == null || location.getWorld() == null) {
            return;
        }
        if (pellets.size() >= session.settings().getFoodMaxCount()) {
            return;
        }
        Item item = location.getWorld().dropItem(location, new ItemStack(Material.SNOWBALL, 1));
        item.setPickupDelay(Integer.MAX_VALUE);
        item.setUnlimitedLifetime(true);
        item.setGlowing(true);
        pellets.add(item.getUniqueId());
    }

    public void scatterPelletsAround(final Location center, final int count) {
        if (center == null || center.getWorld() == null || count <= 0) {
            return;
        }
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        for (int i = 0; i < count; i++) {
            double dx = rng.nextDouble(-2.5, 2.5);
            double dz = rng.nextDouble(-2.5, 2.5);
            spawnPelletAt(center.clone().add(dx, 0.2, dz));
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
        World world = session.world();
        int batch = session.settings().getFoodRefillBatch();
        int max = session.settings().getFoodMaxCount();
        for (int i = 0; i < batch && pellets.size() < max; i++) {
            spawnPelletAt(session.arenaService().randomSafeLocation(world));
        }
    }

    private void checkPickups() {
        if (!session.isRunning() || pellets.isEmpty()) {
            return;
        }
        double radius = session.settings().getFoodPickupRadius();
        double radiusSq = radius * radius;
        double massGain = session.settings().getFoodMassPerPellet();
        int pointGain = session.settings().getFoodPointsPerPellet();
        Iterator<UUID> iterator = pellets.iterator();
        while (iterator.hasNext()) {
            UUID id = iterator.next();
            Entity entity = Bukkit.getEntity(id);
            if (entity == null || !entity.isValid() || entity.isDead()) {
                iterator.remove();
                continue;
            }
            Location pelletLoc = entity.getLocation();
            for (Player player : session.onlineAlivePlayers()) {
                if (!player.getWorld().equals(pelletLoc.getWorld())) {
                    continue;
                }
                if (player.getLocation().distanceSquared(pelletLoc) <= radiusSq) {
                    entity.remove();
                    iterator.remove();
                    session.sizeService().addMass(player, massGain);
                    PacmanSession.Participant data = session.getParticipant(player.getUniqueId());
                    if (data != null && pointGain > 0) {
                        data.points += pointGain;
                    }
                    EventCore.playSound(player, session.settings().getSounds().pickup(), 0.7f, 1.3f);
                    session.uiService().updatePlayer(player);
                    break;
                }
            }
        }
    }
}
