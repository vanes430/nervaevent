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
import com.github.vanes430.eventcore.winner.WinnerRecord;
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
                (context, arguments) -> sendWinnerList(context, arguments),
                this::suggestWinnerMinigames));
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

    /** Batas jumlah pertandingan terbaru yang ditampilkan oleh /admineventcore winners. */
    private static final int WINNERS_RECENT_MATCH_LIMIT = 10;

    /** Tampilkan pemenang untuk satu minigame, dikelompokkan per pertandingan (maksimal 10 pertandingan terbaru). */
    private void sendWinnerList(final EventCommandContext context,
                                final CommandArguments arguments) {
        String[] args = arguments.getRawArguments();
        if (args.length != 1 || args[0].isBlank()) {
            context.sendMessage("winners.usage");
            return;
        }

        EventMinigame minigame = EventMinigame.fromCommandName(args[0]);
        if (minigame == null) {
            context.sendMessage("winners.unknown-minigame", "input", args[0]);
            return;
        }
        String minigameFilter = minigame.getCommandName();

        List<WinnerRecord> winners = new ArrayList<>();
        for (WinnerRecord winner : winnerService.getWinners()) {
            if (winner.minigame().equalsIgnoreCase(minigameFilter)) {
                winners.add(winner);
            }
        }
        if (winners.isEmpty()) {
            context.sendMessage("winners.no-match");
            return;
        }

        Map<String, List<WinnerRecord>> matchGroups = new LinkedHashMap<>();
        for (WinnerRecord winner : winners) {
            String groupKey = winner.matchId() + "\u0000"
                    + winner.minigame().toLowerCase(Locale.ROOT) + "\u0000" + winner.mode();
            matchGroups.computeIfAbsent(groupKey, ignored -> new ArrayList<>()).add(winner);
        }
        List<List<WinnerRecord>> allMatches = new ArrayList<>(matchGroups.values());
        int totalMatches = allMatches.size();
        int shownMatches = Math.min(totalMatches, WINNERS_RECENT_MATCH_LIMIT);
        int skippedMatches = totalMatches - shownMatches;
        List<List<WinnerRecord>> recentMatches = allMatches.subList(skippedMatches, totalMatches);

        context.sendMessage("winners.header", "count", String.valueOf(winners.size()));
        if (skippedMatches > 0) {
            Map<String, String> limitPlaceholders = new LinkedHashMap<>();
            limitPlaceholders.put("shown", String.valueOf(shownMatches));
            limitPlaceholders.put("total", String.valueOf(totalMatches));
            limitPlaceholders.put("skipped", String.valueOf(skippedMatches));
            sendWinnerMessage(context.getSender(), "winners.limited", limitPlaceholders);
        }
        for (List<WinnerRecord> match : recentMatches) {
            sendMatchHeader(context.getSender(), match.get(0));
            for (WinnerRecord winner : match) {
                sendWinnerEntry(context.getSender(), winner);
            }
        }
        context.sendMessage("winners.footer");
    }

    /** Suggest only the required minigame argument; no suggestions after it. */
    private List<String> suggestWinnerMinigames(final EventCommandContext context,
                                                final String[] args) {
        if (args.length > 1) {
            return List.of();
        }

        String prefix = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        List<String> suggestions = new ArrayList<>();
        for (EventMinigame minigame : EventMinigame.values()) {
            if (minigame.getCommandName().startsWith(prefix)) {
                suggestions.add(minigame.getCommandName());
            }
        }
        return suggestions;
    }

    /** Kirim header pertandingan: minigame, mode, matchId, dan timestamp. */
    private void sendMatchHeader(final CommandSender sender, final WinnerRecord winner) {
        Map<String, String> placeholders = new LinkedHashMap<>();
        placeholders.put("minigame", minigameDisplayName(winner.minigame()));
        placeholders.put("mode", winner.mode().toUpperCase(Locale.ROOT));
        placeholders.put("match", winner.matchId());
        placeholders.put("timestamp", winner.timestamp());
        sendWinnerMessage(sender, "winners.match-header", placeholders);
    }

    /** Kirim satu baris pemenang, termasuk nama tim untuk mode team. */
    private void sendWinnerEntry(final CommandSender sender, final WinnerRecord winner) {
        Map<String, String> placeholders = new LinkedHashMap<>();
        placeholders.put("player", winner.playerName());
        placeholders.put("minigame", minigameDisplayName(winner.minigame()));
        placeholders.put("placement", winner.placement());
        placeholders.put("timestamp", winner.timestamp());
        placeholders.put("team", winner.teamName());
        String messageKey = "team".equals(winner.mode())
                ? "winners.team-entry" : "winners.entry";
        sendWinnerMessage(sender, messageKey, placeholders);
    }

    private String minigameDisplayName(final String minigame) {
        EventMinigame eventMinigame = EventMinigame.fromCommandName(minigame);
        return eventMinigame == null ? minigame : eventMinigame.getDisplayName();
    }

    /** Kirim pesan dengan placeholder yang sama untuk pemain dan console. */
    private void sendWinnerMessage(final CommandSender sender,
                                   final String key,
                                   final Map<String, String> placeholders) {
        if (sender instanceof Player player) {
            messages.sendMessage(player, key, placeholders);
            return;
        }
        TagResolver[] resolvers = placeholders.entrySet().stream()
                .map(entry -> Placeholder.unparsed(entry.getKey(), entry.getValue()))
                .toArray(TagResolver[]::new);
        sender.sendMessage(EventCore.parseMiniMessage(messages.getRawMessage(key), resolvers));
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
