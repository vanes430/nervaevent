package com.github.vanes430.capturetheflag;

import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.config.MessageFile;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

/** CaptureTheFlag minigame plugin. All server access goes through EventCore. */
public final class CaptureTheFlagPlugin extends JavaPlugin {

    private static CaptureTheFlagPlugin instance;
    private MessageFile messages;
    private FileConfiguration configuration;

    @Override
    public void onEnable() {
        instance = this;
        messages = EventCore.getMessages(this);
        loadConfiguration();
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
        instance = null;
    }

    /** Load plugins/CaptureTheFlag/config.yml (bundled default copied on first run). */
    private void loadConfiguration() {
        EventCore.savePluginResource(this, "config.yml", false);
        configuration = EventCore.getPluginConfig(this);
    }

    public static CaptureTheFlagPlugin getInstance() {
        return instance;
    }

    public MessageFile getMessages() {
        return messages;
    }

    public FileConfiguration getConfiguration() {
        return configuration;
    }
}
