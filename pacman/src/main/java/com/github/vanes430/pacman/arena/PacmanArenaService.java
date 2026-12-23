package com.github.vanes430.pacman.arena;

import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.pacman.PacmanPlugin;
import com.github.vanes430.pacman.config.PacmanSettings;
import org.bukkit.Difficulty;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Arena world lifecycle (template cloning required, no normal-world fallback),
 * static border setup, and safe random spawn picking.
 */
public final class PacmanArenaService {

    public static final String LOCATION_QUEUE_KEY = "pacman";

    private final PacmanPlugin plugin;
    private final PacmanSettings settings;

    public PacmanArenaService(final PacmanPlugin plugin, final PacmanSettings settings) {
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
                    "Template arena Pacman tidak ditemukan di " + templateFolder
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
            world.setDifficulty(Difficulty.PEACEFUL);
            double radius = Math.max(4.0, (settings.getBorderSize() / 2.0) - 4.0);
            int poolSize = Math.max(150, settings.getFoodMaxCount() + 50);
            int queueMin = Math.max(20, poolSize / 3);
            EventCore.startLocationQueue(
                    LOCATION_QUEUE_KEY,
                    world.getName(),
                    settings.getArenaCenterX(),
                    settings.getArenaCenterZ(),
                    radius,
                    radius,
                    poolSize,
                    0,
                    queueMin,
                    0);
            return world;
        });
    }

    public Location getLobbyLocation() {
        return EventCore.getLobbyLocation(plugin);
    }

    public Location randomSafeLocation(final World world) {
        Location queued = EventCore.pollNextQueuedLocation(LOCATION_QUEUE_KEY);
        if (queued != null && queued.getWorld() != null
                && queued.getWorld().getName().equals(world.getName())) {
            return queued.clone();
        }
        double half = Math.max(4.0, (settings.getBorderSize() / 2.0) - 4.0);
        double x = settings.getArenaCenterX() + ThreadLocalRandom.current().nextDouble(-half, half);
        double z = settings.getArenaCenterZ() + ThreadLocalRandom.current().nextDouble(-half, half);
        int blockX = (int) Math.floor(x);
        int blockZ = (int) Math.floor(z);
        Block highest = world.getHighestBlockAt(blockX, blockZ);
        return new Location(world, blockX + 0.5, highest.getY() + 1.0, blockZ + 0.5);
    }

    public void stopLocationQueue() {
        EventCore.stopLocationQueue(LOCATION_QUEUE_KEY);
    }

    public void deleteArenaWorld(final String worldName) {
        stopLocationQueue();
        EventCore.deleteWorld(worldName);
    }
}
