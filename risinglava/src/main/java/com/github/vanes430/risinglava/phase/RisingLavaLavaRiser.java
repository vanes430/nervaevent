package com.github.vanes430.risinglava.phase;

import com.github.vanes430.eventcore.EventCore;
import com.github.vanes430.risinglava.RisingLavaPlugin;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;

import java.util.concurrent.CompletableFuture;

/**
 * Rising lava in discrete steps: each {@link #stepLava()} call fills the
 * square arena (center ± radius) from the last filled layer up to the layer
 * scheduled for that step, via FAWE //set. Steps are driven by the session
 * every {@code stage-seconds} (alternating with border steps), so the lava
 * surface advances in visible jumps instead of a continuous linear rise.
 * One FAWE fill runs at a time; a step requested while a fill is still running
 * is queued and fills the accumulated range in one bigger region when the
 * current fill finishes. A fill that stays busy longer than
 * {@link #FILL_TIMEOUT_MILLIS} is abandoned by the watchdog so the lava never
 * stops permanently. After all scheduled steps, {@link #stepLavaSuddenDeath()}
 * keeps raising the lava one block at a time up to the world build limit.
 */
public final class RisingLavaLavaRiser {

    /** Batas waktu (ms) fill FAWE dianggap macet sebelum dilewati watchdog. */
    private static final long FILL_TIMEOUT_MILLIS = 10_000L;

    private final RisingLavaPlugin plugin;
    private final World world;
    private final int minX;
    private final int maxX;
    private final int minZ;
    private final int maxZ;
    private final int startY;
    private final int maxY;
    private final int suddenDeathMaxY;
    private final int totalSteps;
    private int stepsDone;
    private int suddenDeathStepsDone;
    private int pendingSteps;
    private long fillStartedAtMillis;
    private long fillGeneration;
    private volatile int filledY;
    private volatile int currentLavaY;
    private volatile boolean fillInProgress;
    private volatile boolean stopped;
    private volatile CompletableFuture<Void> inFlight;

    public RisingLavaLavaRiser(final RisingLavaPlugin plugin, final World world,
                               final int centerX, final int centerZ, final double radius,
                               final int startY, final int maxY, final int totalSteps) {
        this.plugin = plugin;
        this.world = world;
        this.minX = (int) Math.floor(centerX - radius);
        this.maxX = (int) Math.ceil(centerX + radius);
        this.minZ = (int) Math.floor(centerZ - radius);
        this.maxZ = (int) Math.ceil(centerZ + radius);
        this.startY = startY;
        this.maxY = maxY;
        this.suddenDeathMaxY = Math.max(maxY, world.getMaxHeight() - 1);
        this.totalSteps = Math.max(1, totalSteps);
        this.filledY = startY - 1;
        this.currentLavaY = startY - 1;
    }

    /**
     * Fill the layers scheduled for this step (linear distribution of the
     * startY..maxY range over {@code totalSteps}). Returns {@code true} when
     * the step is accepted (executed now or queued behind the running fill),
     * {@code false} when stopped or all scheduled steps are done.
     */
    public synchronized boolean stepLava() {
        if (stopped || stepsDone >= totalSteps) {
            return false;
        }
        if (fillInProgress && isFillTimedOut()) {
            abandonStuckFillLocked();
        }
        stepsDone++;
        currentLavaY = computeTargetY();
        if (fillInProgress) {
            pendingSteps++;
            return true;
        }
        startFillLocked();
        return true;
    }

    /**
     * Sudden death: raise the lava one block above {@code maxY} per call until
     * the world build limit is reached. Returns {@code true} when accepted.
     */
    public synchronized boolean stepLavaSuddenDeath() {
        if (stopped || suddenDeathMaxY <= maxY) {
            return false;
        }
        if (suddenDeathStepsDone >= suddenDeathMaxY - maxY) {
            return false;
        }
        if (fillInProgress && isFillTimedOut()) {
            abandonStuckFillLocked();
        }
        suddenDeathStepsDone++;
        currentLavaY = computeTargetY();
        if (fillInProgress) {
            pendingSteps++;
            return true;
        }
        startFillLocked();
        return true;
    }

