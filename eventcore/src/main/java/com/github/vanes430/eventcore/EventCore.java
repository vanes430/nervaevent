package com.github.vanes430.eventcore;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.thenextlvl.worlds.api.WorldsProvider;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import com.github.vanes430.eventcore.ui.BossBarColor;
import com.github.vanes430.eventcore.ui.BossBarManager;
import com.github.vanes430.eventcore.world.ChunkGenerationService;
import com.github.vanes430.eventcore.command.CommandArguments;
import com.github.vanes430.eventcore.command.CommandManager;
import com.github.vanes430.eventcore.config.ConfigService;
import com.github.vanes430.eventcore.ui.EventBossBar;
import com.github.vanes430.eventcore.world.EventChunkGenerationListener;
import com.github.vanes430.eventcore.command.EventCommandContext;
import com.github.vanes430.eventcore.command.EventCommandExecutor;
import com.github.vanes430.eventcore.command.EventCommandSuggestionProvider;
import com.github.vanes430.eventcore.registration.EventCountdownReadyCheck;
import com.github.vanes430.eventcore.combat.EventDeathReviveService;
import com.github.vanes430.eventcore.effects.EventEffectsService;
import com.github.vanes430.eventcore.effects.EventFireworkService;
import com.github.vanes430.eventcore.combat.EventInvulnerabilityTracker;
import com.github.vanes430.eventcore.registration.EventMinigame;
import com.github.vanes430.eventcore.placeholder.EventPlaceholderExpansion;
import com.github.vanes430.eventcore.registration.EventResetHandler;
import com.github.vanes430.eventcore.registration.EventStartHandler;
import com.github.vanes430.eventcore.registration.EventStartedHandler;
import com.github.vanes430.eventcore.combat.EventStarterKitItem;
import com.github.vanes430.eventcore.command.EventSubcommand;
import com.github.vanes430.eventcore.ui.EventTabBossBar;
import com.github.vanes430.eventcore.placeholder.InternalPlaceholderService;
import com.github.vanes430.eventcore.world.LocationQueueService;
import com.github.vanes430.eventcore.config.MessageFile;
import com.github.vanes430.eventcore.config.MessageManager;
import com.github.vanes430.eventcore.util.MiniMessageService;
import com.github.vanes430.eventcore.placeholder.PlaceholderService;
import com.github.vanes430.eventcore.registration.RegistrationManager;
import com.github.vanes430.eventcore.ui.ScoreboardManager;
import com.github.vanes430.eventcore.util.TimeService;
import com.github.vanes430.eventcore.ui.TitleManager;
import com.github.vanes430.eventcore.winner.WinnerRecord;
import com.github.vanes430.eventcore.winner.WinnerService;
import com.github.vanes430.eventcore.world.WorldEditManager;
import com.github.vanes430.eventcore.world.WorldKind;
import com.github.vanes430.eventcore.world.WorldManager;

/**
 * Static facade every game plugin uses to talk to the server — the ONLY
 * supported API surface for the other plugins.
 * <p>
 * This class is deliberately a thin facade for the dedicated services inside
 * eventcore, with a few stateless formatting and compatibility helpers:
 * <ul>
 *   <li>{@link MiniMessageService} — MiniMessage parsing</li>
 *   <li>{@link ConfigService} — Paper's SnakeYAML-backed config loader</li>
 *   <li>{@link MessageManager} / {@link MessageFile} — per-plugin messages.yml</li>
 *   <li>{@link WorldManager} — Worlds plugin (create/unload/delete worlds)</li>
 *   <li>{@link WorldEditManager} — FastAsyncWorldEdit (fillRegion / //set)</li>
 *   <li>{@link BossBarManager} — boss bars for all online players</li>
 *   <li>{@link PlaceholderService} — PlaceholderAPI replacement + expansions</li>
 *   <li>{@link ScoreboardManager} — sidebar scoreboard per player</li>
 *   <li>{@link TitleManager} — title + subtitle per player</li>
 *   <li>{@link TimeService} — current time (zone/format/locale from config.yml)</li>
 *   <li>{@link InternalPlaceholderService} — standalone placeholders</li>
 *   <li>{@link CommandManager} — Paper Brigadier commands + tab completion</li>
 *   <li>{@link RegistrationManager} — event registration state + announcements</li>
 *   <li>{@link ChunkGenerationService} — Chunky chunk pre-generation + progress</li>
 *   <li>{@link LocationQueueService} — ready-to-use random location queue</li>
 *   <li>{@link WinnerService} — pencatatan pemenang event (winners.yml)</li>
 *   <li>{@link EventEffectsService} — sounds, countdown ticks, and kill effects</li>
 *   <li>{@link EventFireworkService} — randomized firework celebrations</li>
 *   <li>{@link EventDeathReviveService} — cancelled-death reset and spectator revive</li>
 *   <li>{@link EventInvulnerabilityTracker} — per-session temporary invulnerability</li>
 * </ul>
 * <p>
 * All public names are written out in full — no abbreviations.
 */
public final class EventCore {

    private static final DateTimeFormatter MATCH_ID_TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final String MATCH_ID_SUFFIX_CHARACTERS =
            "abcdefghijklmnopqrstuvwxyz0123456789";
    private static final int MATCH_ID_SUFFIX_LENGTH = 4;

    /** Default spectator-revive countdown duration in seconds. */
    public static final int DEFAULT_REVIVE_COUNTDOWN_SECONDS =
            EventDeathReviveService.DEFAULT_REVIVE_COUNTDOWN_SECONDS;

    private EventCore() {
    }

    private static EventCorePlugin getPlugin() {
        EventCorePlugin plugin = EventCorePlugin.getInstance();
        if (plugin == null) {
            throw new IllegalStateException("EventCore is not enabled");
        }
        return plugin;
    }

    /**
     * Raw EventCore plugin instance (data folder, scheduler, etc.).
     *
     * @return the enabled {@link EventCorePlugin} instance
     */
    public static EventCorePlugin getEventCorePlugin() {
        return getPlugin();
    }

    // ------------------------------------------------------------------
    // MiniMessage
    // ------------------------------------------------------------------

    /**
     * Shared MiniMessage instance (for placeholders / custom tags).
     *
     * @return the shared {@link MiniMessage} instance
     */
    public static MiniMessage getMiniMessage() {
        return getPlugin().getMiniMessageService().getMiniMessage();
    }

    /**
     * Parse a MiniMessage string into a Component.
     *
     * @param miniMessage MiniMessage markup to parse
     * @return the parsed component
     */
    public static Component parseMiniMessage(final String miniMessage) {
        return getPlugin().getMiniMessageService().parse(miniMessage);
    }

    /**
     * Parse with one unparsed string placeholder: {@code <key>}.
     *
     * @param miniMessage MiniMessage markup to parse
     * @param key         placeholder tag name without angle brackets
     * @param value       unparsed replacement value for the placeholder
     * @return the parsed component
     */
    public static Component parseMiniMessage(final String miniMessage,
                                             final String key, final String value) {
        return getPlugin().getMiniMessageService().parse(miniMessage, key, value);
    }

    /**
     * Parse with arbitrary tag resolvers.
     *
     * @param miniMessage MiniMessage markup to parse
     * @param resolvers   additional tag resolvers applied during parsing
     * @return the parsed component
     */
    public static Component parseMiniMessage(final String miniMessage,
                                             final TagResolver... resolvers) {
        return getPlugin().getMiniMessageService().parse(miniMessage, resolvers);
    }

