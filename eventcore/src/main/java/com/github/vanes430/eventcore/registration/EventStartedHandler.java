package com.github.vanes430.eventcore.registration;

import com.github.vanes430.eventcore.EventCore;


/**
 * Minigame hook invoked when the start countdown reaches 0 (event starts),
 * right before the start announcement — e.g. teleporting registered players.
 * Registered through
 * {@link EventCore#setStartedHandler(EventMinigame, EventStartedHandler)}.
 */
@FunctionalInterface
public interface EventStartedHandler {

    /** The event has started (countdown finished). */
    void onEventStarted();
}
