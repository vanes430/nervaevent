package com.github.vanes430.eventcore.world;

import net.kyori.adventure.key.Key;
import net.thenextlvl.worlds.api.WorldsProvider;
import net.thenextlvl.worlds.api.generator.GeneratorType;
import net.thenextlvl.worlds.api.generator.LevelStem;
import net.thenextlvl.worlds.api.level.Level;
import net.thenextlvl.worlds.api.preset.Presets;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.EventCorePlugin;

/**
 * World management through the Worlds plugin (3.12.x API):
 * create (void / normal plains), unload, delete, morning + clear-weather lock,
 * plus shared arena setup and lobby-spawn fallback.
 */
public final class WorldManager {

    /**
     * Custom world preset from the bundled {@code eventcore_flat_forest}
     * datapack: gentle rolling terrain around y≈60–68, fixed biome
     * {@code minecraft:forest}, no water (sea level -64, aquifers disabled,
     * default fluid air). The datapack is installed into the main world's
     * {@code datapacks/} folder by {@link EventCorePlugin}; the server must be
     * restarted after the first install so the worldgen registry loads it.
     */
    private static final GeneratorType FLAT_FOREST = new GeneratorType(
            Key.key("eventcore", "flat_forest"), "flat-forest");

    private final WorldsProvider worldsProvider;
    private final EssentialsSpawnService essentialsSpawnService;

    public WorldManager(final WorldsProvider worldsProvider,
                        final EssentialsSpawnService essentialsSpawnService) {
        this.worldsProvider = worldsProvider;
        this.essentialsSpawnService = essentialsSpawnService;
    }

    /** True when the Worlds plugin registered its provider. */
    public boolean hasWorldsProvider() {
        return worldsProvider != null;
    }

    /** Worlds API provider. Throws if the Worlds plugin is missing. */
    public WorldsProvider getWorldsProvider() {
        if (worldsProvider == null) {
            throw new IllegalStateException(
                    "Worlds provider is not available — is the Worlds plugin installed?");
        }
        return worldsProvider;
    }

    /** The loaded world with this name, or null if it is not loaded. */
    public World getLoadedWorld(final String worldName) {
        return Bukkit.getWorld(worldName);
    }

    /**
     * Set the world border of a loaded world: center at
     * ({@code centerX}, {@code centerZ}) and size {@code radius * 2.0}.
     * Does nothing when the world is not loaded.
     */
    public void setGlobalBorder(final String worldName, final double centerX, final double centerZ, final double radius) {
        World world = Bukkit.getWorld(worldName);
        if (world == null) return;
        WorldBorder border = world.getWorldBorder();
        // 1. Set titik tengah (koordinat X dan Z)
        border.setCenter(centerX, centerZ);
        // 2. Set ukuran border (radius dikali 2 karena parameter menerima panjang sisi penuh)
        border.setSize(radius * 2.0);
    }

    /**
     * Apply the standard arena world settings and initialize its world border.
     *
     * <p>The border is centered at {@code (centerX, centerZ)} with a diameter
     * of {@code initialBorderSize}. Border damage is disabled, while the
     * supplied warning distance and time are retained for the shrinking show.</p>
     *
     * @param world arena world to configure; ignored when {@code null}
     * @param centerX border center X coordinate
     * @param centerZ border center Z coordinate
     * @param initialBorderSize initial border diameter
     * @param warningDistance border warning distance in blocks
     * @param warningTimeSeconds border warning time in seconds
     */
    public static void configureArenaWorld(final World world, final int centerX, final int centerZ,
                                           final double initialBorderSize, final int warningDistance,
                                           final int warningTimeSeconds) {
        if (world == null) {
            return;
        }
        world.setDifficulty(Difficulty.NORMAL);
        world.setPVP(true);
        world.setGameRule(GameRules.NATURAL_HEALTH_REGENERATION, true);
        world.setGameRule(GameRules.KEEP_INVENTORY, false);
        EventCore.setGlobalBorder(world.getName(), centerX, centerZ, initialBorderSize / 2.0);
        WorldBorder border = world.getWorldBorder();
        border.setWarningDistance(warningDistance);
        border.setWarningTimeTicks(warningTimeSeconds * 20);
        border.setDamageAmount(0.0);
        border.setDamageBuffer(0.0);
    }

