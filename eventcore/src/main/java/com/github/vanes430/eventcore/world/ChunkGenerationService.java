package com.github.vanes430.eventcore.world;

import org.bukkit.plugin.RegisteredServiceProvider;
import org.popcraft.chunky.api.ChunkyAPI;
import org.popcraft.chunky.api.event.task.GenerationCompleteEvent;
import org.popcraft.chunky.api.event.task.GenerationProgressEvent;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.eventcore.EventCorePlugin;

/**
 * Chunk pre-generation through the Chunky plugin API (hard dependency).
 * The {@link ChunkyAPI} instance is registered by the Chunky plugin in the
 * Bukkit {@code ServicesManager}. Game plugins use the EventCore facade only
 * and never touch Chunky types.
 */
public final class ChunkGenerationService {

    private final EventCorePlugin eventCorePlugin;
    private final List<EventChunkGenerationListener> listeners = new CopyOnWriteArrayList<>();
    private ChunkyAPI chunkyAPI;

    public ChunkGenerationService(final EventCorePlugin eventCorePlugin) {
        this.eventCorePlugin = eventCorePlugin;
        RegisteredServiceProvider<ChunkyAPI> registration =
                eventCorePlugin.getServer().getServicesManager().getRegistration(ChunkyAPI.class);
        if (registration == null) {
            eventCorePlugin.getLogger().warning(
                    "Chunky API not registered — chunk generation disabled.");
            return;
        }
        this.chunkyAPI = registration.getProvider();
        this.chunkyAPI.onGenerationProgress(this::handleProgress);
        this.chunkyAPI.onGenerationComplete(this::handleComplete);
    }

    public boolean isAvailable() {
        return chunkyAPI != null;
    }

    /**
     * Start a chunk generation task.
     *
     * @param worldName world identifier (Bukkit world name)
     * @param shape     {@code circle}, {@code diamond}, {@code ellipse},
     *                  {@code hexagon}, {@code pentagon}, {@code rectangle},
     *                  {@code square}, {@code star}, {@code triangle}
     * @param centerX   center x coordinate
     * @param centerZ   center z coordinate
     * @param radiusX   primary radius (blocks, x-axis)
     * @param radiusZ   secondary radius (blocks, z-axis; used by rectangle/ellipse)
     * @param pattern   {@code concentric}, {@code loop}, {@code spiral},
     *                  {@code csv}, {@code region}, {@code world}
     * @return true when the task was created and started
     */
    public boolean startChunkGeneration(final String worldName, final String shape,
                                        final double centerX, final double centerZ,
                                        final double radiusX, final double radiusZ,
                                        final String pattern) {
        if (worldName == null || worldName.isBlank()) {
            throw new IllegalArgumentException("worldName must not be blank");
        }
        if (shape == null || shape.isBlank()) {
            throw new IllegalArgumentException("shape must not be blank");
        }
        if (pattern == null || pattern.isBlank()) {
            throw new IllegalArgumentException("pattern must not be blank");
        }
        if (radiusX <= 0 || radiusZ <= 0) {
            throw new IllegalArgumentException("radii must be positive");
        }
        return getChunkyAPI().startTask(worldName, shape, centerX, centerZ, radiusX, radiusZ, pattern);
    }

    /** Cancel a running chunk generation task for a world. */
    public boolean cancelChunkGeneration(final String worldName) {
        if (worldName == null || worldName.isBlank()) {
            throw new IllegalArgumentException("worldName must not be blank");
        }
        return getChunkyAPI().cancelTask(worldName);
    }

    /** Whether a chunk generation task is running for a world. */
    public boolean isChunkGenerationRunning(final String worldName) {
        if (worldName == null || worldName.isBlank()) {
            throw new IllegalArgumentException("worldName must not be blank");
        }
        return getChunkyAPI().isRunning(worldName);
    }

    public void addListener(final EventChunkGenerationListener listener) {
        if (listener == null) {
            throw new IllegalArgumentException("listener must not be null");
        }
        listeners.add(listener);
    }

    public void removeListener(final EventChunkGenerationListener listener) {
        listeners.remove(listener);
    }

    private ChunkyAPI getChunkyAPI() {
        if (chunkyAPI == null) {
            throw new IllegalStateException(
                    "Chunky API is not available — is the Chunky plugin installed?");
        }
        return chunkyAPI;
    }

    private void handleProgress(final GenerationProgressEvent event) {
        ChunkGenerationProgress progress = new ChunkGenerationProgress(
                event.world(), event.chunks(), event.complete(), event.progress(),
                event.hours(), event.minutes(), event.seconds(), event.rate(),
                event.x(), event.z());
        for (EventChunkGenerationListener listener : listeners) {
            listener.onProgress(progress);
        }
    }

    private void handleComplete(final GenerationCompleteEvent event) {
        for (EventChunkGenerationListener listener : listeners) {
            listener.onComplete(event.world());
        }
    }
}
