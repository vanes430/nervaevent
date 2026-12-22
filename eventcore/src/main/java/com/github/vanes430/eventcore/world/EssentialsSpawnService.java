package com.github.vanes430.eventcore.world;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.UUID;
import com.github.vanes430.eventcore.EventCorePlugin;

/**
 * Reads the lobby spawn location from Essentials' {@code spawn.yml}
 * ({@code plugins/Essentials/spawn.yml} → {@code spawns.default}). Used as the
 * lobby destination when an event ends or aborts.
 */
public final class EssentialsSpawnService {

    private static final String SPAWN_FILE = "Essentials/spawn.yml";
    private static final String SPAWN_SECTION = "spawns.default";

    private final EventCorePlugin eventCorePlugin;

    public EssentialsSpawnService(final EventCorePlugin eventCorePlugin) {
        this.eventCorePlugin = eventCorePlugin;
    }

    /** Spawn location from Essentials, or null when the file/world is unavailable. */
    public Location getSpawnLocation() {
        File pluginsFolder = eventCorePlugin.getDataFolder().getParentFile();
        if (pluginsFolder == null) {
            return null;
        }
        File spawnFile = new File(pluginsFolder, SPAWN_FILE);
        if (!spawnFile.isFile()) {
            return null;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(spawnFile);
        if (!yaml.isConfigurationSection(SPAWN_SECTION)) {
            return null;
        }
        World world = resolveWorld(
                yaml.getString(SPAWN_SECTION + ".world-name"),
                yaml.getString(SPAWN_SECTION + ".world"));
        if (world == null) {
            return null;
        }
        double x = yaml.getDouble(SPAWN_SECTION + ".x");
        double y = yaml.getDouble(SPAWN_SECTION + ".y");
        double z = yaml.getDouble(SPAWN_SECTION + ".z");
        float yaw = (float) yaml.getDouble(SPAWN_SECTION + ".yaw");
        float pitch = (float) yaml.getDouble(SPAWN_SECTION + ".pitch");
        return new Location(world, x, y, z, yaw, pitch);
    }

    private World resolveWorld(final String worldName, final String worldUuid) {
        if (worldName != null) {
            World world = Bukkit.getWorld(worldName);
            if (world != null) {
                return world;
            }
        }
        if (worldUuid != null) {
            try {
                World world = Bukkit.getWorld(UUID.fromString(worldUuid));
                if (world != null) {
                    return world;
                }
            } catch (IllegalArgumentException ignored) {
                // invalid UUID in spawn.yml
            }
        }
        return null;
    }
}
