package com.github.vanes430.capturetheflag.arena;

import com.github.vanes430.capturetheflag.CaptureTheFlagPlugin;
import com.github.vanes430.capturetheflag.config.CtfSettings;
import com.github.vanes430.eventcore.EventCore;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Arena world lifecycle for Capture The Flag: template cloning (no NORMAL fallback),
 * static border setup, and LocationQueueService-backed safe spawn picking.
 */
public final class CtfArenaService {

    public static final String LOCATION_QUEUE_KEY = "capturetheflag";

    private final CaptureTheFlagPlugin plugin;
    private final CtfSettings settings;

    public CtfArenaService(final CaptureTheFlagPlugin plugin, final CtfSettings settings) {
        this.plugin = plugin;
        this.settings = settings;
    }

    public Path getTemplatePath() {
        return settings.getTemplateFolder();
    }

    public boolean hasValidTemplate() {
        Path templateFolder = settings.getTemplateFolder();
        return templateFolder != null
                && Files.isDirectory(templateFolder)
                && Files.isRegularFile(templateFolder.resolve("level.dat"));
    }

    public CompletableFuture<World> prepareWorld() {
        String worldName = settings.getWorldName();
        Path templateFolder = settings.getTemplateFolder();
        if (!hasValidTemplate()) {
            CompletableFuture<World> failed = new CompletableFuture<>();
            failed.completeExceptionally(new IllegalStateException(
                    "Template arena CaptureTheFlag tidak ditemukan di " + templateFolder
                            + " (level.dat tidak ada)."));
            return failed;
        }
        return EventCore.createWorldFromTemplate(templateFolder, worldName).thenApply(world -> {
            EventCore.configureArenaWorld(
                    world,
                    (int) Math.floor(settings.getArenaCenterX()),
                    (int) Math.floor(settings.getArenaCenterZ()),
                    settings.getBorderSize(),
                    settings.getBorderWarningDistance(),
                    settings.getBorderWarningTimeSeconds());
            double radius = Math.max(4.0, (settings.getBorderSize() / 2.0) - 4.0);
            EventCore.startLocationQueue(
                    LOCATION_QUEUE_KEY,
                    world.getName(),
                    settings.getArenaCenterX(),
                    settings.getArenaCenterZ(),
                    radius,
                    radius,
                    60,
                    0,
                    20,
                    0);
            return world;
        });
    }

    public Location getLobbyLocation() {
        return EventCore.getLobbyLocation(plugin);
    }

    public boolean isValidArenaSpawn(final Location location) {
        if (location == null || location.getWorld() == null) {
            return false;
        }
        int minY = settings.getSpawnMinY();
        int maxY = settings.getSpawnMaxY();
        int y = location.getBlockY();
        if (y < minY || y > maxY) {
            return false;
        }
        World world = location.getWorld();
        int x = location.getBlockX();
        int z = location.getBlockZ();
        Block ground = world.getBlockAt(x, y - 1, z);
        if (ground.isLiquid() || !ground.getType().isSolid()) {
            return false;
        }
        Block feet = world.getBlockAt(x, y, z);
        Block head = world.getBlockAt(x, y + 1, z);
        return feet.isPassable() && !feet.isLiquid() && head.isPassable() && !head.isLiquid();
    }

    public Location randomSafeLocation(final World world) {
        for (int attempt = 0; attempt < 10; attempt++) {
            Location queued = EventCore.pollNextQueuedLocation(LOCATION_QUEUE_KEY);
            if (queued == null) {
                break;
            }
            if (queued.getWorld() != null
                    && queued.getWorld().getName().equals(world.getName())
                    && isValidArenaSpawn(queued)) {
                return queued.clone();
            }
        }
        double half = Math.max(4.0, (settings.getBorderSize() / 2.0) - 4.0);
        int minY = settings.getSpawnMinY();
        int maxY = settings.getSpawnMaxY();
        for (int attempt = 0; attempt < 80; attempt++) {
            double x = settings.getArenaCenterX() + ThreadLocalRandom.current().nextDouble(-half, half);
            double z = settings.getArenaCenterZ() + ThreadLocalRandom.current().nextDouble(-half, half);
            Location found = findSafeY(world, (int) Math.floor(x), (int) Math.floor(z), minY, maxY);
            if (found != null) {
                return found;
            }
        }
        int centerX = (int) Math.floor(settings.getArenaCenterX());
        int centerZ = (int) Math.floor(settings.getArenaCenterZ());
        Location fallback = findSafeY(world, centerX, centerZ, minY, maxY);
        return fallback != null ? fallback : new Location(world, centerX + 0.5, settings.getFlagY() + 1.0, centerZ + 0.5);
    }

    private static Location findSafeY(final World world, final int x, final int z,
                                      final int minY, final int maxY) {
        for (int y = maxY; y >= minY; y--) {
            Block ground = world.getBlockAt(x, y - 1, z);
            if (ground.isLiquid() || !ground.getType().isSolid()) {
                continue;
            }
            Block feet = world.getBlockAt(x, y, z);
            Block head = world.getBlockAt(x, y + 1, z);
            if (feet.isPassable() && !feet.isLiquid() && head.isPassable() && !head.isLiquid()) {
                return new Location(world, x + 0.5, y, z + 0.5);
            }
        }
        return null;
    }

    public void stopLocationQueue() {
        EventCore.stopLocationQueue(LOCATION_QUEUE_KEY);
    }

    public void deleteArenaWorld(final String worldName) {
        stopLocationQueue();
        EventCore.deleteWorld(worldName);
    }
}