    // ------------------------------------------------------------------
    // Shared formatting and compatibility helpers
    // ------------------------------------------------------------------

    /**
     * Escape literal text for safe insertion into a MiniMessage string.
     *
     * <p>Backslashes, opening angle brackets, and closing angle brackets are
     * escaped so user-provided values cannot be interpreted as markup. A
     * {@code null} value is treated as an empty string.</p>
     *
     * @param value literal text to escape; may be {@code null}
     * @return escaped text, or an empty string for {@code null}
     */
    public static String escapeMiniMessage(final String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\", "\\\\")
                .replace("<", "\\<")
                .replace(">", "\\>");
    }

    /**
     * Format a duration as {@code MM:SS}, with negative values clamped to zero.
     * Minutes are not converted into hours, so values over one hour remain
     * available as a total minute count.
     *
     * @param totalSeconds duration in seconds; may be negative
     * @return a zero-padded minutes-and-seconds string
     */
    public static String formatTime(final long totalSeconds) {
        long clampedSeconds = Math.max(0L, totalSeconds);
        long minutes = clampedSeconds / 60L;
        long seconds = clampedSeconds % 60L;
        return String.format(Locale.ROOT, "%02d:%02d", minutes, seconds);
    }

    /**
     * Check whether the TAB plugin is installed and enabled.
     *
     * @return {@code true} when TAB is enabled, otherwise {@code false}
     */
    public static boolean isTabPluginPresent() {
        return Bukkit.getPluginManager().isPluginEnabled("TAB");
    }

