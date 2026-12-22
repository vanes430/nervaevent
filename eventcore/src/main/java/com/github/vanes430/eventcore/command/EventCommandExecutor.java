package com.github.vanes430.eventcore.command;

import com.github.vanes430.eventcore.EventCore;


/** Executor for a command registered through EventCore's simple command API. */
@FunctionalInterface
public interface EventCommandExecutor {

    /**
     * @param context   command context (source, sender, player, messages, cooldown, async)
     * @param arguments typed argument reader over the raw command arguments
     */
    void execute(EventCommandContext context, CommandArguments arguments);
}
