package com.github.vanes430.eventcore.placeholder;

import org.bukkit.OfflinePlayer;
import com.github.vanes430.eventcore.EventCore;

/**
 * Custom PlaceholderAPI expansion defined through EventCore.
 * <p>
 * Game plugins implement this interface instead of touching PlaceholderAPI
 * directly; {@link EventCore#registerPlaceholderExpansion} wraps it into a
 * real {@code PlaceholderExpansion} and registers it.
 * <p>
 * Placeholder syntax: {@code %identifier_parameters%}.
 */
public interface EventPlaceholderExpansion {

    /** Expansion identifier, e.g. {@code "pacman"} for {@code %pacman_score%}. */
    String getIdentifier();

    /** Expansion author shown by PlaceholderAPI. */
    String getAuthor();

    /** Expansion version shown by PlaceholderAPI. */
    String getVersion();

    /**
     * Called for {@code %identifier_parameters%}.
     *
     * @param player     the player the placeholder is resolved for (may be offline)
     * @param parameters the part after {@code identifier_}
     * @return replacement text, or null to leave the placeholder untouched
     */
    String onRequest(OfflinePlayer player, String parameters);

    /** Whether the expansion survives PlaceholderAPI reloads. Defaults to true. */
    public default boolean persist() {
        return true;
    }
}