    /**
     * Generate a unique match identifier formatted as
     * {@code yyyyMMdd-HHmmss-XXXX}, where {@code XXXX} is a four-character
     * random lowercase alphanumeric suffix that prevents same-second
     * collisions.
     *
     * @return a new match identifier
     */
    public static String newMatchId() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        StringBuilder suffix = new StringBuilder(MATCH_ID_SUFFIX_LENGTH);
        for (int index = 0; index < MATCH_ID_SUFFIX_LENGTH; index++) {
            suffix.append(MATCH_ID_SUFFIX_CHARACTERS.charAt(
                    random.nextInt(MATCH_ID_SUFFIX_CHARACTERS.length())));
        }
        return MATCH_ID_TIMESTAMP.format(LocalDateTime.now()) + "-" + suffix;
    }

    /**
     * Clear a player's inventory and give the supplied starter-kit items.
     * <p>
     * When {@code autoEquipArmor} is {@code true}, items whose material name
     * ends with {@code _HELMET}, {@code _CHESTPLATE}, {@code _LEGGINGS}, or
     * {@code _BOOTS} are equipped into the matching armor slot when that slot
     * is currently empty; otherwise they fall back to regular inventory
     * storage via {@link PlayerInventory#addItem(ItemStack...)}.
     *
     * @param player         player receiving the starter kit; ignored when {@code null}
     * @param items          starter-kit entries to give; may be {@code null}
     * @param autoEquipArmor whether to auto-equip armor pieces into armor slots
     */
    public static void giveStarterKit(final Player player,
                                      final List<EventStarterKitItem> items,
                                      final boolean autoEquipArmor) {
        if (player == null) {
            return;
        }
        PlayerInventory inventory = player.getInventory();
        inventory.clear();
        if (items == null) {
            return;
        }
        for (EventStarterKitItem item : items) {
            if (item == null || item.material() == null || item.amount() <= 0) {
                continue;
            }
            ItemStack stack = new ItemStack(item.material(), item.amount());
            if (!autoEquipArmor || !tryEquipArmor(inventory, stack)) {
                inventory.addItem(stack);
            }
        }
    }

    private static boolean tryEquipArmor(final PlayerInventory inventory,
                                         final ItemStack stack) {
        String materialName = stack.getType().name();
        if (materialName.endsWith("_HELMET")) {
            if (isEmptySlot(inventory.getHelmet())) {
                inventory.setHelmet(stack);
                return true;
            }
        } else if (materialName.endsWith("_CHESTPLATE")) {
            if (isEmptySlot(inventory.getChestplate())) {
                inventory.setChestplate(stack);
                return true;
            }
        } else if (materialName.endsWith("_LEGGINGS")) {
            if (isEmptySlot(inventory.getLeggings())) {
                inventory.setLeggings(stack);
                return true;
            }
        } else if (materialName.endsWith("_BOOTS")) {
            if (isEmptySlot(inventory.getBoots())) {
                inventory.setBoots(stack);
                return true;
            }
        }
        return false;
    }

    private static boolean isEmptySlot(final ItemStack stack) {
        return stack == null || stack.getType().isAir();
    }

    // ------------------------------------------------------------------
    // Messages (per-plugin messages.yml, key-only)
    // ------------------------------------------------------------------

    /**
     * Load (or return cached) the per-plugin message file
     * ({@code plugins/<Plugin>/messages.yml}). The bundled default
     * {@code /messages.yml} is copied on first run.
     * <p>
     * All displayed messages are sent through the returned {@link MessageFile}
     * using keys — never raw strings in source code.
     *
     * @param plugin owner plugin whose messages.yml is loaded
     * @return the cached message file for the plugin
     */
    public static MessageFile getMessages(final JavaPlugin plugin) {
        return getPlugin().getMessageManager().getMessages(plugin);
    }

    /**
     * Load (or return cached) one named message file of a plugin, e.g. {@code command-messages.yml}.
     *
     * @param plugin   owner plugin whose message file is loaded
     * @param fileName message file name inside the plugin data folder
     * @return the cached message file for the plugin
     */
    public static MessageFile getMessages(final JavaPlugin plugin, final String fileName) {
        return getPlugin().getMessageManager().getMessages(plugin, fileName);
    }

    /**
     * Reload a previously loaded message file from disk.
     *
     * @param plugin owner plugin whose messages.yml is reloaded
     */
    public static void reloadMessages(final JavaPlugin plugin) {
        getPlugin().getMessageManager().reloadMessages(plugin);
    }

    /**
     * Reload one cached message file of a plugin from disk.
     *
     * @param plugin   owner plugin whose message file is reloaded
     * @param fileName message file name inside the plugin data folder
     */
    public static void reloadMessages(final JavaPlugin plugin, final String fileName) {
        getPlugin().getMessageManager().reloadMessages(plugin, fileName);
    }

    /**
     * Reload every cached message file of the plugin and its config.yml from disk.
     *
     * @param plugin owner plugin whose messages and config are reloaded
     */
    public static void reloadAll(final JavaPlugin plugin) {
        getPlugin().getMessageManager().reloadAll(plugin);
        reloadPluginConfig(plugin);
    }

    // ------------------------------------------------------------------
    // Config (Paper's built-in SnakeYAML-backed loader)
    // ------------------------------------------------------------------

    /**
     * The plugin's {@code config.yml} (loaded via Paper's built-in
     * SnakeYAML-backed loader). Equivalent to {@code plugin.getConfig()} but
     * routed through eventcore.
     *
     * @param plugin owner plugin whose config.yml is loaded
     * @return the plugin's loaded configuration
     */
    public static FileConfiguration getPluginConfig(final JavaPlugin plugin) {
        return getPlugin().getConfigService().getPluginConfig(plugin);
    }

    /**
     * Save the plugin's {@code config.yml}.
     *
     * @param plugin owner plugin whose config.yml is saved
     */
    public static void savePluginConfig(final JavaPlugin plugin) {
        getPlugin().getConfigService().savePluginConfig(plugin);
    }

    /**
     * Reload the plugin's {@code config.yml} from disk.
     *
     * @param plugin owner plugin whose config.yml is reloaded
     */
    public static void reloadPluginConfig(final JavaPlugin plugin) {
        getPlugin().getConfigService().reloadPluginConfig(plugin);
    }

    /**
     * Copy a bundled resource (e.g. {@code "/config.yml"}) into the plugin's data folder.
     *
     * @param plugin          owner plugin whose data folder receives the resource
     * @param resourcePath    bundled resource path inside the plugin JAR
     * @param replaceExisting whether to overwrite an existing file
     */
    public static void savePluginResource(final JavaPlugin plugin,
                                          final String resourcePath,
                                          final boolean replaceExisting) {
        getPlugin().getConfigService().savePluginResource(plugin, resourcePath, replaceExisting);
    }

    /**
     * The plugin's data folder ({@code plugins/<plugin-name>/}).
     *
     * @param plugin owner plugin whose data folder is returned
     * @return the plugin's data folder
     */
    public static File getPluginDataFolder(final JavaPlugin plugin) {
        return getPlugin().getConfigService().getPluginDataFolder(plugin);
    }

    /**
     * Lobby spawn location read from Essentials' {@code spawn.yml}
     * ({@code plugins/Essentials/spawn.yml} → {@code spawns.default}), or
     * null when the file/world is unavailable.
     *
     * @return the Essentials spawn location, or {@code null} when unavailable
     */
    public static Location getEssentialsSpawn() {
        return getPlugin().getEssentialsSpawnService().getSpawnLocation();
    }

    /**
     * Load an arbitrary YAML file (SnakeYAML-backed) from a plugin's data folder.
     *
     * @param plugin   owner plugin whose data folder contains the file
     * @param fileName YAML file name inside the plugin data folder
     * @return the loaded configuration
     */
    public static FileConfiguration loadYamlFile(final JavaPlugin plugin,
                                                 final String fileName) {
        return getPlugin().getConfigService().loadYamlFile(plugin, fileName);
    }

    /**
     * Save a {@link FileConfiguration} to a file inside a plugin's data folder.
     *
     * @param plugin        owner plugin whose data folder receives the file
     * @param fileName      YAML file name inside the plugin data folder
     * @param configuration configuration to write
     */
    public static void saveYamlFile(final JavaPlugin plugin, final String fileName,
                                    final FileConfiguration configuration) {
        getPlugin().getConfigService().saveYamlFile(plugin, fileName, configuration);
    }

    // ------------------------------------------------------------------
    // World management (Worlds plugin, 3.12.x API)
    // ------------------------------------------------------------------

    /**
     * Worlds API provider. Throws if the Worlds plugin is missing.
     *
     * @return the Worlds API provider
     */
    public static WorldsProvider getWorldsProvider() {
        return getPlugin().getWorldManager().getWorldsProvider();
    }

    /**
     * The loaded world with this name, or null if it is not loaded.
     *
     * @param worldName Bukkit world name
     * @return the loaded world, or {@code null} when not loaded
     */
    public static World getLoadedWorld(final String worldName) {
        return getPlugin().getWorldManager().getLoadedWorld(worldName);
    }

    /**
     * Set the world border of a loaded world: center at
     * ({@code centerX}, {@code centerZ}) and size {@code radius * 2.0}.
     * Does nothing when the world is not loaded.
     *
     * @param worldName world to update
     * @param centerX   border center X coordinate
     * @param centerZ   border center Z coordinate
     * @param radius    border radius in blocks (size is {@code radius * 2.0})
     */
    public static void setGlobalBorder(final String worldName, final double centerX, final double centerZ, final double radius) {
        getPlugin().getWorldManager().setGlobalBorder(worldName, centerX, centerZ, radius);
    }

    /**
     * Apply the standard arena difficulty, PvP, game-rule, and border settings.
     *
     * @param world arena world to configure
     * @param centerX border center X coordinate
     * @param centerZ border center Z coordinate
     * @param initialBorderSize initial border diameter
     * @param warningDistance border warning distance in blocks
     * @param warningTimeSeconds border warning time in seconds
     */
    public static void configureArenaWorld(final World world, final int centerX, final int centerZ,
                                           final double initialBorderSize, final int warningDistance,
                                           final int warningTimeSeconds) {
        WorldManager.configureArenaWorld(world, centerX, centerZ, initialBorderSize,
                warningDistance, warningTimeSeconds);
    }

    /**
     * Resolve the lobby location from Essentials, falling back to the first
     * loaded world's spawn when Essentials has no spawn.
     *
     * @param plugin plugin used to log the fallback warning; may be {@code null}
     * @return the resolved lobby location, or {@code null} when no world is available
     */
    public static Location getLobbyLocation(final JavaPlugin plugin) {
        return WorldManager.getLobbyLocation(plugin);
    }

    /**
     * Create a world asynchronously, then lock it to morning and clear weather.
     * {@link WorldKind#VOID}: empty flat world (no blocks).
     * {@link WorldKind#NORMAL}: normal terrain, single biome {@code minecraft:plains}.
     *
     * @param worldName world name to create
     * @param worldKind world preset kind
     * @return a future completing with the created world
     */
    public static CompletableFuture<World> createWorld(final String worldName,
                                                       final WorldKind worldKind) {
        return getPlugin().getWorldManager().createWorld(worldName, worldKind);
    }

    /**
     * Same as {@link #createWorld(String, WorldKind)} with an explicit seed.
     *
     * @param worldName world name to create
     * @param worldKind world preset kind
     * @param seed      optional world seed, or {@code null} for a random seed
     * @return a future completing with the created world
     */
    public static CompletableFuture<World> createWorld(final String worldName,
                                                       final WorldKind worldKind,
                                                       final Long seed) {
        return getPlugin().getWorldManager().createWorld(worldName, worldKind, seed);
    }

    /**
     * Clone a template world folder and load the copy as a new world.
     *
     * <p>The template directory is copied asynchronously into the server's world
     * container under {@code targetWorldName}, skipping {@code uid.dat} and
     * {@code session.lock}; the world is then loaded on the main thread and
     * locked to morning and clear weather.</p>
     *
     * @param templateDir     existing template world directory to clone
     * @param targetWorldName name of the new world
     * @return a future completing with the loaded world, or failing with
     *         {@link IllegalArgumentException} for invalid arguments or
     *         {@link IllegalStateException} when the world is already loaded or loading fails
     */
    public static CompletableFuture<World> createWorldFromTemplate(final Path templateDir,
                                                                   final String targetWorldName) {
        return getPlugin().getWorldManager().createWorldFromTemplate(templateDir, targetWorldName);
    }

    /**
     * Unload a loaded world asynchronously (saving chunks first).
     *
     * @param worldName world name to unload
     * @return a future completing with {@code true} when the world was unloaded
     */
    public static CompletableFuture<Boolean> unloadWorld(final String worldName) {
        return getPlugin().getWorldManager().unloadWorld(worldName);
    }

    /**
     * Unload a loaded world asynchronously (saving chunks first).
     *
     * @param world world instance to unload
     * @return a future completing with {@code true} when the world was unloaded
     */
    public static CompletableFuture<Boolean> unloadWorld(final World world) {
        return getPlugin().getWorldManager().unloadWorld(world);
    }

    /**
     * Delete a loaded world from the server and disk asynchronously.
     *
     * @param worldName world name to delete
     * @return a future completing with {@code true} when the world was deleted
     */
    public static CompletableFuture<Boolean> deleteWorld(final String worldName) {
        return getPlugin().getWorldManager().deleteWorld(worldName);
    }

    /**
     * Delete a loaded world from the server and disk asynchronously.
     *
     * @param world world instance to delete
     * @return a future completing with {@code true} when the world was deleted
     */
    public static CompletableFuture<Boolean> deleteWorld(final World world) {
        return getPlugin().getWorldManager().deleteWorld(world);
    }

    // ------------------------------------------------------------------
    // World editing (FastAsyncWorldEdit, //set equivalent)
    // ------------------------------------------------------------------

    /**
     * Fill a cuboid region from corner A to corner B (both inclusive) with a
     * single block — the programmatic equivalent of WorldEdit's
     * {@code //set <block>} (the whole volume between the two coordinates is
     * replaced, not just the outer shell).
     * <p>
     * Runs asynchronously on FAWE's public pool. The returned future completes
     * with the number of changed blocks after the edit queue has been flushed.
     *
     * @param cornerA first corner of the cuboid (inclusive)
     * @param cornerB opposite corner of the cuboid (inclusive)
     * @param block   material to place throughout the region
     * @return a future completing with the number of changed blocks
     */
    public static CompletableFuture<Integer> fillRegion(final Location cornerA,
                                                        final Location cornerB,
                                                        final Material block) {
        return getPlugin().getWorldEditManager().fillRegion(cornerA, cornerB, block);
    }

    // ------------------------------------------------------------------
    // Boss bars (Bukkit BossBar, shown to every online player)
    // ------------------------------------------------------------------

    /**
     * Show a boss bar to every online player.
     * <p>
     * {@code seconds == -1}: permanent — progress stays full and the bar never
     * disappears on its own. {@code seconds >= 1}: progress decreases every
     * tick for that many seconds, then the bar empties and is hidden/removed.
     * <p>
     * The title is read from {@code plugin}'s {@code messages.yml} by key.
     *
     * @param plugin     owner plugin whose messages.yml supplies the title
     * @param messageKey message key for the boss bar title
     * @param color      boss bar color
     * @param seconds    {@code -1} for permanent, or countdown duration in seconds
     */
    public static void showBossBar(final JavaPlugin plugin, final String messageKey,
                                   final BossBarColor color, final int seconds) {
        getPlugin().getBossBarManager().showBossBar(plugin, messageKey, color, seconds);
    }

    /**
     * Show a boss bar with a countdown progress bar to a chosen set of players
     * (e.g. only registered event participants).
     * <p>
     * The title comes from {@code plugin}'s {@code messages.yml} by key; the
     * {@code <time>} placeholder is replaced with the remaining time
     * ({@code m:ss}) every second and the progress bar shrinks over
     * {@code totalSeconds}. When the countdown ends the bar stays visible at
     * 0 progress ({@code 0:00}) until {@link EventBossBar#remove()} is called.
     *
     * @param plugin       owner plugin whose messages.yml supplies the title
     * @param messageKey   message key for the boss bar title
     * @param color        boss bar color
     * @param players      players who should see the boss bar
     * @param totalSeconds countdown duration in seconds
     * @return the countdown boss bar handle
     */
    public static EventBossBar showCountdownBossBar(final JavaPlugin plugin,
                                                     final String messageKey,
                                                     final BossBarColor color,
                                                     final Collection<? extends Player> players,
                                                     final int totalSeconds) {
        return getPlugin().getBossBarManager().showCountdownBossBar(
                plugin, messageKey, color, players, totalSeconds);
    }

    /** Remove every active boss bar (hides it from all players and cancels its timer). */
    public static void removeBossBars() {
        getPlugin().getBossBarManager().removeBossBars();
    }

    // ------------------------------------------------------------------
    // PlaceholderAPI (replacement + custom expansions)
    // ------------------------------------------------------------------

    /**
     * Replace {@code %placeholder%} in text for a player.
     *
     * @param player player context for placeholder resolution
     * @param text   text containing placeholders
     * @return text with placeholders replaced
     */
    public static String setPlaceholders(final Player player, final String text) {
        return getPlugin().getPlaceholderService().setPlaceholders(player, text);
    }

    /**
     * Replace {@code %placeholder%} in text for an (offline) player.
     *
     * @param player player context for placeholder resolution
     * @param text   text containing placeholders
     * @return text with placeholders replaced
     */
    public static String setPlaceholders(final OfflinePlayer player, final String text) {
        return getPlugin().getPlaceholderService().setPlaceholders(player, text);
    }

    /**
     * Replace {@code {placeholder}} bracket placeholders for a player.
     *
     * @param player player context for placeholder resolution
     * @param text   text containing bracket placeholders
     * @return text with bracket placeholders replaced
     */
    public static String setBracketPlaceholders(final Player player, final String text) {
        return getPlugin().getPlaceholderService().setBracketPlaceholders(player, text);
    }

    /**
     * Replace {@code {placeholder}} bracket placeholders for an (offline) player.
     *
     * @param player player context for placeholder resolution
     * @param text   text containing bracket placeholders
     * @return text with bracket placeholders replaced
     */
    public static String setBracketPlaceholders(final OfflinePlayer player, final String text) {
        return getPlugin().getPlaceholderService().setBracketPlaceholders(player, text);
    }

    /**
     * Register a custom PlaceholderAPI expansion implemented through
     * {@link EventPlaceholderExpansion} (game plugins never import PAPI).
     *
     * @param plugin    owner plugin registering the expansion
     * @param expansion expansion implementation to register
     * @return true if registration succeeded
     */
    public static boolean registerPlaceholderExpansion(final JavaPlugin plugin,
                                                       final EventPlaceholderExpansion expansion) {
        return getPlugin().getPlaceholderService().registerExpansion(plugin, expansion);
    }

    // ------------------------------------------------------------------
    // Scoreboard (sidebar on the right, per player)
    // ------------------------------------------------------------------

    /**
     * Show a sidebar scoreboard to one player. Title and every line are read
     * from {@code plugin}'s {@code messages.yml} by key; EventCore's standalone
     * placeholders ({@code %eventcore_time_wib%}, {@code %eventcore_player_name%})
     * are resolved for the player, then PlaceholderAPI placeholders, then
     * MiniMessage parsed. Line index 0 is the top line; red score numbers are
     * hidden. Re-renders every second (Bukkit scheduler) so the clock keeps
     * ticking.
     *
     * @param plugin   owner plugin whose messages.yml supplies title and lines
     * @param player   player receiving the sidebar scoreboard
     * @param titleKey message key for the title
     * @param lineKeys message keys for each line, top to bottom
     */
    public static void showScoreboard(final JavaPlugin plugin, final Player player,
                                      final String titleKey, final List<String> lineKeys) {
        getPlugin().getScoreboardManager().showScoreboard(plugin, player, titleKey, lineKeys);
    }

    /**
     * Same as {@link #showScoreboard(JavaPlugin, Player, String, List)} with
     * extra MiniMessage placeholders: {@code <key>} → value (resolved for the
     * player, refreshed every second together with the clock).
     *
     * @param plugin       owner plugin whose messages.yml supplies title and lines
     * @param player       player receiving the sidebar scoreboard
     * @param titleKey     message key for the title
     * @param lineKeys     message keys for each line, top to bottom
     * @param placeholders extra MiniMessage placeholders applied to title and lines
     */
    public static void showScoreboard(final JavaPlugin plugin, final Player player,
                                      final String titleKey, final List<String> lineKeys,
                                      final Map<String, String> placeholders) {
        getPlugin().getScoreboardManager().showScoreboard(
                plugin, player, titleKey, lineKeys, placeholders);
    }

    /**
     * Replace the extra placeholders of a player's active scoreboard and
     * re-render it immediately (no-op when the player has no active
     * scoreboard).
     *
     * @param player       player whose scoreboard is updated
     * @param placeholders replacement placeholder values
     */
    public static void updateScoreboardPlaceholders(final Player player,
                                                    final Map<String, String> placeholders) {
        getPlugin().getScoreboardManager().updateScoreboardPlaceholders(player, placeholders);
    }

    /**
     * Replace the extra placeholders of a player's active scoreboard without
     * re-rendering it; the next scheduled refresh (once per second) picks the
     * new values up. No-op when the player has no active scoreboard.
     *
     * @param player       player whose scoreboard placeholders are stored
     * @param placeholders replacement placeholder values
     */
    public static void setScoreboardPlaceholders(final Player player,
                                                 final Map<String, String> placeholders) {
        getPlugin().getScoreboardManager().setScoreboardPlaceholders(player, placeholders);
    }

    /**
     * Remove the sidebar scoreboard from one player (restores the main scoreboard).
     *
     * @param player player whose sidebar scoreboard is removed
     */
    public static void removeScoreboard(final Player player) {
        getPlugin().getScoreboardManager().removeScoreboard(player);
    }

    // ------------------------------------------------------------------
    // Chunk pre-generation (Chunky plugin API)
    // ------------------------------------------------------------------

    /**
     * Start a Chunky chunk generation task.
     *
     * @param worldName world identifier (Bukkit world name)
     * @param shape     {@code circle}, {@code diamond}, {@code ellipse},
     *                  {@code hexagon}, {@code pentagon}, {@code rectangle},
     *                  {@code square}, {@code star}, {@code triangle}
     * @param centerX   center x coordinate
     * @param centerZ   center z coordinate
     * @param radiusX   primary radius (blocks, x-axis)
     * @param radiusZ   secondary radius (blocks, z-axis; used by rectangle/ellipse)
     * @param pattern   {@code concentric}, {@code loop}, {@code spiral},
     *                  {@code csv}, {@code region}, {@code world}
     * @return true when the task was created and started
     */
    public static boolean startChunkGeneration(final String worldName, final String shape,
                                               final double centerX, final double centerZ,
                                               final double radiusX, final double radiusZ,
                                               final String pattern) {
        return getPlugin().getChunkGenerationService().startChunkGeneration(
                worldName, shape, centerX, centerZ, radiusX, radiusZ, pattern);
    }

    /**
     * Cancel a running chunk generation task for a world.
     *
     * @param worldName world identifier
     * @return true when a running task was cancelled
     */
    public static boolean cancelChunkGeneration(final String worldName) {
        return getPlugin().getChunkGenerationService().cancelChunkGeneration(worldName);
    }

    /**
     * Whether a chunk generation task is running for a world.
     *
     * @param worldName world identifier
     * @return true when a chunk generation task is running
     */
    public static boolean isChunkGenerationRunning(final String worldName) {
        return getPlugin().getChunkGenerationService().isChunkGenerationRunning(worldName);
    }

    /**
     * Register a listener for chunk generation progress / completion.
     *
     * @param listener listener to register
     */
    public static void addChunkGenerationListener(final EventChunkGenerationListener listener) {
        getPlugin().getChunkGenerationService().addListener(listener);
    }

    /**
     * Remove a previously registered chunk generation listener.
     *
     * @param listener listener to remove
     */
    public static void removeChunkGenerationListener(final EventChunkGenerationListener listener) {
        getPlugin().getChunkGenerationService().removeListener(listener);
    }

    // ------------------------------------------------------------------
    // Simple random location queue (in-memory, ready-to-use locations)
    // ------------------------------------------------------------------

    /**
     * Start (or restart) a ready-to-use random location queue for a key.
     * A background task pre-generates locations inside the square area around
     * the center (radiusX/radiusZ); Y = highest block + 1 (chunk loaded async).
     * Main queue size = {@code playerCount + teamCount} (1 per player, 1 per
     * team); a poll refills when the remaining size is at or below
     * {@code queueMin}. {@code reserveSize} extra locations are kept in a
     * separate internal list (not merged with the main queue, no API).
     *
     * @param key         queue identifier
     * @param worldName   Bukkit world name
     * @param centerX     center X coordinate
     * @param centerZ     center Z coordinate
     * @param radiusX     search radius along X
     * @param radiusZ     search radius along Z
     * @param playerCount number of player locations to keep ready
     * @param teamCount   number of team locations to keep ready
     * @param queueMin    refill threshold for the main queue
     * @param reserveSize extra reserve locations kept internally
     */
    public static void startLocationQueue(final String key, final String worldName,
                                          final double centerX, final double centerZ,
                                          final double radiusX, final double radiusZ,
                                          final int playerCount, final int teamCount,
                                          final int queueMin, final int reserveSize) {
        getPlugin().getLocationQueueService().startQueue(
                key, worldName, centerX, centerZ, radiusX, radiusZ,
                playerCount, teamCount, queueMin, reserveSize);
    }

    /**
     * Pop the next ready location for a key (FIFO), or null when empty.
     * Instant — no search; triggers a background refill when size &lt;= queueMin.
     *
     * @param key queue identifier
     * @return the next queued location, or {@code null} when empty
     */
    public static Location pollNextQueuedLocation(final String key) {
        return getPlugin().getLocationQueueService().pollNextLocation(key);
    }

    /**
     * Number of ready locations currently queued for a key.
     *
     * @param key queue identifier
     * @return number of ready locations in the main queue
     */
    public static int getLocationQueueSize(final String key) {
        return getPlugin().getLocationQueueService().getQueueSize(key);
    }

    /**
     * Stop the queue for a key (cancels filling and clears ready locations).
     *
     * @param key queue identifier
     */
    public static void stopLocationQueue(final String key) {
        getPlugin().getLocationQueueService().stopQueue(key);
    }

    /**
     * Lowest block Y among the ready locations currently queued for a key
     * (main queue + internal reserve list), or null when the queue is
     * unknown/empty.
     *
     * @param key queue identifier
     * @return lowest queued Y coordinate, or {@code null} when unknown or empty
     */
    public static Integer getLowestQueuedLocationY(final String key) {
        return getPlugin().getLocationQueueService().getLowestQueuedY(key);
    }

    /**
     * Register the minigame's start hook. Invoked when
     * {@code /admineventcore start} begins the event, before the 10 second
     * countdown; the countdown starts when the returned future completes
     * (a failed future aborts the start).
     *
     * @param minigame minigame whose start handler is registered
     * @param handler  start handler implementation
     */
    public static void setStartHandler(final EventMinigame minigame, final EventStartHandler handler) {
        getPlugin().getRegistrationManager().setStartHandler(minigame, handler);
    }

    /**
     * Number of registered players who are currently online.
     *
     * @return online registered player count
     */
    public static int getOnlineRegisteredPlayerCount() {
        return getPlugin().getRegistrationManager().getOnlineRegisteredPlayerCount();
    }

    /**
     * Register the minigame's countdown ready check. Checked when the start
     * countdown is about to advance from 3 to 2: while it returns false the
     * countdown stays frozen at 3 (title is not re-shown); once it returns
     * true the countdown continues 2, 1, 0.
     *
     * @param minigame   minigame whose ready check is registered
     * @param readyCheck ready check callback
     */
    public static void setCountdownReadyCheck(final EventMinigame minigame,
                                              final EventCountdownReadyCheck readyCheck) {
        getPlugin().getRegistrationManager().setCountdownReadyCheck(minigame, readyCheck);
    }

    /**
     * Register the minigame's started hook. Invoked when the countdown reaches
     * 0 (event starts), right before the start announcement.
     *
     * @param minigame minigame whose started handler is registered
     * @param handler  started handler implementation
     */
    public static void setStartedHandler(final EventMinigame minigame,
                                         final EventStartedHandler handler) {
        getPlugin().getRegistrationManager().setStartedHandler(minigame, handler);
    }

    /**
     * Whether the player is registered to the current event.
     *
     * @param player player to check
     * @return true when the player is registered
     */
    public static boolean isPlayerRegistered(final Player player) {
        return getPlugin().getRegistrationManager().isRegistered(player);
    }

    /**
     * Register (or clear with null) the minigame's reset hook. Invoked when
     * registration is reset (full reset) — the minigame aborts any running
     * session and cleans up its world.
     *
     * @param minigame minigame whose reset handler is registered
     * @param handler  reset handler implementation
     */
    public static void setResetHandler(final EventMinigame minigame, final EventResetHandler handler) {
        getPlugin().getRegistrationManager().setResetHandler(minigame, handler);
    }

    /**
     * Register (or clear with null) the minigame's open validator. The
     * validator runs before {@code /admineventcore openpendaftaran} opens
     * registration; returning a non-blank message blocks opening and shows
     * that message to the sender.
     *
     * @param minigame  minigame whose open validator is registered
     * @param validator validator returning null/blank when opening is allowed,
     *                  or the error message when it must be blocked
     */
    public static void registerOpenValidator(final EventMinigame minigame,
                                             final Supplier<String> validator) {
        getPlugin().getRegistrationManager().setOpenValidator(minigame, validator);
    }

    /**
     * Reset registration like a freshly restarted server: cancels any running
     * countdown, invokes the active minigame's reset hook, clears the active
     * minigame and registered players, closes registration, removes the boss
     * bar and removes the scoreboard from every online player.
     */
    public static void resetRegistration() {
        getPlugin().getRegistrationManager().resetRegistration();
    }

    /**
     * Set the minimum number of online registered players required to start
     * this minigame ({@code /admineventcore start} is rejected with
     * {@code registration.start.min-players} when fewer are online).
     *
     * @param minigame       minigame whose minimum player count is set
     * @param minimumPlayers minimum online registered players required
     */
    public static void setMinimumPlayers(final EventMinigame minigame, final int minimumPlayers) {
        getPlugin().getRegistrationManager().setMinimumPlayers(minigame, minimumPlayers);
    }

    // ------------------------------------------------------------------
    // Winner tracking (winners.yml)
    // ------------------------------------------------------------------

    /**
     * Catat seorang pemain sebagai pemenang minigame dengan peringkat 1-based
     * (1 = juara pertama, 2 = runner-up, 3 = peringkat ketiga). Data langsung
     * disimpan permanen ke {@code plugins/EventCore/winners.yml}.
     *
     * @param minigame   minigame that produced the winner
     * @param playerUuid winner UUID
     * @param playerName winner name
     * @param placement  1-based placement (1 = first place)
     */
    public static void recordWinner(final EventMinigame minigame,
                                    final UUID playerUuid,
                                    final String playerName,
                                    final int placement) {
        recordWinner(minigame, playerUuid, playerName, placement,
                WinnerRecord.DEFAULT_MODE, WinnerRecord.DEFAULT_MATCH_ID,
                WinnerRecord.DEFAULT_TEAM_NAME);
    }

    /**
     * Catat pemenang lengkap dengan identitas pertandingan. Mode gameplay
     * ditentukan oleh minigame; parameter mode dipertahankan untuk backward
     * compatibility dan diabaikan. Mode solo selalu disimpan tanpa nama tim.
     *
     * @param minigame   minigame that produced the winner
     * @param playerUuid winner UUID
     * @param playerName winner name
     * @param placement  1-based placement (1 = first place)
     * @param mode       legacy mode value (ignored; mode is locked per minigame)
     * @param matchId    match identifier from {@link #newMatchId()}
     * @param teamName   team name for team modes, or empty for solo
     */
    public static void recordWinner(final EventMinigame minigame,
                                    final UUID playerUuid,
                                    final String playerName,
                                    final int placement,
                                    final String mode,
                                    final String matchId,
                                    final String teamName) {
        getPlugin().getWinnerService().recordWinner(
                minigame.getCommandName(), playerUuid, playerName,
                WinnerRecord.formatPlacement(placement), mode, matchId, teamName);
    }

    /**
     * Daftar semua pemenang event yang tercatat (salinan, urut kronologis).
     *
     * @return immutable copy of all recorded winners
     */
    public static List<WinnerRecord> getWinners() {
        return getPlugin().getWinnerService().getWinners();
    }

    // ------------------------------------------------------------------
    // Title + subtitle (vanilla timings 10/70/20 ticks)
    // ------------------------------------------------------------------

    /**
     * Show a title + subtitle to one player. Title and subtitle are read from
     * {@code plugin}'s {@code messages.yml} by key; EventCore's standalone
     * placeholders and PlaceholderAPI placeholders are resolved for the
     * player, then MiniMessage parsed. Timings: fadeIn 10, stay 70,
     * fadeOut 20 ticks.
     *
     * @param plugin      owner plugin whose messages.yml supplies the texts
     * @param player      player receiving the title
     * @param titleKey    message key for the title
     * @param subtitleKey message key for the subtitle
     */
    public static void showTitle(final JavaPlugin plugin, final Player player,
                                 final String titleKey, final String subtitleKey) {
        getPlugin().getTitleManager().showTitle(plugin, player, titleKey, subtitleKey);
    }

    /**
     * Same as {@link #showTitle} with one MiniMessage placeholder: {@code <placeholderKey>}.
     *
     * @param plugin           owner plugin whose messages.yml supplies the texts
     * @param player           player receiving the title
     * @param titleKey         message key for the title
     * @param subtitleKey      message key for the subtitle
     * @param placeholderKey   MiniMessage placeholder tag name without angle brackets
     * @param placeholderValue replacement value for the placeholder
     */
    public static void showTitle(final JavaPlugin plugin, final Player player,
                                 final String titleKey, final String subtitleKey,
                                 final String placeholderKey, final String placeholderValue) {
        getPlugin().getTitleManager().showTitle(
                plugin, player, titleKey, subtitleKey, placeholderKey, placeholderValue);
    }

    // ------------------------------------------------------------------
    // Shared effects and cancelled-death revival
    // ------------------------------------------------------------------

    /**
     * Start a randomized firework celebration around a location.
     *
     * <p>The show spawns fireworks immediately and at each requested interval,
     * then cancels its own task when the duration has elapsed. The caller may
     * cancel the returned task earlier.</p>
     *
     * @param plugin       plugin that owns the scheduled task
     * @param center       center location and world of the show
     * @param durationSeconds positive show duration in seconds
     * @param intervalTicks positive interval between spawns
     * @param countPerSpawn positive number of fireworks per spawn
     * @param radius non-negative horizontal spawn radius
     * @param minPower minimum firework power, inclusive
     * @param maxPower maximum firework power, inclusive
     * @return the scheduled task, or {@code null} for invalid arguments or a missing world
     */
    public static BukkitTask startFireworkShow(final JavaPlugin plugin, final Location center,
                                               final long durationSeconds, final long intervalTicks,
                                               final int countPerSpawn, final double radius,
                                               final int minPower, final int maxPower) {
        return getPlugin().getEventFireworkService().start(plugin, center, durationSeconds,
                intervalTicks, countPerSpawn, radius, minPower, maxPower);
    }

    /**
     * Play a sound at one player's location.
     *
     * @param player target player
     * @param sound  sound to play
     * @param volume base volume (multiplied by EventCore's 3x multiplier)
     * @param pitch  sound pitch
     */
    public static void playSound(final Player player, final Sound sound,
                                 final float volume, final float pitch) {
        getPlugin().getEventEffectsService().playSound(player, sound, volume, pitch);
    }

    /**
     * Play a sound at every supplied player's location.
     *
     * @param players target players
     * @param sound   sound to play
     * @param volume  base volume (multiplied by EventCore's 3x multiplier)
     * @param pitch   sound pitch
     */
    public static void playSound(final Collection<? extends Player> players, final Sound sound,
                                 final float volume, final float pitch) {
        getPlugin().getEventEffectsService().playSound(players, sound, volume, pitch);
    }

    /**
     * Broadcast a kill-feed message from EventCore's messages.yml to online players.
     * A killer selects the player message; otherwise {@code cause} selects lava, border, or other.
     *
     * @param audience   players who receive the killfeed message
     * @param victimName victim display name
     * @param killer     killer player, or {@code null} for environmental deaths
     * @param cause      environmental cause key ({@code lava}, {@code border}, {@code other})
     */
    public static void broadcastKillFeed(final Collection<? extends Player> audience,
                                         final String victimName,
                                         final Player killer,
                                         final String cause) {
        getPlugin().getEventEffectsService().broadcastKillFeed(
                audience, victimName, killer, cause);
    }

    /**
     * Schedule rising-pitch countdown sounds for the final countdown ticks.
     *
     * @param plugin          owner plugin for scheduled tasks
     * @param playersSupplier supplier of players to play the sounds to
     * @param totalSeconds    total countdown duration in seconds
     * @param tickSeconds     number of final seconds that should tick
     * @param sound           tick sound
     * @param volume          base volume (multiplied by EventCore's 3x multiplier)
     * @param activeGuard     guard returning {@code false} to cancel pending ticks
     * @return list of scheduled tick tasks
     */
    public static List<BukkitTask> scheduleCountdownTicks(
            final JavaPlugin plugin,
            final Supplier<Collection<? extends Player>> playersSupplier,
            final int totalSeconds,
            final int tickSeconds,
            final Sound sound,
            final float volume,
            final BooleanSupplier activeGuard) {
        return getPlugin().getEventEffectsService().scheduleCountdownTicks(
                plugin, playersSupplier, totalSeconds, tickSeconds,
                sound, volume, activeGuard);
    }

    /**
     * Play optional lightning and an online killer's kill sound.
     *
     * @param deathLocation location of the death (used for lightning)
     * @param killer        killer player, or {@code null} when not a PvP kill
     * @param lightning     whether to strike cosmetic lightning
     * @param killSound     sound played to the killer, or {@code null} for none
     * @param volume        base volume (multiplied by EventCore's 3x multiplier)
     * @param pitch         sound pitch
     */
    public static void playKillEffects(final Location deathLocation, final Player killer,
                                       final boolean lightning, final Sound killSound,
                                       final float volume, final float pitch) {
        getPlugin().getEventEffectsService().playKillEffects(
                deathLocation, killer, lightning, killSound, volume, pitch);
    }

    /**
     * Drop and clear a player's items, then restore the basic survival state.
     *
     * @param player        player whose cancelled death is being reset
     * @param deathLocation location where the player died
     */
    public static void resetPlayerOnCancelledDeath(final Player player,
                                                   final Location deathLocation) {
        getPlugin().getEventDeathReviveService().resetPlayerOnCancelledDeath(player, deathLocation);
    }

    /**
     * Put a player in spectator mode and run their revive countdown.
     *
     * @param plugin      owner plugin for scheduled tasks
     * @param player      player being revived
     * @param seconds     countdown duration in seconds
     * @param titleKey    message key for the countdown title
     * @param subtitleKey message key for the countdown subtitle
     * @param activeGuard guard returning {@code false} to cancel the countdown
     * @param onComplete  callback invoked when the countdown finishes
     * @return the scheduled countdown task
     */
    public static BukkitTask startSpectatorReviveCountdown(
            final JavaPlugin plugin,
            final Player player,
            final int seconds,
            final String titleKey,
            final String subtitleKey,
            final BooleanSupplier activeGuard,
            final Runnable onComplete) {
        return getPlugin().getEventDeathReviveService().startSpectatorReviveCountdown(
                plugin, player, seconds, titleKey, subtitleKey, activeGuard, onComplete);
    }

    /**
     * Default spectator-revive countdown duration in seconds, read from
     * EventCore's {@code config.yml} key {@code revive.countdown-seconds}
     * (defaults to {@value #DEFAULT_REVIVE_COUNTDOWN_SECONDS} when missing or
     * non-positive).
     *
     * @return positive revive countdown duration in seconds
     */
    public static int getDefaultReviveCountdownSeconds() {
        int configured = getPlugin().getConfigService()
                .getPluginConfig(getPlugin())
                .getInt("revive.countdown-seconds", DEFAULT_REVIVE_COUNTDOWN_SECONDS);
        return configured > 0 ? configured : DEFAULT_REVIVE_COUNTDOWN_SECONDS;
    }

    /**
     * Run a complete spectator-revive sequence using EventCore's configured
     * default countdown duration ({@link #getDefaultReviveCountdownSeconds()}).
     *
     * @param plugin owner plugin used to schedule tasks
     * @param player player to revive
     * @param countdownTitleKey message key for the countdown title
     * @param countdownSubtitleKey message key for the countdown subtitle
     * @param revivedTitleKey message key for the revived title
     * @param revivedSubtitleKey message key for the revived subtitle
     * @param revivedSound sound played after a successful revival
     * @param targetLocationSupplier supplier resolved when the countdown completes;
     *        may be {@code null}
     * @param activeGuard guard checked during the revive; {@code null} means always active
     * @param onRevived callback run after a successful revival; may be {@code null}
     * @param onFailed callback run after a failed revive; may be {@code null}
     * @return the scheduled countdown task
     */
    public static BukkitTask executeSpectatorRevive(
            final JavaPlugin plugin,
            final Player player,
            final String countdownTitleKey,
            final String countdownSubtitleKey,
            final String revivedTitleKey,
            final String revivedSubtitleKey,
            final Sound revivedSound,
            final Supplier<Location> targetLocationSupplier,
            final BooleanSupplier activeGuard,
            final Runnable onRevived,
            final Runnable onFailed) {
        return EventDeathReviveService.executeSpectatorRevive(
                plugin, player, getDefaultReviveCountdownSeconds(),
                countdownTitleKey, countdownSubtitleKey,
                revivedTitleKey, revivedSubtitleKey, revivedSound, targetLocationSupplier,
                activeGuard, onRevived, onFailed);
    }

    /**
     * Run a complete spectator-revive sequence for a player.
     * <p>
     * The player is placed in spectator mode and shown a countdown from
     * {@code countdownSeconds} down to {@code 1}, with rising-pitch sounds. When
     * the countdown completes, the target location is resolved and an asynchronous
     * teleport is attempted. Teleport completion handling is scheduled on the main
     * server thread. A successful teleport restores survival mode, clears fire ticks
     * and fall distance, shows the revived title and subtitle, plays
     * {@code revivedSound}, and then runs {@code onRevived} when supplied.
     * <p>
     * Once the countdown completes, a missing target, a failed teleport, an inactive
     * guard during teleport, or an offline player invokes {@code onFailed} when
     * supplied. A {@code null} active guard means the revive is always active.
     *
     * @param plugin owner plugin used to schedule tasks
     * @param player player to revive
     * @param countdownSeconds number of countdown seconds
     * @param countdownTitleKey message key for the countdown title
     * @param countdownSubtitleKey message key for the countdown subtitle
     * @param revivedTitleKey message key for the revived title
     * @param revivedSubtitleKey message key for the revived subtitle
     * @param revivedSound sound played after a successful revival
     * @param targetLocationSupplier supplier resolved when the countdown completes;
     *        may be {@code null}
     * @param activeGuard guard checked during the revive; {@code null} means always active
     * @param onRevived callback run after a successful revival; may be {@code null}
     * @param onFailed callback run after a failed revive; may be {@code null}
     * @return the scheduled countdown task
     */
    public static BukkitTask executeSpectatorRevive(
            final JavaPlugin plugin,
            final Player player,
            final int countdownSeconds,
            final String countdownTitleKey,
            final String countdownSubtitleKey,
            final String revivedTitleKey,
            final String revivedSubtitleKey,
            final Sound revivedSound,
            final Supplier<Location> targetLocationSupplier,
            final BooleanSupplier activeGuard,
            final Runnable onRevived,
            final Runnable onFailed) {
        return EventDeathReviveService.executeSpectatorRevive(
                plugin, player, countdownSeconds, countdownTitleKey, countdownSubtitleKey,
                revivedTitleKey, revivedSubtitleKey, revivedSound, targetLocationSupplier,
                activeGuard, onRevived, onFailed);
    }

    // ------------------------------------------------------------------
    // Optional TAB boss bars (TAB API; returns null when unavailable)
    // ------------------------------------------------------------------

    /**
     * Show a static TAB boss bar for a plugin role.
     *
     * @param plugin     owner plugin
     * @param role       logical role within the plugin
     * @param messageKey key in the plugin's {@code messages.yml}
     * @param color      boss bar color
     * @param players    initial audience
     * @return the TAB boss bar handle, or {@code null} when TAB is unavailable
     */
    public static EventTabBossBar showTabStaticBossBar(final JavaPlugin plugin,
                                                       final String role,
                                                       final String messageKey,
                                                       final BossBarColor color,
                                                       final Collection<? extends Player> players) {
        return EventTabBossBar.showStatic(plugin, role, messageKey, color, players);
    }

    /**
     * Show a countdown TAB boss bar for a plugin role.
     *
     * @param plugin       owner plugin
     * @param role         logical role within the plugin
     * @param messageKey   key in the plugin's {@code messages.yml}
     * @param color        boss bar color
     * @param players      initial audience
     * @param totalSeconds countdown duration in seconds
     * @return the TAB boss bar handle, or {@code null} when TAB is unavailable
     */
    public static EventTabBossBar showTabCountdownBossBar(final JavaPlugin plugin,
                                                          final String role,
                                                          final String messageKey,
                                                          final BossBarColor color,
                                                          final Collection<? extends Player> players,
                                                          final int totalSeconds) {
        return EventTabBossBar.showCountdown(plugin, role, messageKey, color, players, totalSeconds);
    }

    /** Remove all cached TAB boss bar handles (called on plugin disable). */
    public static void clearTabBossBars() {
        EventTabBossBar.clearShared();
    }

    // ------------------------------------------------------------------
    // Time + standalone placeholders (java.time, no PlaceholderAPI)
    // ------------------------------------------------------------------

    /**
     * Current time in the configured zone/format/locale (eventcore
     * {@code config.yml} → {@code time.zone}/{@code time.format}/{@code time.locale}),
     * e.g. {@code "Sabtu, 14:05:09"}.
     *
     * @return the formatted current time
     */
    public static String getCurrentTime() {
        return getPlugin().getTimeService().getCurrentTime();
    }

    /**
     * Resolve EventCore's standalone placeholders in text for a player:
     * {@code %eventcore_time_wib%} (current time) and
     * {@code %eventcore_player_name%} (player name). No PlaceholderAPI needed.
     *
     * @param player player context for player placeholders; may be {@code null}
     * @param text   text containing EventCore placeholders
     * @return text with EventCore placeholders resolved
     */
    public static String resolvePlaceholders(final Player player, final String text) {
        return getPlugin().getInternalPlaceholderService().resolve(player, text);
    }

    // ------------------------------------------------------------------
    // Commands (Paper Brigadier, lifecycle COMMANDS event)
    // ------------------------------------------------------------------

    /**
     * Register a simple command with optional tab completion.
     *
     * @param plugin             owner plugin (its lifecycle manager registers the command)
     * @param name               command label, e.g. {@code "risinglava"}
     * @param description        command description (may be null)
     * @param aliases            command aliases (may be null)
     * @param permission         required permission, or null/blank for everyone
     * @param executor           executor receiving {@code (EventCommandContext, CommandArguments)}
     * @param suggestionProvider tab completion provider, or null for none
     */
    public static void registerCommand(final JavaPlugin plugin,
                                       final String name,
                                       final String description,
                                       final List<String> aliases,
                                       final String permission,
                                       final EventCommandExecutor executor,
                                       final EventCommandSuggestionProvider suggestionProvider) {
        getPlugin().getCommandManager().registerCommand(
                plugin, name, description, aliases, permission, executor, suggestionProvider);
    }

    /**
     * Same as {@link #registerCommand} without tab completion.
     *
     * @param plugin      owner plugin (its lifecycle manager registers the command)
     * @param name        command label
     * @param description command description (may be null)
     * @param aliases     command aliases (may be null)
     * @param permission  required permission, or null/blank for everyone
     * @param executor    executor receiving {@code (EventCommandContext, CommandArguments)}
     */
    public static void registerCommand(final JavaPlugin plugin,
                                       final String name,
                                       final String description,
                                       final List<String> aliases,
                                       final String permission,
                                       final EventCommandExecutor executor) {
        registerCommand(plugin, name, description, aliases, permission, executor, null);
    }

    /**
     * Register a command with subcommand routing: {@code Map<subcommandName,
     * EventSubcommand>} — automatic subcommand tab completion, usage /
     * unknown-subcommand feedback and per-subcommand permissions.
     *
     * @param plugin      owner plugin (its lifecycle manager registers the command)
     * @param name        command label
     * @param description command description (may be null)
     * @param aliases     command aliases (may be null)
     * @param permission  required permission, or null/blank for everyone
     * @param subcommands map of subcommand name to subcommand definition
     */
    public static void registerCommand(final JavaPlugin plugin,
                                       final String name,
                                       final String description,
                                       final List<String> aliases,
                                       final String permission,
                                       final Map<String, EventSubcommand> subcommands) {
        getPlugin().getCommandManager().registerCommand(
                plugin, name, description, aliases, permission, subcommands);
    }

    /**
     * Register an extra subcommand under EventCore's {@code /event} command
     * (e.g. {@code team} for {@code /event team open}). The subcommand uses
     * the owning plugin's {@code messages.yml} for non-{@code command.*} keys.
     *
     * @param name       subcommand name under {@code /event}
     * @param subcommand subcommand definition
     */
    public static void registerEventSubcommand(final String name,
                                               final EventSubcommand subcommand) {
        getPlugin().registerEventSubcommand(name, subcommand);
    }
}
