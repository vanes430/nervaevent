package com.github.vanes430.pacman;

import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.registration.EventMinigame;
import com.github.vanes430.eventcore.config.MessageFile;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

/** Pacman minigame plugin. All server access goes through EventCore. */
public final class PacmanPlugin extends JavaPlugin {

    private static PacmanPlugin instance;
    private MessageFile messages;
    private FileConfiguration configuration;
    private int minimumPlayers;

    @Override
    public void onEnable() {
        instance = this;
        messages = EventCore.getMessages(this);
        loadConfiguration();
        EventCore.setMinimumPlayers(EventMinigame.PACMAN, minimumPlayers);
        messages.logInfo("enabled");
        messages.sendMessage(getServer().getConsoleSender(), "enabled");
    }

    @Override
    public void onDisable() {
        if (messages != null) {
            messages.logInfo("disabled");
        }
        messages = null;
        configuration = null;
        minimumPlayers = 0;
        instance = null;
    }

    /** Load plugins/Pacman/config.yml (bundled default copied on first run). */
    private void loadConfiguration() {
        EventCore.savePluginResource(this, "config.yml", false);
        configuration = EventCore.getPluginConfig(this);
        minimumPlayers = Math.max(1, configuration.getInt("minimum-players", 3));
    }

    public static PacmanPlugin getInstance() {
        return instance;
    }

    public MessageFile getMessages() {
        return messages;
    }

    public FileConfiguration getConfiguration() {
        return configuration;
    }

    /** Minimum registered players that must be online to start the event. */
    public int getMinimumPlayers() {
        return minimumPlayers;
    }
}
