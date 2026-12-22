package com.github.vanes430.risinglava.arena;

import com.github.vanes430.eventcore.EventCore;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import com.github.vanes430.risinglava.config.RisingLavaSettings;
import com.github.vanes430.risinglava.RisingLavaPlugin;

/**
 * RisingLava arena setup: world settings (difficulty, PvP, gamerules, border)
 * and the lobby location read from Essentials' spawn.yml.
 */
public final class RisingLavaArenaService {

    private final RisingLavaPlugin plugin;
    private final RisingLavaSettings settings;

    public RisingLavaArenaService(final RisingLavaPlugin plugin) {
        this.plugin = plugin;
        this.settings = plugin.getSettings();
    }

    /** Apply the arena world settings and initial world border after world creation. */
    public void configureArenaWorld(final World world, final int centerX, final int centerZ) {
        EventCore.configureArenaWorld(
                world,
                centerX,
                centerZ,
                settings.getBorderInitialSize(),
                settings.getBorderWarningDistance(),
                settings.getBorderWarningTimeSeconds());
    }

    /**
     * Shrink the border by one stage step: the size is set instantly to the
     * value scheduled for {@code step} of {@code totalSteps} (linear
     * distribution of initial → final size). Steps are issued by the session
     * every stage interval, alternating with lava steps.
     */
    public void stepBorderShrink(final World world, final int step, final int totalSteps) {
        WorldBorder border = world.getWorldBorder();
        double initialRadius = settings.getBorderInitialSize() / 2.0;
        double finalRadius = settings.getBorderFinalSize() / 2.0;
        double radius = initialRadius + (finalRadius - initialRadius) * (double) step / (double) Math.max(1, totalSteps);
        radius = Math.max(finalRadius, radius);
        Location center = border.getCenter();
        EventCore.setGlobalBorder(world.getName(), center.getX(), center.getZ(), radius);
    }

    /** Lobby location from Essentials spawn.yml; falls back to the main world spawn. */
    public Location getLobbyLocation() {
        return EventCore.getLobbyLocation(plugin);
    }
}
