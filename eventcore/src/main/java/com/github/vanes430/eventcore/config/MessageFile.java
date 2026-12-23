package com.github.vanes430.eventcore.config;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.EventCorePlugin;
import com.github.vanes430.eventcore.placeholder.InternalPlaceholderService;

/**
 * Per-plugin message file ({@code plugins/<Plugin>/<fileName>}, default
 * {@code messages.yml}). Every displayed message lives in a YAML file —
 * source code only refers to keys. Values use MiniMessage format.
 * <p>
 * EventCore's standalone placeholders ({@code %eventcore_time_wib%},
 * {@code %eventcore_player_name%}, {@code %eventcore_active_event%},
 * {@code %eventcore_registered_count%}) are resolved automatically in every
 * method that has player context.
 * <p>
 * Obtained through {@link EventCore#getMessages(JavaPlugin)} or
 * {@link EventCore#getMessages(JavaPlugin, String)}.
 */
public final class MessageFile {

    private final EventCorePlugin eventCorePlugin;
    private final JavaPlugin ownerPlugin;
    private final InternalPlaceholderService internalPlaceholderService;
    private final String fileName;
    private final File messageFile;
    private YamlConfiguration yamlConfiguration;

    private MessageFile(final EventCorePlugin eventCorePlugin,
                        final JavaPlugin ownerPlugin,
                        final InternalPlaceholderService internalPlaceholderService,
                        final String fileName,
                        final File messageFile) {
        this.eventCorePlugin = eventCorePlugin;
        this.ownerPlugin = ownerPlugin;
        this.internalPlaceholderService = internalPlaceholderService;
        this.fileName = fileName;
        this.messageFile = messageFile;
        this.yamlConfiguration = new YamlConfiguration();
    }

    /** Load (and copy the bundled default when missing) one message file. */
    public static MessageFile load(final EventCorePlugin eventCorePlugin,
                            final JavaPlugin ownerPlugin,
                            final InternalPlaceholderService internalPlaceholderService,
                            final String fileName) {
        File targetFile = new File(ownerPlugin.getDataFolder(), fileName);
        if (!targetFile.exists()) {
            try {
                ownerPlugin.saveResource(fileName, false);
            } catch (IllegalArgumentException ignored) {
                // no bundled default — start with an empty message file
            }
        }
        MessageFile messageFile = new MessageFile(
                eventCorePlugin, ownerPlugin, internalPlaceholderService, fileName, targetFile);
        messageFile.reload();
        return messageFile;
    }

    /**
     * Reload the message file from disk, with bundled defaults as in-memory
     * fallback.
     * <p>
     * Leaf keys present in the bundled default resource but missing on disk are
     * copied into the on-disk file (existing customized values are never
     * overwritten); the file is saved back only when at least one key was
     * added.
     */
    public void reload() {
        yamlConfiguration = YamlConfiguration.loadConfiguration(messageFile);
        try (InputStream stream = ownerPlugin.getResource(fileName)) {
            if (stream == null) {
                return;
            }
            YamlConfiguration defaults = YamlConfiguration.loadConfiguration(
                    new InputStreamReader(stream, StandardCharsets.UTF_8));
            mergeMissingDefaults(defaults);
            yamlConfiguration.setDefaults(defaults);
        } catch (IOException exception) {
            eventCorePlugin.getLogger().warning("Failed to load bundled defaults for "
                    + fileName + " (" + ownerPlugin.getName() + "): " + exception.getMessage());
        }
    }

    /**
     * Copy leaf keys from {@code defaults} that are absent from the loaded
     * configuration, saving the file when anything was added.
     */
    private void mergeMissingDefaults(final YamlConfiguration defaults) {
        boolean added = false;
        for (String key : defaults.getKeys(true)) {
            if (defaults.isConfigurationSection(key)) {
                continue;
            }
            if (yamlConfiguration.contains(key)) {
                continue;
            }
            yamlConfiguration.set(key, defaults.get(key));
            added = true;
        }
        if (!added) {
            return;
        }
        try {
            yamlConfiguration.save(messageFile);
        } catch (IOException exception) {
            eventCorePlugin.getLogger().warning("Failed to save merged defaults for "
                    + fileName + " (" + ownerPlugin.getName() + "): " + exception.getMessage());
        }
    }

    /**
     * Raw MiniMessage string for a key, or {@code null} when the key is absent
     * (no warning logged).
     */
    public String getRawMessageOrNull(final String key) {
        return yamlConfiguration.getString(key);
    }

