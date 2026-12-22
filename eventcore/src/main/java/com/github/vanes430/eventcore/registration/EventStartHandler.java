package com.github.vanes430.eventcore.registration;

import java.util.concurrent.CompletableFuture;
import com.github.vanes430.eventcore.EventCore;

/**
 * Minigame hook invoked when {@code /admineventcore start} begins an event,
 * before the 10 second countdown starts. The countdown begins when the
 * returned future completes; a failed future aborts the start.
 * <p>
 * Registered through {@link EventCore#setStartHandler(EventMinigame, EventStartHandler)}.
 */
@FunctionalInterface
public interface EventStartHandler {

    /** Prepare the minigame (e.g. create its world). Complete when ready. */
    CompletableFuture<Void> onEventStart();
}
