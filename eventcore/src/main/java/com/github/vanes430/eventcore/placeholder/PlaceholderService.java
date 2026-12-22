package com.github.vanes430.eventcore.placeholder;

import me.clip.placeholderapi.PlaceholderAPI;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * PlaceholderAPI integration: placeholder replacement and custom expansion
 * registration. Game plugins never touch PlaceholderAPI directly.
 */
public final class PlaceholderService {

    /** Replace {@code %placeholder%} in text for a player. */
    public String setPlaceholders(final Player player, final String text) {
        return PlaceholderAPI.setPlaceholders(player, text);
    }

    /** Replace {@code %placeholder%} in text for an (offline) player. */
    public String setPlaceholders(final OfflinePlayer player, final String text) {
        return PlaceholderAPI.setPlaceholders(player, text);
    }

    /** Replace {@code {placeholder}} bracket placeholders for a player. */
    public String setBracketPlaceholders(final Player player, final String text) {
        return PlaceholderAPI.setBracketPlaceholders(player, text);
    }

    /** Replace {@code {placeholder}} bracket placeholders for an (offline) player. */
    public String setBracketPlaceholders(final OfflinePlayer player, final String text) {
        return PlaceholderAPI.setBracketPlaceholders(player, text);
    }

    /**
     * Register a custom expansion. The expansion is wrapped into a real
     * {@link PlaceholderExpansion} tied to {@code plugin} (required plugin).
     *
     * @return true if registration succeeded
     */
    public boolean registerExpansion(final JavaPlugin plugin,
                                     final EventPlaceholderExpansion expansion) {
        if (plugin == null) {
            throw new IllegalArgumentException("plugin must not be null");
        }
        if (expansion == null) {
            throw new IllegalArgumentException("expansion must not be null");
        }
        return new ExpansionAdapter(plugin, expansion).register();
    }

    /** Adapter that turns an {@link EventPlaceholderExpansion} into a PAPI expansion. */
    private static final class ExpansionAdapter extends PlaceholderExpansion {

        private final JavaPlugin ownerPlugin;
        private final EventPlaceholderExpansion expansion;

        private ExpansionAdapter(final JavaPlugin ownerPlugin,
                                 final EventPlaceholderExpansion expansion) {
            this.ownerPlugin = ownerPlugin;
            this.expansion = expansion;
        }

        @Override
        public String getIdentifier() {
            return expansion.getIdentifier();
        }

        @Override
        public String getAuthor() {
            return expansion.getAuthor();
        }

        @Override
        public String getVersion() {
            return expansion.getVersion();
        }

        @Override
        public String getRequiredPlugin() {
            return ownerPlugin.getName();
        }

        @Override
        public String onRequest(final OfflinePlayer player, final String parameters) {
            return expansion.onRequest(player, parameters);
        }

        @Override
        public boolean persist() {
            return expansion.persist();
        }
    }
}
