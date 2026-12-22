package com.github.vanes430.eventcore.command;

import java.util.function.Predicate;

/** One subcommand entry for {@link CommandManager}'s subcommand router. */
public final class EventSubcommand {

    private final String permission;
    private final EventCommandExecutor executor;
    private final EventCommandSuggestionProvider suggestionProvider;
    private final Predicate<EventCommandContext> availability;

    private EventSubcommand(final String permission,
                            final EventCommandExecutor executor,
                            final EventCommandSuggestionProvider suggestionProvider,
                            final Predicate<EventCommandContext> availability) {
        this.permission = permission;
        this.executor = executor;
        this.suggestionProvider = suggestionProvider;
        this.availability = availability;
    }

    /** Subcommand with no extra permission and no tab completion. */
    public static EventSubcommand of(final EventCommandExecutor executor) {
        return new EventSubcommand(null, executor, null, null);
    }

    /** Subcommand with a permission and no tab completion. */
    public static EventSubcommand of(final String permission,
                                     final EventCommandExecutor executor) {
        return new EventSubcommand(permission, executor, null, null);
    }

    /** Subcommand with a permission and a tab completion provider. */
    public static EventSubcommand of(final String permission,
                                     final EventCommandExecutor executor,
                                     final EventCommandSuggestionProvider suggestionProvider) {
        return new EventSubcommand(permission, executor, suggestionProvider, null);
    }

    /** Subcommand with a permission, tab completion provider and availability predicate. */
    public static EventSubcommand of(final String permission,
                                     final EventCommandExecutor executor,
                                     final EventCommandSuggestionProvider suggestionProvider,
                                     final Predicate<EventCommandContext> availability) {
        return new EventSubcommand(permission, executor, suggestionProvider, availability);
    }

    /** @return true when this subcommand has no availability gate or the gate allows the context */
    public boolean isAvailable(final EventCommandContext context) {
        return availability == null || availability.test(context);
    }

    public String getPermission() {
        return permission;
    }

    public EventCommandExecutor getExecutor() {
        return executor;
    }

    public EventCommandSuggestionProvider getSuggestionProvider() {
        return suggestionProvider;
    }

    public Predicate<EventCommandContext> getAvailability() {
        return availability;
    }
}
