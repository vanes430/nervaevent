package com.github.vanes430.eventcore.world;

import com.github.vanes430.eventcore.EventCore;


/**
 * Types of worlds EventCore can create.
 */
public enum WorldKind {

    /** Empty flat world (void, no blocks), biome plains. */
    VOID,

    /** Normal terrain generation with the single biome {@code minecraft:plains}. */
    NORMAL
}
