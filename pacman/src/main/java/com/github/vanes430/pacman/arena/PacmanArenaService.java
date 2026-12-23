package com.github.vanes430.pacman.arena;

import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.world.WorldKind;
import com.github.vanes430.pacman.PacmanPlugin;
import com.github.vanes430.pacman.config.PacmanSettings;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Arena world lifecycle (template cloning with normal-world fallback),
 * static border setup, and safe random spawn picking.
 */
public final class PacmanArenaService {

    private final PacmanPlugin plugin;
    private final PacmanSettings settings;

    public PacmanArenaService(final PacmanPlugin plugin, final PacmanSettings settings) {
        this.plugin = plugin;
        this.settings = settings;
    }

    public CompletableFuture<World> prepareWorld() {
        String worldName = settings.getWorldName();
        Path templateFolder = settings.getTemplateFolder();
        CompletableFuture<World> future;
        if (Files.isDirectory(templateFolder)) {
            future = EventCore.createWorldFromTemplate(templateFolder, worldName);
        } else {
            plugin.getLogger().warning("Arena template folder not found at "
                    + templateFolder + " — falling back to NORMAL world.");
            future = EventCore.createWorld(worldName, WorldKind.NORMAL);
        }
        return future.thenApply(world -> {
            EventCore.configureArenaWorld(
                    world,
                    (int) Math.floor(settings.getArenaCenterX()),
                    (int) Math.floor(settings.getArenaCenterZ()),
                    settings.getBorderSize(),
                    settings.getBorderWarningDistance(),
                    settings.getBorderWarningTimeSeconds());
            return world;
        });
    }

    public Location getLobbyLocation() {
        return EventCore.getLobbyLocation(plugin);
    }

    public Location randomSafeLocation(final World world) {
        double half = Math.max(4.0, (settings.getBorderSize() / 2.0) - 4.0);
        double x = settings.getArenaCenterX() + ThreadLocalRandom.current().nextDouble(-half, half);
        double z = settings.getArenaCenterZ() + ThreadLocalRandom.current().nextDouble(-half, half);
        int blockX = (int) Math.floor(x);
        int blockZ = (int) Math.floor(z);
        Block highest = world.getHighestBlockAt(blockX, blockZ);
        return new Location(world, blockX + 0.5, highest.getY() + 1.0, blockZ + 0.5);
    }

    public void deleteArenaWorld(final String worldName) {
        EventCore.deleteWorld(worldName);
    }
}
