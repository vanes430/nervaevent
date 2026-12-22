package com.github.vanes430.risinglava;

import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.registration.EventMinigame;
import com.github.vanes430.eventcore.combat.EventStarterKitItem;
import com.github.vanes430.eventcore.config.MessageFile;
import com.github.vanes430.eventcore.world.WorldKind;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import com.github.vanes430.risinglava.config.RisingLavaSettings;
import com.github.vanes430.risinglava.arena.RisingLavaArenaService;
import com.github.vanes430.risinglava.listener.RisingLavaListener;
import com.github.vanes430.risinglava.session.RisingLavaSession;

/** RisingLava minigame plugin. All server access goes through EventCore. */
public final class RisingLavaPlugin extends JavaPlugin {

    private static final String ARENA_SHAPE = "square";
    private static final String ARENA_PATTERN = "region";
    /** Teaming is not implemented yet — team locations are reserved via this count (0 now). */
    private static final int TEAM_COUNT = 0;
    /** Extra reserve locations kept in a separate internal list (not merged). */
    private static final int LOCATION_RESERVE_SIZE = 10;

    private static RisingLavaPlugin instance;

    private MessageFile messages;
    private FileConfiguration configuration;
    private RisingLavaSettings settings;
    private RisingLavaArenaService arenaService;
    private RisingLavaSession session;
    private int arenaCenterX;
    private int arenaCenterZ;
    private int locationQueueTargetSize;

    @Override
    public void onEnable() {
        instance = this;
        loadMessages();
        loadConfiguration();
        this.arenaService = new RisingLavaArenaService(this);
        registerEventHooks();
        getServer().getPluginManager().registerEvents(new RisingLavaListener(this), this);
        messages.logInfo("enabled");
        messages.sendMessage(getServer().getConsoleSender(), "enabled");
    }

    @Override
    public void onDisable() {
        if (session != null) {
            session.abort();
            session = null;
        }
        EventCore.clearTabBossBars();
        EventCore.stopLocationQueue(getQueueKey());
        EventCore.setStartHandler(EventMinigame.RISINGLAVA, null);
        EventCore.setCountdownReadyCheck(EventMinigame.RISINGLAVA, null);
        EventCore.setStartedHandler(EventMinigame.RISINGLAVA, null);
        EventCore.setResetHandler(EventMinigame.RISINGLAVA, null);
        if (messages != null) {
            messages.logInfo("disabled");
        }
        messages = null;
        configuration = null;
        settings = null;
        arenaService = null;
        arenaCenterX = 0;
        arenaCenterZ = 0;
        locationQueueTargetSize = 0;
        instance = null;
    }

    /** Load plugins/RisingLava/messages.yml (bundled default copied on first run). */
    private void loadMessages() {
        this.messages = EventCore.getMessages(this);
    }

    /** Load plugins/RisingLava/config.yml (bundled default copied on first run). */
    private void loadConfiguration() {
        EventCore.savePluginResource(this, "config.yml", false);
        this.configuration = EventCore.getPluginConfig(this);
        this.settings = RisingLavaSettings.fromConfiguration(configuration, getLogger()::warning);
    }

    /** Clear the player's inventory and give the configured starter kit. */
    public void giveStarterKit(final Player player) {
        List<EventStarterKitItem> items = new ArrayList<>(settings.getStarterKit().size());
        for (RisingLavaSettings.StarterKitItem item : settings.getStarterKit()) {
            items.add(new EventStarterKitItem(item.material(), item.amount()));
        }
        EventCore.giveStarterKit(player, items, false);
    }

    /**
     * Register the RisingLava hooks:
     * <ul>
     *   <li>start handler — world preparation runs before the countdown,</li>
     *   <li>countdown ready check — freezes the countdown at 3 until Chunky is
     *       done and the main location queue is full,</li>
     *   <li>started handler — teleports registered players at 0 (async) and
     *       starts the game session,</li>
     *   <li>reset handler — aborts a running session on registration reset.</li>
     * </ul>
     */
    private void registerEventHooks() {
        EventCore.setStartHandler(EventMinigame.RISINGLAVA, this::prepareRisingLavaWorld);
        EventCore.setCountdownReadyCheck(EventMinigame.RISINGLAVA, this::isArenaReady);
        EventCore.setStartedHandler(EventMinigame.RISINGLAVA, this::onEventStarted);
        EventCore.setResetHandler(EventMinigame.RISINGLAVA, this::onRegistrationReset);
        EventCore.setMinimumPlayers(EventMinigame.RISINGLAVA, settings.getMinimumPlayers());
    }

