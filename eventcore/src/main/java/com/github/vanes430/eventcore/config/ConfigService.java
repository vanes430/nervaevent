package com.github.vanes430.eventcore.config;

import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.EventCorePlugin;

/**
 * Config gateway over Paper's built-in SnakeYAML-backed loader.
 * Game plugins never touch config files directly — they call EventCore,
 * which delegates here.
 */
public final class ConfigService {

    public FileConfiguration getPluginConfig(final JavaPlugin plugin) {
        return plugin.getConfig();
    }

    public void savePluginConfig(final JavaPlugin plugin) {
        plugin.saveConfig();
    }

    public void reloadPluginConfig(final JavaPlugin plugin) {
        plugin.reloadConfig();
    }

    public void savePluginResource(final JavaPlugin plugin,
                                   final String resourcePath,
                                   final boolean replaceExisting) {
        File target = new File(plugin.getDataFolder(), resourcePath);
        if (!replaceExisting && target.exists()) {
            return;
        }
        plugin.saveResource(resourcePath, replaceExisting);
    }

    public File getPluginDataFolder(final JavaPlugin plugin) {
        return plugin.getDataFolder();
    }

    /** Load an arbitrary YAML file (SnakeYAML-backed) from a plugin's data folder. */
    public FileConfiguration loadYamlFile(final JavaPlugin plugin, final String fileName) {
        File file = new File(plugin.getDataFolder(), fileName);
        return YamlConfiguration.loadConfiguration(file);
    }

    /** Save a {@link FileConfiguration} to a file inside a plugin's data folder. */
    public void saveYamlFile(final JavaPlugin plugin, final String fileName,
                             final FileConfiguration configuration) {
        File file = new File(plugin.getDataFolder(), fileName);
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        try {
            configuration.save(file);
        } catch (IOException exception) {
            EventCorePlugin.getInstance().getLogger().warning("Failed to save " + fileName
                    + " for " + plugin.getName() + ": " + exception.getMessage());
        }
    }
}
