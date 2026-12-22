package com.github.vanes430.eventcore;

/** Listener for chunk generation progress / completion events. */
public interface EventChunkGenerationListener {

    /** Called periodically while a generation task runs. */
    void onProgress(ChunkGenerationProgress progress);

    /** Called when a generation task completes. */
    default void onComplete(String world) {
    }
}
