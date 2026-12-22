package com.github.vanes430.pvpbattleground.arena;

import com.github.vanes430.eventcore.EventCore;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldBorder;

import java.util.concurrent.ThreadLocalRandom;
import com.github.vanes430.pvpbattleground.PvPBattleGroundPlugin;
import com.github.vanes430.pvpbattleground.config.PvPBattlegroundSettings;

/**
 * Penyiapan arena PvPBattleground: pengaturan dunia, world border yang
 * menyusut, lokasi lobi, dan pencarian titik spawn/respawn yang aman.
 */
public final class PvPBattlegroundArenaService {

    private static final int[][] TEAM_SPAWN_OFFSETS = {
            {0, 0}, {2, 0}, {0, 2}, {-2, 0}, {0, -2}, {2, 2}, {-2, 2}, {2, -2}, {-2, -2}
    };

    private final PvPBattleGroundPlugin plugin;
    private final PvPBattlegroundSettings settings;

    public PvPBattlegroundArenaService(final PvPBattleGroundPlugin plugin) {
        this.plugin = plugin;
        this.settings = plugin.getSettings();
    }

    /** Terapkan pengaturan dunia arena dan border awal setelah dunia dibuat. */
    public void configureArenaWorld(final World world, final int centerX, final int centerZ) {
        PvPBattlegroundSettings currentSettings = plugin.getSettings();
        EventCore.configureArenaWorld(world, centerX, centerZ,
                currentSettings.getBorderInitialSize(),
                currentSettings.getBorderWarningDistance(),
                currentSettings.getBorderWarningTimeSeconds());
    }

    /**
     * Terapkan satu langkah penyusutan border: ukuran langsung diatur ke nilai
     * yang dijadwalkan untuk {@code step} dari {@code totalSteps} (distribusi
     * linear dari ukuran awal ke ukuran final). Langkah dijadwalkan oleh sesi
     * setiap {@code arena.border-shrink-seconds / arena.border-steps} detik.
     */
    public void stepBorderShrink(final World world, final int centerX, final int centerZ,
                                 final int step, final int totalSteps) {
        PvPBattlegroundSettings currentSettings = plugin.getSettings();
        double initialRadius = currentSettings.getBorderInitialSize() / 2.0;
        double finalRadius = currentSettings.getBorderFinalSize() / 2.0;
        double radius = initialRadius + (finalRadius - initialRadius) * step
                / (double) Math.max(1, totalSteps);
        EventCore.setGlobalBorder(world.getName(), centerX, centerZ,
                Math.max(finalRadius, radius));
    }

    /** Atur border langsung ke ukuran final (dipakai saat durasi penyusutan 0). */
    public void applyFinalBorderSize(final World world, final int centerX, final int centerZ) {
        EventCore.setGlobalBorder(world.getName(), centerX, centerZ,
                plugin.getSettings().getBorderFinalSize() / 2.0);
    }

    /** Lokasi lobi dari Essentials spawn.yml; fallback ke spawn world utama. */
    public Location getLobbyLocation() {
        return EventCore.getLobbyLocation(plugin);
    }

    /**
     * Lokasi aman di dalam border saat ini: pakai {@code preferred} bila masih
     * valid, kalau tidak cari titik acak di dalam border dengan Y tertinggi.
     */
    public Location findSafeLocation(final World world, final int centerX, final int centerZ,
                                     final Location preferred) {
        if (preferred != null && world.equals(preferred.getWorld())
                && isInsideBorder(world, preferred)) {
            int safeY = world.getHighestBlockYAt(preferred.getBlockX(), preferred.getBlockZ()) + 1;
            return new Location(world, preferred.getBlockX() + 0.5, safeY,
                    preferred.getBlockZ() + 0.5);
        }
        WorldBorder border = world.getWorldBorder();
        double halfSize = Math.max(4.0, border.getSize() / 2.0);
        double radius = Math.max(2.0, halfSize * 0.8);
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int attempt = 0; attempt < 12; attempt++) {
            double x = centerX + (random.nextDouble() * 2.0 - 1.0) * radius;
            double z = centerZ + (random.nextDouble() * 2.0 - 1.0) * radius;
            Location candidate = new Location(world, Math.floor(x) + 0.5, 0.0,
                    Math.floor(z) + 0.5);
            if (!border.isInside(candidate)) {
                continue;
            }
            int safeY = world.getHighestBlockYAt(candidate.getBlockX(),
                    candidate.getBlockZ()) + 1;
            candidate.setY(safeY);
            return candidate;
        }
        int fallbackY = world.getHighestBlockYAt(centerX, centerZ) + 1;
        return new Location(world, centerX + 0.5, fallbackY, centerZ + 0.5);
    }

    /** Sebarkan anggota tim di sekitar titik spawn tim (tetap di dalam border). */
    public Location spreadTeamSpawnLocation(final World world, final Location teamSpawn,
                                            final int memberIndex) {
        if (teamSpawn == null) {
            Location borderCenter = world.getWorldBorder().getCenter();
            return findSafeLocation(world, borderCenter.getBlockX(),
                    borderCenter.getBlockZ(), null);
        }
        int[] offset = TEAM_SPAWN_OFFSETS[Math.floorMod(memberIndex, TEAM_SPAWN_OFFSETS.length)];
        int x = teamSpawn.getBlockX() + offset[0];
        int z = teamSpawn.getBlockZ() + offset[1];
        Location candidate = new Location(world, x + 0.5, 0.0, z + 0.5);
        if (!world.getWorldBorder().isInside(candidate)) {
            int fallbackY = world.getHighestBlockYAt(teamSpawn.getBlockX(),
                    teamSpawn.getBlockZ()) + 1;
            return new Location(world, teamSpawn.getBlockX() + 0.5, fallbackY,
                    teamSpawn.getBlockZ() + 0.5);
        }
        int safeY = world.getHighestBlockYAt(x, z) + 1;
        candidate.setY(safeY);
        return candidate;
    }

    public boolean isInsideBorder(final World world, final Location location) {
        return location != null && world.equals(location.getWorld())
                && world.getWorldBorder().isInside(location);
    }
}
