package com.github.vanes430.eventcore;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.thenextlvl.worlds.api.WorldsProvider;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import com.github.vanes430.eventcore.ui.BossBarManager;
import com.github.vanes430.eventcore.world.ChunkGenerationService;
import com.github.vanes430.eventcore.command.CommandArguments;
import com.github.vanes430.eventcore.command.CommandManager;
import com.github.vanes430.eventcore.config.ConfigService;
import com.github.vanes430.eventcore.world.EssentialsSpawnService;
import com.github.vanes430.eventcore.command.EventCommandContext;
import com.github.vanes430.eventcore.listener.EventCorePlayerListener;
import com.github.vanes430.eventcore.combat.EventDeathReviveService;
import com.github.vanes430.eventcore.effects.EventEffectsService;
import com.github.vanes430.eventcore.effects.EventFireworkService;
import com.github.vanes430.eventcore.command.EventHelpCommandService;
import com.github.vanes430.eventcore.registration.EventMinigame;
import com.github.vanes430.eventcore.command.EventSubcommand;
import com.github.vanes430.eventcore.placeholder.InternalPlaceholderService;
import com.github.vanes430.eventcore.world.LocationQueueService;
import com.github.vanes430.eventcore.config.MessageFile;
import com.github.vanes430.eventcore.config.MessageManager;
import com.github.vanes430.eventcore.util.MiniMessageService;
import com.github.vanes430.eventcore.placeholder.PlaceholderService;
import com.github.vanes430.eventcore.registration.RegistrationManager;
import com.github.vanes430.eventcore.ui.ScoreboardManager;
import com.github.vanes430.eventcore.listener.SpawnCheckListener;
import com.github.vanes430.eventcore.util.TimeService;
import com.github.vanes430.eventcore.ui.TitleManager;
import com.github.vanes430.eventcore.winner.WinnerDisplayService;
import com.github.vanes430.eventcore.winner.WinnerService;
import com.github.vanes430.eventcore.world.WorldEditManager;
import com.github.vanes430.eventcore.world.WorldManager;

/**
 * Bootstrap for the eventcore suite — the "brain" plugin.
 * <p>
 * Wires the dedicated services (MiniMessage, config, messages, time,
 * standalone placeholders, worlds, world editing, boss bars, scoreboard,
 * PlaceholderAPI) and resolves the Worlds provider. Game plugins never touch
 * Adventure/Bukkit/Worlds/FAWE APIs directly; they call the static
 * {@link EventCore} facade.
 */
public final class EventCorePlugin extends JavaPlugin {

    private static EventCorePlugin instance;

    private MiniMessageService miniMessageService;
    private ConfigService configService;
    private TimeService timeService;
    private InternalPlaceholderService internalPlaceholderService;
    private MessageManager messageManager;
    private WorldManager worldManager;
    private WorldEditManager worldEditManager;
    private BossBarManager bossBarManager;
    private PlaceholderService placeholderService;
    private ScoreboardManager scoreboardManager;
    private TitleManager titleManager;
    private CommandManager commandManager;
    private RegistrationManager registrationManager;
    private ChunkGenerationService chunkGenerationService;
    private LocationQueueService locationQueueService;
    private WinnerService winnerService;
    private WinnerDisplayService winnerDisplayService;
    private EssentialsSpawnService essentialsSpawnService;
    private EventEffectsService eventEffectsService;
    private EventFireworkService eventFireworkService;
    private EventDeathReviveService eventDeathReviveService;
    private MessageFile messages;
    private final Map<String, EventSubcommand> eventSubcommands = new ConcurrentHashMap<>();