    /** Ready to leave the freeze at 3: Chunky done and main queue full. */
    private boolean isArenaReady() {
        if (EventCore.isChunkGenerationRunning(settings.getWorldName())) {
            return false;
        }
        return EventCore.getLocationQueueSize(getQueueKey()) >= locationQueueTargetSize;
    }

    /** Countdown reached 0: create the session and teleport registered players in. */
    private void onEventStarted() {
        World world = EventCore.getLoadedWorld(settings.getWorldName());
        if (world == null) {
            getLogger().warning("RisingLava world '" + settings.getWorldName()
                    + "' is not loaded — cannot start the session.");
            return;
        }
        List<Player> players = new ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (EventCore.isPlayerRegistered(player)) {
                players.add(player);
            }
        }
        this.session = new RisingLavaSession(this, settings, arenaService, world,
                arenaCenterX, arenaCenterZ);
        this.session.start(players);
    }

    /** Registration reset: abort any running session and clean up. */
    private void onRegistrationReset() {
        if (session != null) {
            session.abort();
            session = null;
        }
    }

    /**
     * Start preparation: recreate the world fresh, pick a random arena center,
     * apply arena world settings + initial border, start Chunky pre-generation
     * (square, radius from config, default Chunky pattern {@code region}) and
     * start the location queue. Chunk generation runs in the background — the
     * countdown starts right after it is started. Failing to start Chunky
     * aborts the start.
     */
    private CompletableFuture<Void> prepareRisingLavaWorld() {
        final RisingLavaSettings currentSettings = settings;
        final String worldName = currentSettings.getWorldName();
        return EventCore.deleteWorld(worldName).thenCompose(deleted -> {
            if (!deleted) {
                return CompletableFuture.<Void>failedFuture(new IllegalStateException(
                        "Could not delete existing world '" + worldName + "'"));
            }
            return EventCore.createWorld(worldName, WorldKind.NORMAL).thenApply(created -> null);
        }).thenCompose(ignored -> {
            World world = EventCore.getLoadedWorld(worldName);
            if (world == null) {
                return CompletableFuture.<Void>failedFuture(new IllegalStateException(
                        "World '" + worldName + "' is not loaded after creation"));
            }
            ThreadLocalRandom random = ThreadLocalRandom.current();
            this.arenaCenterX = random.nextInt(currentSettings.getCenterMin(),
                    currentSettings.getCenterMax() + 1);
            this.arenaCenterZ = random.nextInt(currentSettings.getCenterMin(),
                    currentSettings.getCenterMax() + 1);
            arenaService.configureArenaWorld(world, arenaCenterX, arenaCenterZ);
            boolean chunkGenerationStarted = EventCore.startChunkGeneration(
                    worldName, ARENA_SHAPE, arenaCenterX, arenaCenterZ,
                    currentSettings.getArenaRadius(), currentSettings.getArenaRadius(), ARENA_PATTERN);
            if (!chunkGenerationStarted) {
                return CompletableFuture.<Void>failedFuture(new IllegalStateException(
                        "Could not start Chunky chunk generation for '" + worldName + "'"));
            }
            int onlineRegisteredPlayers = EventCore.getOnlineRegisteredPlayerCount();
            this.locationQueueTargetSize = onlineRegisteredPlayers;
            EventCore.startLocationQueue(getQueueKey(), worldName,
                    arenaCenterX, arenaCenterZ,
                    currentSettings.getArenaRadius(), currentSettings.getArenaRadius(),
                    onlineRegisteredPlayers, TEAM_COUNT, onlineRegisteredPlayers,
                    LOCATION_RESERVE_SIZE);
            messages.broadcast("world.created");
            return CompletableFuture.<Void>completedFuture(null);
        });
    }

    public static RisingLavaPlugin getInstance() {
        return instance;
    }

    /** Queue key used for the RisingLava location queue. */
    public String getQueueKey() {
        return EventMinigame.RISINGLAVA.getCommandName();
    }

    public MessageFile getMessages() {
        return messages;
    }

    public FileConfiguration getConfiguration() {
        return configuration;
    }

    public RisingLavaSettings getSettings() {
        return settings;
    }

    public RisingLavaArenaService getArenaService() {
        return arenaService;
    }

    public RisingLavaSession getSession() {
        return session;
    }

    /** World used for the rising lava game (config key {@code world.name}). */
    public String getRisingWorldName() {
        return settings.getWorldName();
    }

    /** Random arena center X chosen at start. */
    public int getArenaCenterX() {
        return arenaCenterX;
    }

    /** Random arena center Z chosen at start. */
    public int getArenaCenterZ() {
        return arenaCenterZ;
    }

    /** Arena radius around the center (blocks). */
    public double getArenaRadius() {
        return settings.getArenaRadius();
    }
}
