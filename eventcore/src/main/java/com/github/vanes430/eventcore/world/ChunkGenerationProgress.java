package com.github.vanes430.eventcore.world;

/**
 * Progress snapshot of a chunk generation task (own type so game plugins
 * never touch Chunky API types).
 *
 * @param world    world identifier
 * @param chunks   number of chunks generated so far
 * @param complete whether the task reports completion
 * @param progress percent progress (0-100)
 * @param hours    hours elapsed
 * @param minutes  minutes elapsed
 * @param seconds  seconds elapsed
 * @param rate     current average generation rate (chunks per second)
 * @param x        current chunk x coordinate
 * @param z        current chunk z coordinate
 */
public record ChunkGenerationProgress(
        String world,
        long chunks,
        boolean complete,
        float progress,
        long hours,
        long minutes,
        long seconds,
        double rate,
        long x,
        long z) {
}