    @Override
    public void onEnable() {
        instance = this;

        this.miniMessageService = new MiniMessageService();
        this.configService = new ConfigService();

        // eventcore's own config.yml (plugins/EventCore/config.yml).
        this.configService.savePluginResource(this, "config.yml", false);
        FileConfiguration eventCoreConfig = this.configService.getPluginConfig(this);
        this.timeService = new TimeService(
                requireConfig(eventCoreConfig, "time.zone"),
                requireConfig(eventCoreConfig, "time.format"),
                requireConfig(eventCoreConfig, "time.locale"));
        this.internalPlaceholderService = new InternalPlaceholderService(timeService);

        this.messageManager = new MessageManager(this, internalPlaceholderService);

        // Worlds plugin registers its provider in the Bukkit ServicesManager.
        // plugin.yml has `depend: [Worlds]`, so it is already loaded here.
        this.essentialsSpawnService = new EssentialsSpawnService(this);
        this.worldManager = new WorldManager(resolveWorldsProvider(), essentialsSpawnService);
        this.worldEditManager = new WorldEditManager();
        this.bossBarManager = new BossBarManager(this, messageManager);
        this.placeholderService = new PlaceholderService();
        this.scoreboardManager = new ScoreboardManager(
                this, messageManager, miniMessageService, placeholderService, internalPlaceholderService);
        this.titleManager = new TitleManager(
                messageManager, miniMessageService, placeholderService, internalPlaceholderService);
        this.eventEffectsService = new EventEffectsService(this);
        this.eventFireworkService = new EventFireworkService(this);
        this.eventDeathReviveService = new EventDeathReviveService(eventEffectsService);
        this.commandManager = new CommandManager(this, messageManager);
        this.registrationManager = new RegistrationManager(this);
        this.internalPlaceholderService.setRegistrationManager(registrationManager);
        this.chunkGenerationService = new ChunkGenerationService(this);
        this.locationQueueService = new LocationQueueService(this);
        this.winnerService = new WinnerService(this);
        this.winnerDisplayService = new WinnerDisplayService(this, winnerService);
        getServer().getPluginManager().registerEvents(
                new EventCorePlayerListener(registrationManager), this);
        getServer().getPluginManager().registerEvents(
                new SpawnCheckListener(
                        this,
                        essentialsSpawnService,
                        eventCoreConfig.getBoolean("spawn-check.enabled", true),
                        eventCoreConfig.getString("spawn-check.world", ""),
                        eventCoreConfig.getInt("spawn-check.delay-ticks", 20)),
                this);
        registerRegistrationCommands();

        // Per-plugin message file (plugins/EventCore/messages.yml).
        this.messages = messageManager.getMessages(this);
        if (!worldManager.hasWorldsProvider()) {
            this.messages.logWarning("worlds-provider-missing");
        }
        installWorldPresetDatapack();
        this.messages.logInfo("enabled");
    }

    /**
     * Sync the bundled {@code eventcore_flat_forest} world-preset datapack into
     * the main world's {@code datapacks/} folder (missing or changed files are
     * copied). Worldgen only loads datapacks at server startup, so a fresh
     * install/update takes effect after the next restart.
     */
    private void installWorldPresetDatapack() {
        Path datapackDirectory = Bukkit.getWorlds().get(0).getWorldFolder().toPath()
                .resolve("datapacks").resolve("eventcore_flat_forest");
        String[] files = {
                "pack.mcmeta",
                "data/eventcore/worldgen/world_preset/flat_forest.json",
                "data/eventcore/worldgen/noise_settings/flat_forest.json",
                "data/minecraft/tags/worldgen/biome/has_structure/village_plains.json"
        };
        try {
            boolean changed = false;
            for (String file : files) {
                String resourcePath = "datapacks/eventcore_flat_forest/" + file;
                byte[] bundledBytes;
                try (InputStream input = getResource(resourcePath)) {
                    if (input == null) {
                        throw new IllegalStateException("Missing bundled resource " + resourcePath);
                    }
                    bundledBytes = input.readAllBytes();
                }
                Path target = datapackDirectory.resolve(file);
                if (Files.exists(target) && java.util.Arrays.equals(Files.readAllBytes(target), bundledBytes)) {
                    continue;
                }
                Files.createDirectories(target.getParent());
                Files.write(target, bundledBytes);
                changed = true;
            }
            if (changed) {
                this.messages.logInfo("world-preset-installed");
            }
        } catch (IOException exception) {
            getLogger().warning("Failed to install world preset datapack: " + exception.getMessage());
            this.messages.logWarning("world-preset-install-failed");
        }
    }

