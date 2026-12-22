package com.github.vanes430.eventcore.ui;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import com.github.vanes430.eventcore.EventCore;

/**
 * Handle for a boss bar with a countdown progress bar and a chosen set of
 * viewers (e.g. registered participants only). Created through
 * {@link EventCore#showCountdownBossBar}.
 * <p>
 * The bar shows the message key from the plugin's {@code messages.yml} with
 * the {@code <time>} placeholder replaced by the remaining {@code m:ss}; the
 * progress bar shrinks over the given total duration. When the duration ends
 * the bar stays visible at 0 progress ({@code 0:00}) until {@link #remove()}
 * is called.
 */
public final class EventBossBar {

    private final BossBar bossBar;
    private ScheduledTask scheduledTask;
    private Runnable removalCallback;
    private boolean active = true;

    public EventBossBar(final BossBar bossBar) {
        this.bossBar = bossBar;
    }

    /** Add a player to this boss bar (no-op once removed). */
    public void addPlayer(final Player player) {
        if (active && player != null) {
            bossBar.addPlayer(player);
        }
    }

    /** Remove a player from this boss bar. */
    public void removePlayer(final Player player) {
        if (player != null) {
            bossBar.removePlayer(player);
        }
    }

    /** Hide and remove this boss bar from every player and cancel its countdown. */
    public void remove() {
        if (!active) {
            return;
        }
        active = false;
        if (scheduledTask != null) {
            scheduledTask.cancel();
            scheduledTask = null;
        }
        bossBar.setVisible(false);
        bossBar.removeAll();
        if (removalCallback != null) {
            removalCallback.run();
            removalCallback = null;
        }
    }

    /** Whether this boss bar is still active (not removed). */
    public boolean isActive() {
        return active;
    }

    public BossBar getBossBar() {
        return bossBar;
    }

    public void setScheduledTask(final ScheduledTask scheduledTask) {
        this.scheduledTask = scheduledTask;
    }

    public void setRemovalCallback(final Runnable removalCallback) {
        this.removalCallback = removalCallback;
    }
}
