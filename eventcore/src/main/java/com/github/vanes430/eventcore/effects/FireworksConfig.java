package com.github.vanes430.eventcore.effects;

/**
 * Parsed {@code fireworks.*} configuration values shared across minigame
 * plugins.
 *
 * @param enabled         whether the firework show is enabled
 * @param durationSeconds show duration in seconds
 * @param intervalTicks   ticks between firework spawns
 * @param countPerSpawn   number of fireworks spawned per interval
 * @param radius          horizontal spawn radius in blocks
 * @param minPower        minimum firework power (inclusive)
 * @param maxPower        maximum firework power (inclusive)
 */
public record FireworksConfig(
        boolean enabled,
        long durationSeconds,
        long intervalTicks,
        int countPerSpawn,
        double radius,
        int minPower,
        int maxPower) {
}
