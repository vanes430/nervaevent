package com.github.vanes430.eventcore.world;

/** Listener for chunk generation progress / completion events. */
public interface EventChunkGenerationListener {

    /** Called periodically while a generation task runs. */
    void onProgress(ChunkGenerationProgress progress);

    /** Called when a generation task completes. */
    public default void onComplete(String world) {
    }
}
