package com.github.vanes430.eventcore.registration;

import com.github.vanes430.eventcore.EventCore;


/**
 * Minigame hook invoked when registration is reset
 * ({@code /admineventcore resetpendaftaran} or a full reset triggered by the
 * minigame itself, e.g. when every player is eliminated). The minigame should
 * abort any running session and clean up its world.
 * <p>
 * Registered through {@link EventCore#setResetHandler(EventMinigame, EventResetHandler)}.
 */
@FunctionalInterface
public interface EventResetHandler {

    /** Abort the running event session (if any) and clean up. */
    void onEventReset();
}