    /**
     * Raw MiniMessage string for a key (no placeholder resolution). A missing
     * key logs a warning and returns the key itself so the gap is visible.
     */
    public String getRawMessage(final String key) {
        String value = yamlConfiguration.getString(key);
        if (value == null) {
            eventCorePlugin.getLogger().warning("Missing message key '" + key
                    + "' in " + fileName + " (" + ownerPlugin.getName() + ")");
            return key;
        }
        return value;
    }

    /**
     * Parsed MiniMessage component for a key. EventCore's standalone
     * placeholders are resolved without player context (player placeholders
     * stay untouched).
     */
    public Component getMessage(final String key, final TagResolver... resolvers) {
        return EventCore.parseMiniMessage(resolve(key, null), resolvers);
    }

    // ------------------------------------------------------------------
    // Chat / broadcast
    // ------------------------------------------------------------------

    public void sendMessage(final Player player, final String key) {
        player.sendMessage(EventCore.parseMiniMessage(resolve(key, player)));
    }

    public void sendMessage(final Player player, final String key,
                            final String placeholderKey, final String placeholderValue) {
        player.sendMessage(EventCore.parseMiniMessage(
                resolve(key, player), placeholderKey, placeholderValue));
    }

    public void sendMessage(final CommandSender sender, final String key) {
        Player player = sender instanceof Player onlinePlayer ? onlinePlayer : null;
        sender.sendMessage(EventCore.parseMiniMessage(resolve(key, player)));
    }

    public void sendMessage(final CommandSender sender, final String key,
                            final String placeholderKey, final String placeholderValue) {
        Player player = sender instanceof Player onlinePlayer ? onlinePlayer : null;
        sender.sendMessage(EventCore.parseMiniMessage(
                resolve(key, player), placeholderKey, placeholderValue));
    }

    /** Send a key with arbitrary MiniMessage placeholders: {@code <key>} → value. */
    public void sendMessage(final Player player, final String key,
                            final Map<String, String> placeholders) {
        player.sendMessage(EventCore.parseMiniMessage(
                resolve(key, player), toResolvers(placeholders)));
    }

    public void broadcast(final String key) {
        for (Player player : eventCorePlugin.getServer().getOnlinePlayers()) {
            player.sendMessage(EventCore.parseMiniMessage(resolve(key, player)));
        }
    }

    /** Broadcast a key with one MiniMessage placeholder: {@code <placeholderKey>}. */
    public void broadcast(final String key,
                          final String placeholderKey, final String placeholderValue) {
        broadcast(key, Map.of(placeholderKey, placeholderValue));
    }

    /** Broadcast a key with arbitrary MiniMessage placeholders: {@code <key>} → value. */
    public void broadcast(final String key, final Map<String, String> placeholders) {
        for (Player player : eventCorePlugin.getServer().getOnlinePlayers()) {
            player.sendMessage(EventCore.parseMiniMessage(
                    resolve(key, player), toResolvers(placeholders)));
        }
    }

    // ------------------------------------------------------------------
    // Action bar
    // ------------------------------------------------------------------

    public void sendActionBar(final Player player, final String key) {
        player.sendActionBar(EventCore.parseMiniMessage(resolve(key, player)));
    }

    /** Send an action bar key with arbitrary MiniMessage placeholders: {@code <key>} → value. */
    public void sendActionBar(final Player player, final String key,
                              final Map<String, String> placeholders) {
        player.sendActionBar(EventCore.parseMiniMessage(
                resolve(key, player), toResolvers(placeholders)));
    }

    // ------------------------------------------------------------------
    // Console logging (MiniMessage rendered via ComponentLogger)
    // ------------------------------------------------------------------

    public void logInfo(final String key) {
        eventCorePlugin.getComponentLogger().info(EventCore.parseMiniMessage(resolve(key, null)));
    }

    public void logWarning(final String key) {
        eventCorePlugin.getComponentLogger().warn(EventCore.parseMiniMessage(resolve(key, null)));
    }

    public File getFile() {
        return messageFile;
    }

    public String getFileName() {
        return fileName;
    }

    public String getPluginName() {
        return ownerPlugin.getName();
    }

    private String resolve(final String key, final Player player) {
        return internalPlaceholderService.resolve(player, getRawMessage(key));
    }

    private static TagResolver[] toResolvers(final Map<String, String> placeholders) {
        if (placeholders == null || placeholders.isEmpty()) {
            return new TagResolver[0];
        }
        TagResolver[] resolvers = new TagResolver[placeholders.size()];
        int index = 0;
        for (Map.Entry<String, String> entry : placeholders.entrySet()) {
            resolvers[index++] = Placeholder.unparsed(entry.getKey(), entry.getValue());
        }
        return resolvers;
    }
}
