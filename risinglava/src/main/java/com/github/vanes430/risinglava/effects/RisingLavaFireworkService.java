package com.github.vanes430.risinglava.effects;

import com.github.vanes430.eventcore.EventCore;
import org.bukkit.Location;
import org.bukkit.scheduler.BukkitTask;
import com.github.vanes430.risinglava.config.RisingLavaSettings;
import com.github.vanes430.risinglava.RisingLavaPlugin;

/**
 * Runs the lobby firework show after a RisingLava winner is determined.
 * EventCore owns firework spawning; this service retains show task tracking
 * and cancellation.
 */
public final class RisingLavaFireworkService {

    private final RisingLavaPlugin plugin;
    private final RisingLavaSettings settings;
    private BukkitTask showTask;

    public RisingLavaFireworkService(final RisingLavaPlugin plugin,
                                     final RisingLavaSettings settings) {
        this.plugin = plugin;
        this.settings = settings;
    }

    /** Start the firework show at the lobby for the configured duration. */
    public void start(final Location lobbyLocation) {
        stop();
        RisingLavaSettings.Fireworks fireworks = settings.getFireworks();
        if (!fireworks.enabled() || lobbyLocation == null || lobbyLocation.getWorld() == null
                || fireworks.durationSeconds() <= 0L || fireworks.intervalTicks() <= 0L) {
            return;
        }
        showTask = EventCore.startFireworkShow(
                plugin,
                lobbyLocation,
                fireworks.durationSeconds(),
                fireworks.intervalTicks(),
                fireworks.countPerSpawn(),
                fireworks.radius(),
                fireworks.minPower(),
                fireworks.maxPower());
    }

    /** Stop the firework show that is currently running, if any. */
    public void stop() {
        if (showTask != null) {
            showTask.cancel();
            showTask = null;
        }
    }
}
