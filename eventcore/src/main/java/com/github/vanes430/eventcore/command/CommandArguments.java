package com.github.vanes430.eventcore.command;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * Typed argument reader over raw command arguments. Invalid values send a
 * message key (from the owner plugin's messages.yml) and return null.
 */
public final class CommandArguments {

    private final EventCommandContext context;
    private final String[] rawArguments;

    public CommandArguments(final EventCommandContext context, final String[] rawArguments) {
        this.context = context;
        this.rawArguments = rawArguments == null ? new String[0] : rawArguments;
    }

    /** Copy of the raw arguments. */
    public String[] getRawArguments() {
        return rawArguments.clone();
    }

    public int size() {
        return rawArguments.length;
    }

    public boolean isEmpty() {
        return rawArguments.length == 0;
    }

    /** Argument at index, or null when absent. */
    public String getString(final int index) {
        if (index < 0 || index >= rawArguments.length) {
            return null;
        }
        return rawArguments[index];
    }

    /** Argument at index, or {@code defaultValue} when absent. */
    public String getString(final int index, final String defaultValue) {
        String value = getString(index);
        return value == null ? defaultValue : value;
    }

    /**
     * Argument at index parsed as an integer. Invalid input sends
     * {@code command.invalid-number} ({@code <input>}) and returns null.
     */
    public Integer getInt(final int index) {
        String raw = getString(index);
        if (raw == null) {
            return null;
        }
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException exception) {
            context.sendMessage("command.invalid-number", "input", raw);
            return null;
        }
    }

    /**
     * Argument at index resolved to an online player by exact name. Unknown
     * name sends {@code command.player-not-found} ({@code <input>}) and
     * returns null.
     */
    public Player getPlayer(final int index) {
        String raw = getString(index);
        if (raw == null) {
            return null;
        }
        Player player = Bukkit.getPlayerExact(raw);
        if (player == null) {
            context.sendMessage("command.player-not-found", "input", raw);
        }
        return player;
    }
}