    /** Whether at least one sudden-death step can still be issued. */
    public synchronized boolean canStepSuddenDeath() {
        return !stopped && suddenDeathMaxY > maxY && suddenDeathStepsDone < suddenDeathMaxY - maxY;
    }

    /** Stop stepping (in-flight FAWE fills are ignored when they finish). */
    public void stop() {
        stopped = true;
    }

    /** Whether every scheduled lava step has been issued. */
    public boolean isComplete() {
        return stepsDone >= totalSteps;
    }

    /**
     * Future completing when the currently running FAWE fill (if any) has
     * finished — used to wait before deleting/unloading the world so FAWE
     * does not write to a world that is already gone.
     */
    public CompletableFuture<Void> whenIdle() {
        CompletableFuture<Void> current = inFlight;
        return current == null ? CompletableFuture.completedFuture(null) : current;
    }

    public int getStartY() {
        return startY;
    }

    public int getMaxY() {
        return maxY;
    }

    /** Level lava yang dijadwalkan oleh langkah terakhir yang diterima. */
    public int getCurrentLavaY() {
        return currentLavaY;
    }

    /** Level lava yang akan digunakan oleh langkah lava berikutnya. */
    public synchronized int getNextLavaY() {
        if (stopped) {
            return currentLavaY;
        }
        if (stepsDone < totalSteps && suddenDeathStepsDone == 0) {
            return computeTargetY(stepsDone + 1, suddenDeathStepsDone);
        }
        if (canStepSuddenDeath()) {
            return computeTargetY(stepsDone, suddenDeathStepsDone + 1);
        }
        return currentLavaY;
    }

    private boolean isFillTimedOut() {
        return fillInProgress
                && System.currentTimeMillis() - fillStartedAtMillis >= FILL_TIMEOUT_MILLIS;
    }

    private void abandonStuckFillLocked() {
        plugin.getLogger().warning("Lava fill timed out after " + FILL_TIMEOUT_MILLIS
                + " ms — continuing with the next step.");
        fillGeneration++;
        fillInProgress = false;
        pendingSteps = 0;
        inFlight = null;
    }

    private int computeTargetY() {
        return computeTargetY(stepsDone, suddenDeathStepsDone);
    }

    private int computeTargetY(final int stepCount, final int suddenDeathStepCount) {
        int targetY;
        if (suddenDeathStepCount > 0) {
            targetY = maxY + suddenDeathStepCount;
        } else {
            targetY = startY + (int) Math.floor(
                    (maxY - startY) * (double) stepCount / (double) totalSteps);
        }
        return Math.min(targetY, suddenDeathMaxY);
    }

    private void startFillLocked() {
        final int targetY = computeTargetY();
        if (targetY <= filledY) {
            fillInProgress = false;
            if (pendingSteps > 0) {
                pendingSteps = 0;
                if (stopped) {
                    return;
                }
                startFillLocked();
            }
            return;
        }
        final int fromY = filledY + 1;
        final int toY = targetY;
        fillInProgress = true;
        fillStartedAtMillis = System.currentTimeMillis();
        final long generation = ++fillGeneration;
        Location cornerA = new Location(world, minX, fromY, minZ);
        Location cornerB = new Location(world, maxX, toY, maxZ);
        CompletableFuture<Void> fillFuture = EventCore.fillRegion(cornerA, cornerB, Material.LAVA)
                .handle((changed, error) -> {
                    handleFillComplete(generation, fromY, toY, error);
                    return null;
                });
        inFlight = fillFuture;
        fillFuture.whenComplete((ignored, error) -> {
            if (inFlight == fillFuture) {
                inFlight = null;
            }
        });
    }

    private synchronized void handleFillComplete(final long generation, final int fromY,
                                                 final int toY, final Throwable error) {
        if (stopped) {
            if (generation == fillGeneration) {
                fillInProgress = false;
            }
            return;
        }
        if (generation != fillGeneration) {
            return;
        }
        if (error != null) {
            plugin.getLogger().warning("Lava fill failed (y " + fromY + ".." + toY + "): "
                    + error.getMessage());
        } else {
            filledY = Math.max(filledY, toY);
        }
        fillInProgress = false;
        if (pendingSteps > 0) {
            pendingSteps = 0;
            startFillLocked();
        }
    }
}
