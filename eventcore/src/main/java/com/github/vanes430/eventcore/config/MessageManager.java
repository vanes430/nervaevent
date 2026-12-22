package com.github.vanes430.eventcore.config;

import org.bukkit.plugin.java.JavaPlugin;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.EventCorePlugin;
import com.github.vanes430.eventcore.placeholder.InternalPlaceholderService;

/** Loads and caches per-plugin message files (default {@code messages.yml}). */
public final class MessageManager {

    private final EventCorePlugin eventCorePlugin;
    private final InternalPlaceholderService internalPlaceholderService;
    private final Map<String, MessageFile> messageFiles = new ConcurrentHashMap<>();

    public MessageManager(final EventCorePlugin eventCorePlugin,
                          final InternalPlaceholderService internalPlaceholderService) {
        this.eventCorePlugin = eventCorePlugin;
        this.internalPlaceholderService = internalPlaceholderService;
    }

    /** The plugin's {@code messages.yml}. */
    public MessageFile getMessages(final JavaPlugin plugin) {
        return getMessages(plugin, "messages.yml");
    }

    /** EventCore's own {@code messages.yml} (fallback for shared keys). */
    public MessageFile getEventCoreMessages() {
        return getMessages(eventCorePlugin);
    }

    /**
     * Load (or return cached) one message file of a plugin, e.g.
     * {@code command-messages.yml}. The bundled default {@code /<fileName>}
     * is copied on first run.
     */
    public MessageFile getMessages(final JavaPlugin plugin, final String fileName) {
        return messageFiles.computeIfAbsent(plugin.getName() + ":" + fileName,
                ignored -> MessageFile.load(eventCorePlugin, plugin, internalPlaceholderService, fileName));
    }

    /** Reload the plugin's {@code messages.yml} from disk. */
    public void reloadMessages(final JavaPlugin plugin) {
        reloadMessages(plugin, "messages.yml");
    }

    /** Reload one cached message file of a plugin from disk. */
    public void reloadMessages(final JavaPlugin plugin, final String fileName) {
        MessageFile messageFile = messageFiles.get(plugin.getName() + ":" + fileName);
        if (messageFile != null) {
            messageFile.reload();
        }
    }

    /** Reload every cached message file of a plugin from disk. */
    public void reloadAll(final JavaPlugin plugin) {
        String prefix = plugin.getName() + ":";
        for (Map.Entry<String, MessageFile> entry : messageFiles.entrySet()) {
            if (entry.getKey().startsWith(prefix)) {
                entry.getValue().reload();
            }
        }
    }
}
