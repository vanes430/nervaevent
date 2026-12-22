package com.github.vanes430.eventcore.registration;

import com.github.vanes430.eventcore.EventCore;


/**
 * Minigame hook checked by the start countdown when it is about to advance
 * from 3 to 2. While {@link #isReady()} returns false the countdown stays
 * frozen at 3 (title is not re-shown); once it returns true the countdown
 * continues 2, 1, 0. Registered through
 * {@link EventCore#setCountdownReadyCheck(EventMinigame, EventCountdownReadyCheck)}.
 */
@FunctionalInterface
public interface EventCountdownReadyCheck {

    /** True when the minigame is ready for the countdown to continue. */
    boolean isReady();
}
