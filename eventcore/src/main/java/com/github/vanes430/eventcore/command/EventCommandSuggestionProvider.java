package com.github.vanes430.eventcore.command;

import java.util.Collection;
import com.github.vanes430.eventcore.EventCore;

/** Tab completion provider for a command registered through EventCore. */
@FunctionalInterface
public interface EventCommandSuggestionProvider {

    /**
     * @param context command context (source, sender, player)
     * @param args    raw command arguments typed so far (last element = current prefix)
     * @return suggestions for the current argument (empty = none)
     */
    Collection<String> suggest(EventCommandContext context, String[] args);
}
