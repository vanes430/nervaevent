package com.github.vanes430.pacman;

import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.config.MessageFile;
import com.github.vanes430.eventcore.registration.EventMinigame;
import com.github.vanes430.pacman.arena.PacmanArenaService;
import com.github.vanes430.pacman.config.PacmanSettings;
import com.github.vanes430.pacman.listener.PacmanListener;
import com.github.vanes430.pacman.session.PacmanSession;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;

/** Pacman (Slither.io-style) solo minigame plugin. */
public final class PacmanPlugin extends JavaPlugin {

    private static PacmanPlugin instance;
    private MessageFile messages;
    private FileConfiguration configuration;
    private PacmanSettings settings;
    private PacmanArenaService arenaService;
    private World preparedWorld;
    private PacmanSession activeSession;

    @Override
    public void onEnable() {
        instance = this;
        messages = EventCore.getMessages(this);
        loadConfiguration();
        arenaService = new PacmanArenaService(this, settings);

        EventCore.setMinimumPlayers(EventMinigame.PACMAN, settings.getMinimumPlayers());
        EventCore.registerOpenValidator(EventMinigame.PACMAN, () ->
                arenaService.hasValidTemplate()
                        ? null
                        : "Template arena Pacman tidak ditemukan di "
                                + arenaService.getTemplatePath() + " (level.dat tidak ada).");
        EventCore.setStartHandler(EventMinigame.PACMAN, this::prepareArenaWorld);
        EventCore.setCountdownReadyCheck(EventMinigame.PACMAN, () -> preparedWorld != null);
        EventCore.setStartedHandler(EventMinigame.PACMAN, this::startSession);
        EventCore.setResetHandler(EventMinigame.PACMAN, this::abortSession);

        getServer().getPluginManager().registerEvents(new PacmanListener(this), this);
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
        settings = PacmanSettings.from(configuration);
    }

    private java.util.concurrent.CompletableFuture<Void> prepareArenaWorld() {
        preparedWorld = null;
        java.util.concurrent.CompletableFuture<Void> done = new java.util.concurrent.CompletableFuture<>();
        arenaService.prepareWorld().whenComplete((world, error) -> {
            if (error != null || world == null) {
                getLogger().warning("Failed to prepare Pacman arena world: "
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
            getLogger().warning("Pacman world is not ready — cannot start session.");
            EventCore.resetRegistration();
            return;
        }
        List<Player> players = new java.util.ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (EventCore.isPlayerRegistered(player)) {
                players.add(player);
            }
        }
        abortSession();
        activeSession = new PacmanSession(this, settings, arenaService, preparedWorld);
        activeSession.start(players);
    }

    private void abortSession() {
        if (activeSession != null) {
            activeSession.abort();
            activeSession = null;
        }
    }

    public static PacmanPlugin getInstance() { return instance; }
    public MessageFile getMessages() { return messages; }
    public FileConfiguration getConfiguration() { return configuration; }
    public PacmanSettings getSettings() { return settings; }
    public PacmanSession getActiveSession() { return activeSession; }
    public int getMinimumPlayers() { return settings != null ? settings.getMinimumPlayers() : 0; }
}
