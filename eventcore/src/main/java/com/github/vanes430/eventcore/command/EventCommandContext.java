package com.github.vanes430.eventcore.command;

import io.papermc.paper.command.brigadier.CommandSourceStack;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.config.MessageFile;

/**
 * Context passed to every command executor registered through EventCore.
 * Wraps the Paper {@link CommandSourceStack}, the owner plugin's
 * {@link MessageFile} (key-based feedback — no hardcoded text), permission
 * helpers, per-player cooldowns and async/sync scheduling.
 * <p>
 * Keys starting with {@code command.} are resolved from eventcore's
 * {@code command-messages.yml}; all other keys from the owner plugin's
 * {@code messages.yml}.
 */
public final class EventCommandContext {

    private final CommandSourceStack source;
    private final MessageFile messageFile;
    private final MessageFile commandMessageFile;
    private final CommandManager commandManager;
    private final JavaPlugin ownerPlugin;
    private final String commandName;

    public EventCommandContext(final CommandSourceStack source,
                        final MessageFile messageFile,
                        final MessageFile commandMessageFile,
                        final CommandManager commandManager,
                        final JavaPlugin ownerPlugin,
                        final String commandName) {
        this.source = source;
        this.messageFile = messageFile;
        this.commandMessageFile = commandMessageFile;
        this.commandManager = commandManager;
        this.ownerPlugin = ownerPlugin;
        this.commandName = commandName;
    }

    // ------------------------------------------------------------------
    // Source / sender
    // ------------------------------------------------------------------

    public CommandSourceStack getSource() {
        return source;
    }

    public CommandSender getSender() {
        return source.getSender();
    }

    public boolean isPlayer() {
        return source.getSender() instanceof Player;
    }

    /** @return the player sender, or null when the command comes from console */
    public Player getPlayer() {
        return source.getSender() instanceof Player player ? player : null;
    }

    /**
     * Ensure the command comes from a player. Sends {@code command.player-only}
     * (command-messages.yml) and returns false when it does not.
     */
    public boolean requirePlayer() {
        if (isPlayer()) {
            return true;
        }
        sendMessage("command.player-only");
        return false;
    }

    // ------------------------------------------------------------------
    // Feedback (key-based; command.* from command-messages.yml, rest from
    // the owner plugin's messages.yml)
    // ------------------------------------------------------------------

    /** Send a message key to the command sender. */
    public void sendMessage(final String key) {
        resolveMessageFile(key).sendMessage(getSender(), key);
    }

    /** Send a message key with one {@code <placeholderKey>} value. */
    public void sendMessage(final String key,
                            final String placeholderKey, final String placeholderValue) {
        resolveMessageFile(key).sendMessage(getSender(), key, placeholderKey, placeholderValue);
    }

    /** Semantic alias for {@link #sendMessage(String)} for error keys. */
    public void sendError(final String key) {
        sendMessage(key);
    }

    // ------------------------------------------------------------------
    // Cooldown (per player; console is never on cooldown)
    // ------------------------------------------------------------------

    /** Check/set a cooldown under the default key for this command. */
    public boolean checkCooldown(final int seconds) {
        return checkCooldown("default", seconds);
    }

    /**
     * Check/set a per-player cooldown for this command. When still on cooldown
     * sends {@code command.cooldown} with {@code <time>} = remaining seconds
     * and returns false.
     */
    public boolean checkCooldown(final String cooldownKey, final int seconds) {
        return commandManager.checkCooldown(this, cooldownKey, seconds);
    }

    // ------------------------------------------------------------------
    // Scheduling
    // ------------------------------------------------------------------

    /** Run a task asynchronously on the Bukkit scheduler (owner plugin). */
    public void runAsync(final Runnable task) {
        Bukkit.getScheduler().runTaskAsynchronously(ownerPlugin, task);
    }

    /** Run a task on the main thread on the Bukkit scheduler (owner plugin). */
    public void runSync(final Runnable task) {
        Bukkit.getScheduler().runTask(ownerPlugin, task);
    }

    // ------------------------------------------------------------------
    // Internal (used by CommandManager / CommandArguments)
    // ------------------------------------------------------------------

    public JavaPlugin getOwnerPlugin() {
        return ownerPlugin;
    }

    public String getCommandName() {
        return commandName;
    }

    private MessageFile resolveMessageFile(final String key) {
        return key.startsWith("command.") ? commandMessageFile : messageFile;
    }
}
