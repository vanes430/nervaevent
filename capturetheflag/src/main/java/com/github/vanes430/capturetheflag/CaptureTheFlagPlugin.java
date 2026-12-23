package com.github.vanes430.capturetheflag;

import com.github.vanes430.capturetheflag.arena.CtfArenaService;
import com.github.vanes430.capturetheflag.config.CtfSettings;
import com.github.vanes430.capturetheflag.listener.CtfListener;
import com.github.vanes430.capturetheflag.session.CtfSession;
import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.config.MessageFile;
import com.github.vanes430.eventcore.registration.EventMinigame;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.concurrent.CompletableFuture;

/**
 * Capture The Flag (Team of 3) minigame plugin.
 */
public final class CaptureTheFlagPlugin extends JavaPlugin {

    private static CaptureTheFlagPlugin instance;
    private MessageFile messages;
    private FileConfiguration configuration;
    private CtfSettings settings;
    private CtfArenaService arenaService;
    private World preparedWorld;
    private CtfSession activeSession;

    @Override
    public void onEnable() {
        instance = this;
        messages = EventCore.getMessages(this);
        loadConfiguration();
        arenaService = new CtfArenaService(this, settings);

        EventCore.setMinimumPlayers(EventMinigame.CAPTURETHEFLAG, settings.getMinimumPlayers());
        EventCore.registerOpenValidator(EventMinigame.CAPTURETHEFLAG, () ->
                arenaService.hasValidTemplate()
                        ? null
                        : "Template arena CaptureTheFlag tidak ditemukan di "
                                + arenaService.getTemplatePath() + " (level.dat tidak ada).");
        EventCore.setStartHandler(EventMinigame.CAPTURETHEFLAG, this::prepareArenaWorld);
        EventCore.setCountdownReadyCheck(EventMinigame.CAPTURETHEFLAG, () -> preparedWorld != null);
        EventCore.setStartedHandler(EventMinigame.CAPTURETHEFLAG, this::startSession);
        EventCore.setResetHandler(EventMinigame.CAPTURETHEFLAG, this::abortSession);

        getServer().getPluginManager().registerEvents(new CtfListener(this), this);
        messages.logInfo("enabled");
        messages.sendMessage(getServer().getConsoleSender(), "enabled");
    }

    @Override
    public void onDisable() {
        abortSession();
        if (arenaService != null) {
            arenaService.stopLocationQueue();
        }
        if (messages != null) {
            messages.logInfo("disabled");
        }
        preparedWorld = null;
        arenaService = null;
        settings = null;
        messages = null;
        configuration = null;
        instance = null;
    }

    private void loadConfiguration() {
        EventCore.savePluginResource(this, "config.yml", false);
        configuration = EventCore.getPluginConfig(this);
        settings = CtfSettings.from(configuration);
    }

    private CompletableFuture<Void> prepareArenaWorld() {
        preparedWorld = null;
        CompletableFuture<Void> done = new CompletableFuture<>();
        arenaService.prepareWorld().whenComplete((world, error) -> {
            if (error != null || world == null) {
                getLogger().warning("Failed to prepare CaptureTheFlag arena world: "
                        + (error != null ? error.getMessage() : "null world"));
                done.completeExceptionally(error != null ? error : new IllegalStateException("null world"));
                return;
            }
            Bukkit.getScheduler().runTask(this, () -> {
                preparedWorld = world;
                messages.broadcast("world.created");
                done.complete(null);
            });
        });
        return done;
    }

    private void startSession() {
        if (preparedWorld == null) {
            return;
        }
        activeSession = new CtfSession(this, settings, arenaService, preparedWorld);
        activeSession.start();
    }

    private void abortSession() {
        if (activeSession != null) {
            activeSession.abort();
            activeSession = null;
        }
        if (arenaService != null) {
            arenaService.stopLocationQueue();
        }
        preparedWorld = null;
    }

    public static CaptureTheFlagPlugin getInstance() { return instance; }
    public MessageFile getMessages() { return messages; }
    public FileConfiguration getConfiguration() { return configuration; }
    public CtfSettings getSettings() { return settings; }
    public CtfSession getActiveSession() { return activeSession; }
}