    /**
     * Resolve the lobby spawn, preferring Essentials and falling back to the
     * first loaded world's spawn.
     *
     * @param plugin plugin used to log the fallback warning; may be {@code null}
     * @return the Essentials spawn, the main world spawn, or {@code null} when no world is loaded
     */
    public static Location getLobbyLocation(final JavaPlugin plugin) {
        Location essentialsSpawn = EventCore.getEssentialsSpawn();
        if (essentialsSpawn != null) {
            return essentialsSpawn;
        }
        if (plugin != null) {
            plugin.getLogger().warning("Essentials spawn is unavailable; using the main world spawn.");
        }
        List<World> worlds = Bukkit.getWorlds();
        if (worlds == null || worlds.isEmpty()) {
            return null;
        }
        return worlds.get(0).getSpawnLocation();
    }

    /**
     * Create a world asynchronously, then lock it to morning and clear weather.
     * {@link WorldKind#VOID}: empty flat world (no blocks).
     * {@link WorldKind#NORMAL}: flat rolling forest terrain, single biome
     * {@code minecraft:forest}, no water/oceans (custom world preset
     * {@code eventcore:flat_forest}).
     */
    public CompletableFuture<World> createWorld(final String worldName,
                                                final WorldKind worldKind) {
        return createWorld(worldName, worldKind, null);
    }

    /** Same as {@link #createWorld(String, WorldKind)} with an explicit seed. */
    public CompletableFuture<World> createWorld(final String worldName,
                                                final WorldKind worldKind,
                                                final Long seed) {
        if (worldName == null || worldName.isBlank()) {
            throw new IllegalArgumentException("worldName must not be blank");
        }
        if (worldKind == null) {
            throw new IllegalArgumentException("worldKind must not be null");
        }

        WorldsProvider provider = getWorldsProvider();
        Path worldDirectory = provider.levelView().getWorldContainer().resolve(worldName);

        Level.Builder builder = provider.levelBuilder(worldDirectory)
                .name(worldName)
                .levelStem(LevelStem.OVERWORLD);
        if (seed != null) {
            builder.seed(seed);
        }

        switch (worldKind) {
            case VOID -> builder
                    .generatorType(GeneratorType.FLAT)
                    .preset(Presets.THE_VOID);
            case NORMAL -> builder.generatorType(FLAT_FOREST);
        }

        Level level = builder.build();
        return level.createAsync().thenApply(world -> {
            lockMorningAndClearWeather(world);
            return world;
        });
    }

    /**
     * Unload a loaded world asynchronously (saving chunks first).
     *
     * @return future completing with true if the world was unloaded
     */
    public CompletableFuture<Boolean> unloadWorld(final String worldName) {
        World world = getLoadedWorld(worldName);
        if (world == null) {
            return CompletableFuture.completedFuture(false);
        }
        return unloadWorld(world);
    }

    /**
     * Unload a loaded world asynchronously (saving chunks first). Any player
     * still inside the world is teleported to the lobby spawn first. When the
     * plugin is enabled, unloading is delayed by 60 ticks; otherwise it happens
     * immediately so shutdown does not depend on scheduled tasks.
     */
    public CompletableFuture<Boolean> unloadWorld(final World world) {
        EventCorePlugin plugin = EventCorePlugin.getInstance();
        if (plugin == null || !plugin.isEnabled()) {
            evictPlayersSynchronously(world);
            return CompletableFuture.completedFuture(Bukkit.unloadWorld(world, false));
        }

        final String worldName = world.getName();
        return evictPlayers(world).thenCompose(ignored -> {
            EventCorePlugin currentPlugin = EventCorePlugin.getInstance();
            if (currentPlugin == null || !currentPlugin.isEnabled()) {
                evictPlayersSynchronously(world);
                return CompletableFuture.completedFuture(Bukkit.unloadWorld(world, false));
            }

            CompletableFuture<Boolean> result = new CompletableFuture<>();
            Bukkit.getScheduler().runTaskLater(currentPlugin, () -> {
                World loadedWorld = Bukkit.getWorld(worldName);
                if (loadedWorld == null) {
                    result.complete(false);
                    return;
                }
                evictPlayersSynchronously(loadedWorld);
                result.complete(Bukkit.unloadWorld(loadedWorld, false));
            }, 60L);
            return result;
        });
    }

    /**
     * Delete a world from the server and disk asynchronously. A loaded world is
     * unloaded before its folder is removed directly; a world that exists on
     * disk but is not loaded has its folder removed directly.
     *
     * @return future completing with true if the world no longer exists
     */
    public CompletableFuture<Boolean> deleteWorld(final String worldName) {
        World world = getLoadedWorld(worldName);
        if (world != null) {
            return deleteWorld(world);
        }
        return deleteWorldDirectory(worldName);
    }

    private CompletableFuture<Boolean> deleteWorldDirectory(final String worldName) {
        Path worldDirectory = getWorldsProvider().levelView().getWorldContainer().resolve(worldName);
        if (!Files.exists(worldDirectory)) {
            return CompletableFuture.completedFuture(true);
        }
        return CompletableFuture.supplyAsync(() -> deleteDirectory(worldDirectory));
    }

