package com.github.vanes430.pvpbattleground.effects;

import com.github.vanes430.eventcore.EventCore;
import org.bukkit.Location;
import org.bukkit.scheduler.BukkitTask;
import com.github.vanes430.pvpbattleground.PvPBattleGroundPlugin;
import com.github.vanes430.pvpbattleground.config.PvPBattlegroundSettings;

/** Pesta kembang api di lobi setelah pemenang PvPBattleground ditentukan. */
public final class PvPBattlegroundFireworkService {

    private final PvPBattleGroundPlugin plugin;
    private final PvPBattlegroundSettings settings;
    private BukkitTask showTask;

    public PvPBattlegroundFireworkService(final PvPBattleGroundPlugin plugin,
                                          final PvPBattlegroundSettings settings) {
        this.plugin = plugin;
        this.settings = settings;
    }

    /** Mulai pertunjukan kembang api di lokasi lobi selama durasi konfigurasi. */
    public void start(final Location lobbyLocation) {
        stop();
        PvPBattlegroundSettings.Fireworks fireworks = settings.getFireworks();
        if (!fireworks.enabled() || lobbyLocation == null || lobbyLocation.getWorld() == null) {
            return;
        }
        long durationSeconds = fireworks.durationSeconds();
        long intervalTicks = fireworks.intervalTicks();
        if (durationSeconds <= 0L || intervalTicks <= 0L) {
            return;
        }
        showTask = EventCore.startFireworkShow(plugin, lobbyLocation, durationSeconds, intervalTicks,
                fireworks.countPerSpawn(), fireworks.radius(), fireworks.minPower(),
                fireworks.maxPower());
    }

    public void stop() {
        if (showTask != null) {
            showTask.cancel();
            showTask = null;
        }
    }
}
