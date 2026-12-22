package com.github.vanes430.eventcore.ui;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.time.Duration;
import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.placeholder.InternalPlaceholderService;
import com.github.vanes430.eventcore.config.MessageFile;
import com.github.vanes430.eventcore.config.MessageManager;
import com.github.vanes430.eventcore.util.MiniMessageService;
import com.github.vanes430.eventcore.placeholder.PlaceholderService;

/**
 * Title + subtitle helper. Title and subtitle are read from the calling
 * plugin's {@code messages.yml} by key; EventCore's standalone placeholders
 * and PlaceholderAPI placeholders are resolved for the player, then the text
 * is parsed as MiniMessage. Timings are vanilla defaults
 * (fadeIn 10, stay 70, fadeOut 20 ticks).
 */
public final class TitleManager {

    private static final int DEFAULT_FADE_IN_TICKS = 10;
    private static final int DEFAULT_STAY_TICKS = 70;
    private static final int DEFAULT_FADE_OUT_TICKS = 20;

    private final MessageManager messageManager;
    private final MiniMessageService miniMessageService;
    private final PlaceholderService placeholderService;
    private final InternalPlaceholderService internalPlaceholderService;

    public TitleManager(final MessageManager messageManager,
                        final MiniMessageService miniMessageService,
                        final PlaceholderService placeholderService,
                        final InternalPlaceholderService internalPlaceholderService) {
        this.messageManager = messageManager;
        this.miniMessageService = miniMessageService;
        this.placeholderService = placeholderService;
        this.internalPlaceholderService = internalPlaceholderService;
    }

    /** Show a title + subtitle to one player (keys from the plugin's messages.yml). */
    public void showTitle(final JavaPlugin plugin, final Player player,
                          final String titleKey, final String subtitleKey) {
        showTitle(plugin, player, titleKey, subtitleKey, null, null);
    }

    /** Same as {@link #showTitle} with one MiniMessage placeholder: {@code <placeholderKey>}. */
    public void showTitle(final JavaPlugin plugin, final Player player,
                          final String titleKey, final String subtitleKey,
                          final String placeholderKey, final String placeholderValue) {
        if (plugin == null) {
            throw new IllegalArgumentException("plugin must not be null");
        }
        if (player == null) {
            throw new IllegalArgumentException("player must not be null");
        }
        if (titleKey == null || titleKey.isBlank()) {
            throw new IllegalArgumentException("titleKey must not be blank");
        }
        if (subtitleKey == null || subtitleKey.isBlank()) {
            throw new IllegalArgumentException("subtitleKey must not be blank");
        }

        MessageFile messages = messageManager.getMessages(plugin);
        Component title = resolveComponent(
                resolveRawMessage(messages, titleKey), player, placeholderKey, placeholderValue);
        Component subtitle = resolveComponent(
                resolveRawMessage(messages, subtitleKey), player, placeholderKey, placeholderValue);

        player.showTitle(Title.title(
                title,
                subtitle,
                Title.Times.times(
                        Duration.ofMillis(DEFAULT_FADE_IN_TICKS * 50L),
                        Duration.ofMillis(DEFAULT_STAY_TICKS * 50L),
                        Duration.ofMillis(DEFAULT_FADE_OUT_TICKS * 50L))));
    }

    private String resolveRawMessage(final MessageFile messages, final String key) {
        String rawMessage = messages.getRawMessageOrNull(key);
        if (rawMessage != null) {
            return rawMessage;
        }
        MessageFile eventCoreMessages = messageManager.getEventCoreMessages();
        if (eventCoreMessages != null && eventCoreMessages != messages) {
            String fallbackMessage = eventCoreMessages.getRawMessageOrNull(key);
            if (fallbackMessage != null) {
                return fallbackMessage;
            }
        }
        return messages.getRawMessage(key);
    }

    private Component resolveComponent(final String rawMiniMessage, final Player player,
                                       final String placeholderKey, final String placeholderValue) {
        String withInternalPlaceholders = internalPlaceholderService.resolve(player, rawMiniMessage);
        String withPlaceholders = placeholderService.setPlaceholders(player, withInternalPlaceholders);
        if (placeholderKey == null || placeholderValue == null) {
            return miniMessageService.parse(withPlaceholders);
        }
        return miniMessageService.parse(withPlaceholders, placeholderKey, placeholderValue);
    }
}