    private CompletableFuture<Boolean> deleteWorldImmediately(final World world) {
        String worldName = world.getName();
        if (Bukkit.getWorld(worldName) != null) {
            evictPlayersSynchronously(world);
            if (!Bukkit.unloadWorld(world, false)) {
                return CompletableFuture.completedFuture(false);
            }
        }
        return deleteWorldDirectory(worldName);
    }

    private static boolean deleteDirectory(final Path directory) {
        try (Stream<Path> paths = Files.walk(directory)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.delete(path);
                } catch (IOException exception) {
                    throw new IllegalStateException("Failed to delete " + path, exception);
                }
            });
            return true;
        } catch (IOException | IllegalStateException exception) {
            return false;
        }
    }

    /**
     * Delete a loaded world from the server and disk asynchronously. Any
     * player still inside the world is teleported to the lobby spawn first.
     * When the plugin is enabled, unloading and folder deletion are delayed by
     * 60 ticks; otherwise both happen immediately for shutdown compatibility.
     */
    public CompletableFuture<Boolean> deleteWorld(final World world) {
        EventCorePlugin plugin = EventCorePlugin.getInstance();
        if (plugin == null || !plugin.isEnabled()) {
            return deleteWorldImmediately(world);
        }

        final String worldName = world.getName();
        return evictPlayers(world).thenCompose(ignored -> {
            EventCorePlugin currentPlugin = EventCorePlugin.getInstance();
            if (currentPlugin == null || !currentPlugin.isEnabled()) {
                return deleteWorldImmediately(world);
            }

            CompletableFuture<Boolean> result = new CompletableFuture<>();
            Bukkit.getScheduler().runTaskLater(currentPlugin, () -> {
                World loadedWorld = Bukkit.getWorld(worldName);
                if (loadedWorld == null) {
                    deleteWorldDirectory(worldName).whenComplete((deleted, throwable) -> {
                        if (throwable != null) {
                            result.completeExceptionally(throwable);
                        } else {
                            result.complete(deleted);
                        }
                    });
                    return;
                }

                evictPlayersSynchronously(loadedWorld);
                if (!Bukkit.unloadWorld(loadedWorld, false)) {
                    result.complete(false);
                    return;
                }
                deleteWorldDirectory(worldName).whenComplete((deleted, throwable) -> {
                    if (throwable != null) {
                        result.completeExceptionally(throwable);
                    } else {
                        result.complete(deleted);
                    }
                });
            }, 60L);
            return result;
        });
    }

    /**
     * Teleport every player inside {@code world} immediately. This is used on
     * Bukkit's main thread immediately before an unload.
     */
    private void evictPlayersSynchronously(final World world) {
        List<Player> players = new ArrayList<>(world.getPlayers());
        if (players.isEmpty()) {
            return;
        }
        Location destination = resolveEvictionLocation(world);
        for (Player player : players) {
            player.teleport(destination);
        }
    }

    /**
     * Teleport every player inside {@code world} to the lobby spawn
     * (Essentials {@code spawns.default}, fallback main world spawn) and wait
     * until all teleports complete.
     */
    private CompletableFuture<Void> evictPlayers(final World world) {
        List<Player> players = new ArrayList<>(world.getPlayers());
        if (players.isEmpty()) {
            return CompletableFuture.completedFuture(null);
        }
        Location destination = resolveEvictionLocation(world);
        List<CompletableFuture<Boolean>> teleports = new ArrayList<>(players.size());
        for (Player player : players) {
            teleports.add(player.teleportAsync(destination));
        }
        return CompletableFuture.allOf(teleports.toArray(new CompletableFuture[0]));
    }

    private Location resolveEvictionLocation(final World world) {
        Location spawn = essentialsSpawnService != null ? essentialsSpawnService.getSpawnLocation() : null;
        if (spawn != null && spawn.getWorld() != null && !spawn.getWorld().equals(world)) {
            return spawn;
        }
        World mainWorld = Bukkit.getWorlds().get(0);
        if (!mainWorld.equals(world)) {
            return mainWorld.getSpawnLocation();
        }
        return world.getSpawnLocation();
    }

    /**
     * Lock a world to morning (time 1000) with frozen daylight cycle and
     * frozen clear weather.
     */
    private void lockMorningAndClearWeather(final World world) {
        world.setTime(1000L);
        world.setGameRule(GameRules.ADVANCE_TIME, false);
        world.setGameRule(GameRules.ADVANCE_WEATHER, false);
        world.setStorm(false);
        world.setThundering(false);
    }
}