    @Override
    public void onDisable() {
        if (this.messages != null) {
            this.messages.logInfo("disabled");
        }
        if (this.registrationManager != null) {
            this.registrationManager.shutdown();
        }
        if (this.locationQueueService != null) {
            this.locationQueueService.stopAll();
        }
        if (this.scoreboardManager != null) {
            this.scoreboardManager.shutdown();
        }
        this.eventSubcommands.clear();
        instance = null;
        this.miniMessageService = null;
        this.configService = null;
        this.timeService = null;
        this.internalPlaceholderService = null;
        this.messageManager = null;
        this.worldManager = null;
        this.worldEditManager = null;
        this.bossBarManager = null;
        this.placeholderService = null;
        this.scoreboardManager = null;
        this.titleManager = null;
        this.commandManager = null;
        this.registrationManager = null;
        this.chunkGenerationService = null;
        this.locationQueueService = null;
        this.winnerService = null;
        this.winnerDisplayService = null;
        this.essentialsSpawnService = null;
        this.eventEffectsService = null;
        this.eventFireworkService = null;
        this.eventDeathReviveService = null;
        this.messages = null;
    }

    private static String requireConfig(final FileConfiguration configuration, final String path) {
        String value = configuration.getString(path);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing config value '" + path + "' in EventCore config.yml");
        }
        return value;
    }

    /** Register /admineventcore (openpendaftaran, closependaftaran, start, resetpendaftaran) and /event daftar. */
    private void registerRegistrationCommands() {
        Map<String, EventSubcommand> adminSubcommands = new LinkedHashMap<>();
        adminSubcommands.put("openpendaftaran", EventSubcommand.of(
                null,
                (context, arguments) -> {
                    String minigameInput = arguments.getString(0);
                    if (minigameInput == null) {
                        context.sendMessage("command.usage", "usage",
                                "/admineventcore openpendaftaran <minigame>");
                        return;
                    }
                    EventMinigame minigame = EventMinigame.fromCommandName(minigameInput);
                    if (minigame == null) {
                        context.sendMessage("registration.unknown-minigame", "input", minigameInput);
                        return;
                    }
                    if (!registrationManager.isMinigameInstalled(minigame)) {
                        context.sendMessage("registration.minigame-missing", "event", minigame.getDisplayName());
                        return;
                    }
                    String openError = registrationManager.validateOpen(minigame);
                    if (openError != null) {
                        String safeError = EventCore.escapeMiniMessage(openError);
                        context.getSender().sendMessage(
                                EventCore.parseMiniMessage("<red>" + safeError + "</red>"));
                        return;
                    }
                    if (!registrationManager.openRegistration(minigame)) {
                        context.sendMessage("registration.already-open");
                        return;
                    }
                    context.sendMessage("registration.open-success");
                    if (minigame == EventMinigame.PVPBATTLEGROUND) {
                        context.sendMessage("registration.open-success-pvp");
                    }
                },
                (context, args) -> {
                    if (args.length > 1) {
                        return List.of();
                    }
                    String prefix = args.length == 1 ? args[0].toLowerCase(Locale.ROOT) : "";
                    List<String> suggestions = new ArrayList<>();
                    for (EventMinigame minigame : EventMinigame.values()) {
                        if (registrationManager.isMinigameInstalled(minigame)
                                && minigame.getCommandName().startsWith(prefix)) {
                            suggestions.add(minigame.getCommandName());
                        }
                    }
                    return suggestions;
                }));
        adminSubcommands.put("closependaftaran", EventSubcommand.of((context, arguments) -> {
            if (!registrationManager.closeRegistration()) {
                context.sendMessage("registration.not-open");
                return;
            }
            context.sendMessage("registration.close-success");
        }));
        adminSubcommands.put("start", EventSubcommand.of((context, arguments) -> {
            RegistrationManager.StartResult result = registrationManager.startEvent();
            switch (result) {
                case STARTED -> context.sendMessage("registration.start.success");
                case ALREADY_STARTING -> context.sendMessage("registration.start.already-counting");
                case REGISTRATION_OPEN -> context.sendMessage("registration.start.registration-open");
                case NO_EVENT -> context.sendMessage("registration.start.no-event");
                case NO_PLAYERS -> context.sendMessage("registration.start.no-players");
                case NOT_ENOUGH_PLAYERS -> context.sendMessage("registration.start.min-players",
                        "min", String.valueOf(registrationManager.getMinimumPlayers(
                                registrationManager.getActiveMinigame())));
            }
        }));
        adminSubcommands.put("resetpendaftaran", EventSubcommand.of((context, arguments) -> {
            registrationManager.resetRegistration();
            context.sendMessage("registration.reset-success");
        }));
        adminSubcommands.put("winners", EventSubcommand.of(
                null,
                winnerDisplayService::sendWinnerList,
                winnerDisplayService::suggestWinnerMinigames));
        EventCore.registerCommand(this, "admineventcore", "EventCore admin command",
                List.of(), "eventcore.admin", adminSubcommands);

        eventSubcommands.put("daftar", EventSubcommand.of((context, arguments) -> {
            if (!context.requirePlayer()) {
                return;
            }
            RegistrationManager.RegisterResult result =
                    registrationManager.registerPlayer(context.getPlayer());
            switch (result) {
                case SUCCESS -> context.sendMessage("registration.daftar-success");
                case NOT_OPEN -> context.sendMessage("registration.not-open");
                case ALREADY_REGISTERED -> context.sendMessage("registration.already-registered");
            }
        }));
        EventHelpCommandService helpCommandService = new EventHelpCommandService(this);
        eventSubcommands.put("help", EventSubcommand.of(helpCommandService::execute));
        EventCore.registerCommand(this, "event", "EventCore player command",
                List.of(), null, eventSubcommands);
    }

    /** Register an extra subcommand under {@code /event} (e.g. {@code team}). */
    public void registerEventSubcommand(final String name, final EventSubcommand subcommand) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("subcommand name must not be blank");
        }
        if (subcommand == null) {
            throw new IllegalArgumentException("subcommand must not be null");
        }
        eventSubcommands.put(name.toLowerCase(Locale.ROOT), subcommand);
    }

    private WorldsProvider resolveWorldsProvider() {
        RegisteredServiceProvider<WorldsProvider> registration =
                getServer().getServicesManager().getRegistration(WorldsProvider.class);
        return registration == null ? null : registration.getProvider();
    }

    /** @return the enabled EventCore instance, or null if not loaded. */
    public static EventCorePlugin getInstance() {
        return instance;
    }

    public MiniMessageService getMiniMessageService() {
        return miniMessageService;
    }

    public ConfigService getConfigService() {
        return configService;
    }

    public TimeService getTimeService() {
        return timeService;
    }

    public InternalPlaceholderService getInternalPlaceholderService() {
        return internalPlaceholderService;
    }

    public MessageManager getMessageManager() {
        return messageManager;
    }

    public WorldManager getWorldManager() {
        return worldManager;
    }

    public WorldEditManager getWorldEditManager() {
        return worldEditManager;
    }

    public BossBarManager getBossBarManager() {
        return bossBarManager;
    }

    public PlaceholderService getPlaceholderService() {
        return placeholderService;
    }

    public ScoreboardManager getScoreboardManager() {
        return scoreboardManager;
    }

    public TitleManager getTitleManager() {
        return titleManager;
    }

    public CommandManager getCommandManager() {
        return commandManager;
    }

    public RegistrationManager getRegistrationManager() {
        return registrationManager;
    }

    public ChunkGenerationService getChunkGenerationService() {
        return chunkGenerationService;
    }

    public LocationQueueService getLocationQueueService() {
        return locationQueueService;
    }

    public WinnerService getWinnerService() {
        return winnerService;
    }

    public EssentialsSpawnService getEssentialsSpawnService() {
        return essentialsSpawnService;
    }

    public EventEffectsService getEventEffectsService() {
        return eventEffectsService;
    }

    public EventFireworkService getEventFireworkService() {
        return eventFireworkService;
    }

    public EventDeathReviveService getEventDeathReviveService() {
        return eventDeathReviveService;
    }
}
