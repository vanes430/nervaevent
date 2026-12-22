package com.github.vanes430.eventcore.command;

import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import com.github.vanes430.eventcore.EventCorePlugin;
import com.github.vanes430.eventcore.config.MessageManager;

/**
 * Paper Brigadier command registration through the plugin lifecycle
 * {@code COMMANDS} event. Two flavours:
 * <ul>
 *   <li>simple: name + description + aliases + permission + executor +
 *       tab completion ({@link BasicCommand} under the hood)</li>
 *   <li>subcommand router: {@code Map<String, EventSubcommand>} with automatic
 *       subcommand tab completion, usage/unknown-subcommand feedback and
 *       per-subcommand permissions</li>
 * </ul>
 */
public final class CommandManager {

    private final EventCorePlugin eventCorePlugin;
    private final MessageManager messageManager;
    private final Map<String, Long> cooldownEnds = new ConcurrentHashMap<>();

    public CommandManager(final EventCorePlugin eventCorePlugin,
                          final MessageManager messageManager) {
        this.eventCorePlugin = eventCorePlugin;
        this.messageManager = messageManager;
    }

    /**
     * Register a simple command with optional tab completion.
     *
     * @param plugin             owner plugin (its lifecycle manager registers the command)
     * @param name               command label, e.g. {@code "risinglava"}
     * @param description        command description (may be null)
     * @param aliases            command aliases (may be null)
     * @param permission         required permission, or null/blank for everyone
     * @param executor           command executor
     * @param suggestionProvider tab completion provider, or null for none
     */
    public void registerCommand(final JavaPlugin plugin,
                                final String name,
                                final String description,
                                final List<String> aliases,
                                final String permission,
                                final EventCommandExecutor executor,
                                final EventCommandSuggestionProvider suggestionProvider) {
        if (plugin == null) {
            throw new IllegalArgumentException("plugin must not be null");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        if (executor == null) {
            throw new IllegalArgumentException("executor must not be null");
        }

        BasicCommand basicCommand = new BasicCommand() {
            @Override
            public void execute(final CommandSourceStack source, final String[] args) {
                EventCommandContext context = createContext(plugin, name, source);
                if (permission != null && !permission.isBlank()
                        && !context.getSender().hasPermission(permission)) {
                    context.sendMessage("command.no-permission");
                    return;
                }
                executor.execute(context, new CommandArguments(context, args));
            }

            @Override
            public Collection<String> suggest(final CommandSourceStack source, final String[] args) {
                if (suggestionProvider == null) {
                    return Collections.emptyList();
                }
                EventCommandContext context = createContext(plugin, name, source);
                if (permission != null && !permission.isBlank()
                        && !context.getSender().hasPermission(permission)) {
                    return Collections.emptyList();
                }
                Collection<String> suggestions = suggestionProvider.suggest(context, args);
                if (suggestions == null || suggestions.isEmpty()) {
                    return Collections.emptyList();
                }
                return suggestions;
            }

            @Override
            public boolean canUse(final CommandSender sender) {
                // Permission is checked in execute so command.no-permission can be sent.
                return true;
            }

            @Override
            public String permission() {
                return permission;
            }
        };

        registerBasicCommand(plugin, name, description, aliases, basicCommand);
    }

    /** Same as {@link #registerCommand} without tab completion. */
    public void registerCommand(final JavaPlugin plugin,
                                final String name,
                                final String description,
                                final List<String> aliases,
                                final String permission,
                                final EventCommandExecutor executor) {
        registerCommand(plugin, name, description, aliases, permission, executor, null);
    }

    /**
     * Register a command with subcommand routing. The first argument selects a
     * subcommand; remaining arguments are passed to it. Tab completion lists
     * permitted subcommands, then delegates to the subcommand's suggestion
     * provider. Missing subcommand sends {@code command.usage}
     * ({@code <usage>} = {@code /name <subcommand>}); unknown sends
     * {@code command.unknown-subcommand} ({@code <input>}); a subcommand
     * without permission sends {@code command.no-permission}.
     */
    public void registerCommand(final JavaPlugin plugin,
                                final String name,
                                final String description,
                                final List<String> aliases,
                                final String permission,
                                final Map<String, EventSubcommand> subcommands) {
        if (plugin == null) {
            throw new IllegalArgumentException("plugin must not be null");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        if (subcommands == null || subcommands.isEmpty()) {
            throw new IllegalArgumentException("subcommands must not be empty");
        }

        // Keep the passed map live so plugins can register extra subcommands
        // (e.g. /event team) after the command was registered.
        for (Map.Entry<String, EventSubcommand> entry : subcommands.entrySet()) {
            String subcommandName = entry.getKey();
            if (subcommandName == null || subcommandName.isBlank()) {
                throw new IllegalArgumentException("subcommand names must not be blank");
            }
            if (entry.getValue() == null) {
                throw new IllegalArgumentException("subcommand must not be null: " + subcommandName);
            }
        }

        EventCommandExecutor routerExecutor = (context, arguments) -> {
            String[] rawArguments = arguments.getRawArguments();
            if (rawArguments.length == 0) {
                context.sendMessage("command.usage", "usage", "/" + name + " <subcommand>");
                return;
            }
            String input = rawArguments[0];
            EventSubcommand subcommand = findSubcommand(subcommands, input);
            if (subcommand == null) {
                context.sendMessage("command.unknown-subcommand", "input", input);
                return;
            }
            String subcommandPermission = subcommand.getPermission();
            if (subcommandPermission != null && !subcommandPermission.isBlank()
                    && !context.getSender().hasPermission(subcommandPermission)) {
                context.sendMessage("command.no-permission");
                return;
            }
            String[] remainingArguments = Arrays.copyOfRange(rawArguments, 1, rawArguments.length);
            subcommand.getExecutor().execute(context, new CommandArguments(context, remainingArguments));
        };

        EventCommandSuggestionProvider routerSuggestions = (context, args) -> {
            if (args.length <= 1) {
                String prefix = args.length == 1 ? args[0].toLowerCase(Locale.ROOT) : "";
                List<String> suggestions = new ArrayList<>();
                for (Map.Entry<String, EventSubcommand> entry : subcommands.entrySet()) {
                    String subcommandName = entry.getKey();
                    EventSubcommand subcommand = entry.getValue();
                    if (subcommandName == null || subcommand == null) {
                        continue;
                    }
                    String subcommandPermission = subcommand.getPermission();
                    boolean allowed = (subcommandPermission == null || subcommandPermission.isBlank()
                            || context.getSender().hasPermission(subcommandPermission))
                            && subcommand.isAvailable(context);
                    if (allowed && subcommandName.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                        suggestions.add(subcommandName);
                    }
                }
                return suggestions;
            }
            EventSubcommand subcommand = findSubcommand(subcommands, args[0]);
            if (subcommand == null || subcommand.getSuggestionProvider() == null) {
                return Collections.emptyList();
            }
            String subcommandPermission = subcommand.getPermission();
            if (subcommandPermission != null && !subcommandPermission.isBlank()
                    && !context.getSender().hasPermission(subcommandPermission)) {
                return Collections.emptyList();
            }
            if (!subcommand.isAvailable(context)) {
                return Collections.emptyList();
            }
            return subcommand.getSuggestionProvider().suggest(context,
                    Arrays.copyOfRange(args, 1, args.length));
        };

        registerCommand(plugin, name, description, aliases, permission, routerExecutor, routerSuggestions);
    }

    /** Resolve a subcommand case-insensitively from the live subcommand map. */
    private static EventSubcommand findSubcommand(final Map<String, EventSubcommand> subcommands,
                                                  final String input) {
        if (input == null) {
            return null;
        }
        EventSubcommand direct = subcommands.get(input);
        if (direct != null) {
            return direct;
        }
        EventSubcommand lowerCase = subcommands.get(input.toLowerCase(Locale.ROOT));
        if (lowerCase != null) {
            return lowerCase;
        }
        for (Map.Entry<String, EventSubcommand> entry : subcommands.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(input)) {
                return entry.getValue();
            }
        }
        return null;
    }

    /**
     * Per-player cooldown check/set. Console senders are never on cooldown.
     * When still on cooldown sends {@code command.cooldown} ({@code <time>} =
     * remaining seconds) and returns false.
     */
    public boolean checkCooldown(final EventCommandContext context,
                          final String cooldownKey, final int seconds) {
        if (seconds <= 0) {
            return true;
        }
        Player player = context.getPlayer();
        if (player == null) {
            return true;
        }
        String cooldownId = context.getOwnerPlugin().getName() + ":"
                + context.getCommandName() + ":" + cooldownKey + ":" + player.getUniqueId();
        long now = System.currentTimeMillis();
        Long cooldownEnd = cooldownEnds.get(cooldownId);
        if (cooldownEnd != null && cooldownEnd > now) {
            long remainingSeconds = (cooldownEnd - now + 999L) / 1000L;
            context.sendMessage("command.cooldown", "time", String.valueOf(remainingSeconds));
            return false;
        }
        cooldownEnds.put(cooldownId, now + seconds * 1000L);
        return true;
    }

    private void registerBasicCommand(final JavaPlugin plugin, final String name,
                                      final String description, final List<String> aliases,
                                      final BasicCommand basicCommand) {
        List<String> safeAliases = aliases == null ? Collections.emptyList() : aliases;
        String safeDescription = description == null ? "" : description;

        plugin.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            Set<String> registered = event.registrar().register(
                    name, safeDescription, safeAliases, basicCommand);
            if (registered.isEmpty()) {
                eventCorePlugin.getLogger().warning("Command '" + name + "' was not registered");
            }
        });
    }

    private EventCommandContext createContext(final JavaPlugin plugin, final String commandName,
                                              final CommandSourceStack source) {
        return new EventCommandContext(
                source,
                messageManager.getMessages(plugin),
                messageManager.getMessages(eventCorePlugin, "command-messages.yml"),
                this, plugin, commandName);
    }
}
