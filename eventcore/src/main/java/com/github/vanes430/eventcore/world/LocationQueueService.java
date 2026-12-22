package com.github.vanes430.eventcore.world;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.ThreadLocalRandom;
import com.github.vanes430.eventcore.EventCorePlugin;

/**
 * Simple ready-to-use random location queue — the essence of BetterRTP's
 * queue without database/safety/chunk scanning (our worlds are simple and
 * safe): a background task pre-generates random locations inside a square
 * area around a center, one per step, chunk loaded async, Y = highest block
 * + 1. A poll just pops a ready location (instant).
 * <p>
 * Queue sizes are provided by the requesting minigame: the main queue holds
 * {@code playerCount + teamCount} locations (1 per player, 1 per team) and
 * refills whenever a poll leaves the size at or below {@code queueMin}. An
 * additional {@code reserveSize} locations are kept in a separate internal
 * list — never merged with the main queue and not exposed through the API.
 */
public final class LocationQueueService {

    private final EventCorePlugin eventCorePlugin;
    private final Map<String, QueueState> queues = new ConcurrentHashMap<>();

    public LocationQueueService(final EventCorePlugin eventCorePlugin) {
        this.eventCorePlugin = eventCorePlugin;
    }

    /**
     * Start (or restart) a location queue for a key. Clears any existing queue.
     *
     * @param key         queue key (e.g. the minigame command name)
     * @param worldName   world name
     * @param centerX     center x (blocks)
     * @param centerZ     center z (blocks)
     * @param radiusX     square half-size on the x axis (blocks)
     * @param radiusZ     square half-size on the z axis (blocks)
     * @param playerCount registered online players (1 location each)
     * @param teamCount   teams (1 location each; 0 while teaming is not used)
     * @param queueMin    refill trigger: a poll refills when remaining size &lt;= this
     * @param reserveSize extra locations kept in a separate internal list
     */
    public void startQueue(final String key, final String worldName,
                           final double centerX, final double centerZ,
                           final double radiusX, final double radiusZ,
                           final int playerCount, final int teamCount,
                           final int queueMin, final int reserveSize) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("key must not be blank");
        }
        if (worldName == null || worldName.isBlank()) {
            throw new IllegalArgumentException("worldName must not be blank");
        }
        if (radiusX <= 0 || radiusZ <= 0) {
            throw new IllegalArgumentException("radii must be positive");
        }
        if (playerCount < 0 || teamCount < 0) {
            throw new IllegalArgumentException("playerCount and teamCount must not be negative");
        }
        final int queueMax = playerCount + teamCount;
        if (queueMax <= 0) {
            throw new IllegalArgumentException("queueMax (playerCount + teamCount) must be positive");
        }
        if (queueMin < 0 || queueMin > queueMax) {
            throw new IllegalArgumentException("queueMin must be between 0 and queueMax");
        }
        if (reserveSize < 0) {
            throw new IllegalArgumentException("reserveSize must not be negative");
        }

        stopQueue(key);
        QueueState state = new QueueState(key, worldName,
                (int) Math.floor(centerX - radiusX), (int) Math.ceil(centerX + radiusX),
                (int) Math.floor(centerZ - radiusZ), (int) Math.ceil(centerZ + radiusZ),
                queueMax, queueMin, reserveSize);
        queues.put(key, state);
        scheduleStep(state);
    }

    /**
     * Pop the next ready location from the queue (FIFO), or null when the
     * queue is empty/unknown. Triggers a background refill when the remaining
     * size is at or below {@code queueMin}.
     */
    public Location pollNextLocation(final String key) {
        QueueState state = queues.get(key);
        if (state == null) {
            return null;
        }
        Location location = state.locations.pollFirst();
        if (state.locations.size() <= state.queueMin) {
            scheduleStep(state);
        }
        return location;
    }

    /** Current number of ready locations for a key (0 when unknown). */
    public int getQueueSize(final String key) {
        QueueState state = queues.get(key);
        return state == null ? 0 : state.locations.size();
    }

    /**
     * Lowest block Y among the ready locations currently queued for a key
     * (main queue + internal reserve list), or null when the queue is
     * unknown/empty.
     */
    public Integer getLowestQueuedY(final String key) {
        QueueState state = queues.get(key);
        if (state == null) {
            return null;
        }
        int lowestY = Integer.MAX_VALUE;
        for (Location location : state.locations) {
            lowestY = Math.min(lowestY, location.getBlockY());
        }
        for (Location location : state.reserveLocations) {
            lowestY = Math.min(lowestY, location.getBlockY());
        }
        return lowestY == Integer.MAX_VALUE ? null : lowestY;
    }

    /** Stop the queue for a key (cancels filling and clears ready locations). */
    public void stopQueue(final String key) {
        QueueState state = queues.remove(key);
        if (state != null) {
            state.stopped = true;
            state.locations.clear();
            state.reserveLocations.clear();
        }
    }

    /** Stop all queues (called when eventcore disables). */
    public void stopAll() {
        for (QueueState state : queues.values()) {
            state.stopped = true;
            state.locations.clear();
            state.reserveLocations.clear();
        }
        queues.clear();
    }

    private static boolean isFull(final QueueState state) {
        return state.locations.size() >= state.queueMax
                && state.reserveLocations.size() >= state.reserveMax;
    }

    private void scheduleStep(final QueueState state) {
        synchronized (state) {
            if (state.stopped || state.scheduled) {
                return;
            }
            if (isFull(state)) {
                return;
            }
            state.scheduled = true;
        }
        eventCorePlugin.getServer().getScheduler().runTaskLater(eventCorePlugin, () -> {
            synchronized (state) {
                state.scheduled = false;
            }
            generateOne(state);
        }, 1L);
    }

    private void generateOne(final QueueState state) {
        if (state.stopped || isFull(state)) {
            return;
        }
        World world = Bukkit.getWorld(state.worldName);
        if (world == null) {
            stopQueue(state.key);
            return;
        }
        ThreadLocalRandom random = ThreadLocalRandom.current();
        int x = random.nextInt(state.minX, state.maxX + 1);
        int z = random.nextInt(state.minZ, state.maxZ + 1);
        world.getChunkAtAsync(x >> 4, z >> 4).whenComplete((chunk, error) -> {
            if (state.stopped) {
                return;
            }
            if (error != null || chunk == null) {
                scheduleStep(state);
                return;
            }
            int y = world.getHighestBlockYAt(x, z) + 1;
            Location location = new Location(world, x + 0.5, y, z + 0.5);
            if (state.locations.size() < state.queueMax) {
                state.locations.addLast(location);
            } else if (state.reserveLocations.size() < state.reserveMax) {
                state.reserveLocations.addLast(location);
            }
            scheduleStep(state);
        });
    }

    private static final class QueueState {
        private final String key;
        private final String worldName;
        private final int minX;
        private final int maxX;
        private final int minZ;
        private final int maxZ;
        private final int queueMax;
        private final int queueMin;
        private final int reserveMax;
        private final ConcurrentLinkedDeque<Location> locations = new ConcurrentLinkedDeque<>();
        /** Separate internal list — never merged with the main queue, no API. */
        private final ConcurrentLinkedDeque<Location> reserveLocations = new ConcurrentLinkedDeque<>();
        private volatile boolean stopped;
        private boolean scheduled;

        private QueueState(final String key, final String worldName,
                           final int minX, final int maxX,
                           final int minZ, final int maxZ,
                           final int queueMax, final int queueMin, final int reserveMax) {
            this.key = key;
            this.worldName = worldName;
            this.minX = minX;
            this.maxX = maxX;
            this.minZ = minZ;
            this.maxZ = maxZ;
            this.queueMax = queueMax;
            this.queueMin = queueMin;
            this.reserveMax = reserveMax;
        }
    }
}
